param(
    [string]$Sdk = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:ANDROID_HOME) {
        $env:ANDROID_HOME
    } else { 'D:/Soft/Android/AndroidSDK' }),
    [string]$JavaHome = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else {
        'D:/Soft/Android/Android Studio/jbr'
    }),
    [string]$BuildToolsVersion = '36.0.0',
    [string]$ArduinoCli,
    [string]$Firmware,
    [string]$Keystore = "$env:USERPROFILE/.android/debug.keystore"
)

$ErrorActionPreference = 'Stop'

function Run-Tool([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable exited with code $LASTEXITCODE" }
}

$sdkTools = Join-Path $Sdk "build-tools/$BuildToolsVersion"
$androidJar = Join-Path $Sdk 'platforms/android-35/android.jar'
$javaBin = Join-Path $JavaHome 'bin'
if (Test-Path -LiteralPath (Join-Path $JavaHome 'javac.exe')) { $javaBin = $JavaHome }
$java = Join-Path $javaBin 'java.exe'
$temp = Join-Path $PSScriptRoot 'build'
$dist = Join-Path $PSScriptRoot 'dist'
$classes = Join-Path $temp 'classes'
$dex = Join-Path $temp 'dex'
New-Item -ItemType Directory -Force $temp, $dist, $classes, $dex | Out-Null

if (!$Firmware -and !$ArduinoCli) {
    $ArduinoCli = Join-Path $temp 'arduino-cli.exe'
    if (!(Test-Path -LiteralPath $ArduinoCli)) {
        $ArduinoCli = (Get-Command 'arduino-cli' -CommandType Application -ErrorAction Stop).Source
    }
}
$repo = Split-Path -Parent $PSScriptRoot
$sketch = 'esp32c3-traffic-light'
$firmwareBuild = Join-Path $temp 'esp32c3'
if (!$Firmware) {
    Run-Tool $ArduinoCli @('compile', '--fqbn', 'esp32:esp32:esp32c3',
        '--build-path', $firmwareBuild, (Join-Path $repo $sketch))
    $Firmware = Join-Path $firmwareBuild "$sketch.ino.merged.bin"
}
$firmware = (Resolve-Path -LiteralPath $Firmware).Path
if ((Get-Item -LiteralPath $firmware).Length -ne 4MB) {
    throw 'Expected a 4 MB merged firmware image for ESP32-C3'
}

$aar = Join-Path $temp 'usb-serial.aar'
$usbHash = '9E9C0538ECB65E63585A49E0A4E7E36D7AC4D0B33E55F2F773297B0FA656F072'
if (!(Test-Path -LiteralPath $aar)) {
    $url = 'https://jitpack.io/com/github/mik3y/usb-serial-for-android/3.9.0/usb-serial-for-android-3.9.0.aar'
    Run-Tool 'curl.exe' @('-fsSL', '--retry', '2', $url, '-o', "$aar.download")
    Move-Item -LiteralPath "$aar.download" -Destination $aar
}
if ((Get-FileHash -LiteralPath $aar -Algorithm SHA256).Hash -ne $usbHash) {
    throw "USB serial library checksum mismatch. Remove $aar before retrying."
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$dependency = [IO.Compression.ZipFile]::OpenRead($aar)
try {
    $usbJar = Join-Path $temp 'usb-serial.jar'
    [IO.Compression.ZipFileExtensions]::ExtractToFile($dependency.GetEntry('classes.jar'), $usbJar, $true)
} finally {
    $dependency.Dispose()
}

$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -Recurse |
    Select-Object -ExpandProperty FullName)
Get-ChildItem -LiteralPath $classes -Filter '*.class' -Recurse -File | ForEach-Object {
    Remove-Item -LiteralPath $_.FullName
}
Run-Tool (Join-Path $javaBin 'javac.exe') (@(
    '-encoding', 'UTF-8', '--release', '8', '-classpath', "$androidJar;$usbJar", '-d', $classes
) + $sources)
$classFiles = @(Get-ChildItem -LiteralPath $classes -Filter '*.class' -Recurse |
    Select-Object -ExpandProperty FullName)
Run-Tool $java (@(
    '-cp', (Join-Path $sdkTools 'lib/d8.jar'), 'com.android.tools.r8.D8',
    '--release', '--min-api', '23', '--lib', $androidJar, '--output', $dex, $usbJar
) + $classFiles)

$aapt2 = Join-Path $sdkTools 'aapt2.exe'
$resources = Join-Path $temp 'resources.zip'
$unsigned = Join-Path $temp 'unsigned.apk'
$aligned = Join-Path $temp 'aligned.apk'
Run-Tool $aapt2 @('compile', '--dir', (Join-Path $PSScriptRoot 'res'), '-o', $resources)
Run-Tool $aapt2 @('link', '-o', $unsigned, '-I', $androidJar,
    '--manifest', (Join-Path $PSScriptRoot 'AndroidManifest.xml'), $resources)
$apk = [IO.Compression.ZipFile]::Open($unsigned, [IO.Compression.ZipArchiveMode]::Update)
try {
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk, (Join-Path $dex 'classes.dex'),
        'classes.dex') | Out-Null
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk, $firmware,
        'assets/firmware/c3.merged.bin') | Out-Null
    $license = 'assets/licenses/usb-serial-for-android.txt'
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk,
        (Join-Path $PSScriptRoot $license), $license) | Out-Null
} finally {
    $apk.Dispose()
}
Run-Tool (Join-Path $sdkTools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)

if (!(Test-Path -LiteralPath $Keystore)) {
    New-Item -ItemType Directory -Force (Split-Path -Parent $Keystore) | Out-Null
    Run-Tool (Join-Path $javaBin 'keytool.exe') @('-genkeypair', '-keystore', $Keystore,
        '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey',
        '-dname', 'CN=Android Debug,O=Android,C=US', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000')
}
$signed = Join-Path $temp 'signed.apk'
$output = Join-Path $dist 'TrafficLightFirmwareFlasher-C3.apk'
$signer = Join-Path $sdkTools 'lib/apksigner.jar'
Run-Tool $java @('-jar', $signer, 'sign', '--ks', $Keystore, '--ks-pass', 'pass:android', '--key-pass', 'pass:android',
    '--ks-key-alias', 'androiddebugkey', '--v4-signing-enabled', 'false', '--out', $signed, $aligned)
Run-Tool $java @('-jar', $signer, 'verify', '--verbose', $signed)
Copy-Item -LiteralPath $signed -Destination $output -Force
Write-Output $output
