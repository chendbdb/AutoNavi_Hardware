param(
    [string] $InputApk,
    [string] $OutputApk = ".\dist\AMapAuto_9.1.0.600087_minimal_integrated_ble.apk",
    [ValidateRange(29000001, 2100000000)]
    [int] $VersionCode = 29000001,
    [string] $JavaHome = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "D:\Soft\Android\Android Studio\jbr" }),
    [string] $AndroidSdk,
    [string] $BuildToolsVersion
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot

if (!$InputApk) {
    $InputApk = "..\amap-auto-cruise-wrapper-20260523.apk"
    if (!(Test-Path -LiteralPath (Join-Path $root $InputApk) -PathType Leaf)) {
        $InputApk = "..\..\GaoDe\amap-auto-cruise-wrapper-20260523.apk"
    }
}

if (!$AndroidSdk) {
    $adb = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue
    $AndroidSdk = @(
        $env:ANDROID_SDK_ROOT
        $env:ANDROID_HOME
        if ($adb) { Split-Path -Parent (Split-Path -Parent $adb.Source) }
        "$env:LOCALAPPDATA\Android\Sdk"
        "D:\Soft\Android\SDK"
        "D:\Soft\Android\AndroidSDK"
    ) | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ "platforms\android-34\android.jar") -PathType Leaf) } |
        Select-Object -First 1
    if (!$AndroidSdk) { throw "Android SDK Platform 34 not found. Specify -AndroidSdk." }
}

$sdk = $AndroidSdk
$apktool = Join-Path $root "tools\apktool_2.9.3.jar"
$androidJar = Join-Path $sdk "platforms\android-34\android.jar"
$buildToolsRoot = Join-Path $sdk "build-tools"
if (!$BuildToolsVersion) {
    $BuildToolsVersion = Get-ChildItem -LiteralPath $buildToolsRoot -Directory -ErrorAction SilentlyContinue |
        Where-Object {
            $_.Name -match '^\d+\.\d+\.\d+$' -and
            [version]$_.Name -ge [version]'34.0.0' -and
            (Test-Path -LiteralPath (Join-Path $_.FullName "d8.bat") -PathType Leaf) -and
            (Test-Path -LiteralPath (Join-Path $_.FullName "zipalign.exe") -PathType Leaf) -and
            (Test-Path -LiteralPath (Join-Path $_.FullName "apksigner.bat") -PathType Leaf)
        } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1 -ExpandProperty Name
    if (!$BuildToolsVersion) { throw "Android Build Tools 34.0.0 or newer not found in $buildToolsRoot." }
}
$buildTools = Join-Path $buildToolsRoot $BuildToolsVersion
$d8 = Join-Path $buildTools "d8.bat"
$zipalign = Join-Path $buildTools "zipalign.exe"
$apksigner = Join-Path $buildTools "apksigner.bat"
$keystore = Join-Path $env:USERPROFILE ".android\debug.keystore"
$inputPath = if ([IO.Path]::IsPathRooted($InputApk)) { $InputApk } else { Join-Path $root $InputApk }
$inputPath = [IO.Path]::GetFullPath($inputPath)
$output = if ([IO.Path]::IsPathRooted($OutputApk)) { $OutputApk } else { Join-Path $root $OutputApk }
$output = [IO.Path]::GetFullPath($output)
$java = Join-Path $JavaHome "bin\java.exe"
$javac = Join-Path $JavaHome "bin\javac.exe"
$jar = Join-Path $JavaHome "bin\jar.exe"
foreach ($requiredFile in @($inputPath, $java, $javac, $jar, $androidJar, $d8, $zipalign, $apksigner, $apktool, $keystore)) {
    if (!(Test-Path -LiteralPath $requiredFile -PathType Leaf)) { throw "Required build file not found: $requiredFile" }
}
if ($inputPath -eq $output) { throw "InputApk and OutputApk must be different files." }

$env:JAVA_HOME = $JavaHome
$work = Join-Path $root ("work\build-" + [guid]::NewGuid().ToString("N"))
$framework = Join-Path $work "framework"
$decoded = Join-Path $work "decoded-nores"
$classes = Join-Path $work "classes"
$dexOut = Join-Path $work "dex"
$runtimeApk = Join-Path $work "runtime.apk"
$runtimeDecoded = Join-Path $work "runtime-decoded"
$unsigned = Join-Path $work "unsigned.apk"
$aligned = Join-Path $work "aligned.apk"

New-Item -ItemType Directory -Force -Path $classes, $dexOut, $framework, (Split-Path $output -Parent) | Out-Null
Write-Host "Using Android SDK $sdk (Build Tools $BuildToolsVersion)"
Write-Host "Work directory: $work"

& $java -jar $apktool d -p $framework -r -f $inputPath -o $decoded
if ($LASTEXITCODE) { throw "apktool decode failed" }

# Keep the raw binary manifest/resources, but raise versionCode so this stable 9.1
# build can replace the previously installed 9.5 test package without clearing data.
$manifest = Join-Path $decoded "AndroidManifest.xml"
$manifestBytes = [IO.File]::ReadAllBytes($manifest)
$oldCode = [BitConverter]::GetBytes([int]25000001)
$newCode = [BitConverter]::GetBytes($VersionCode)
$matches = New-Object System.Collections.Generic.List[int]
for ($i = 0; $i -le $manifestBytes.Length - 4; $i++) {
    if ($manifestBytes[$i] -eq $oldCode[0] -and $manifestBytes[$i + 1] -eq $oldCode[1] -and
        $manifestBytes[$i + 2] -eq $oldCode[2] -and $manifestBytes[$i + 3] -eq $oldCode[3]) {
        $matches.Add($i)
    }
}
if ($matches.Count -ne 1) { throw "Expected one binary versionCode marker, found $($matches.Count)" }
[Array]::Copy($newCode, 0, $manifestBytes, $matches[0], 4)
[IO.File]::WriteAllBytes($manifest, $manifestBytes)

$sources = Get-ChildItem (Join-Path $root "src"), (Join-Path $root "../traffic-light-protocol/src") -Recurse -Filter *.java | ForEach-Object FullName
& $javac -encoding UTF-8 -source 8 -target 8 -classpath $androidJar -d $classes $sources
if ($LASTEXITCODE) { throw "javac failed" }
Push-Location $classes
try { & $jar cf (Join-Path $work "runtime.jar") . } finally { Pop-Location }
if ($LASTEXITCODE) { throw "jar failed" }
& $d8 --lib $androidJar --min-api 21 --output $dexOut (Join-Path $work "runtime.jar")
if ($LASTEXITCODE) { throw "d8 failed" }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($runtimeApk, [System.IO.Compression.ZipArchiveMode]::Create)
try { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $dexOut "classes.dex"), "classes.dex") | Out-Null } finally { $zip.Dispose() }
& $java -jar $apktool d -p $framework -r -f $runtimeApk -o $runtimeDecoded
if ($LASTEXITCODE) { throw "runtime dex decode failed" }
Copy-Item (Join-Path $runtimeDecoded "smali\amap") (Join-Path $decoded "smali") -Recurse -Force
Copy-Item (Join-Path $runtimeDecoded "smali\com\autonavi\amapauto\DiagnoseActivity.smali") `
    (Join-Path $decoded "smali\com\autonavi\amapauto\DiagnoseActivity.smali") -Force

$hook = Join-Path $decoded "smali\ru\maximoff\signature\HookApplication.smali"
$text = [IO.File]::ReadAllText($hook, [Text.Encoding]::UTF8)
if ($text -notmatch 'Lamap/minimal/ble/BleRuntime;->init') {
    $method = @'

.method public onCreate()V
    .locals 0

    invoke-super {p0}, Lcom/autonavi/amapauto/app/MapApplicationProxy;->onCreate()V
    invoke-static {p0}, Lamap/minimal/ble/BleRuntime;->init(Landroid/app/Application;)V
    return-void
.end method
'@
    [IO.File]::WriteAllText($hook, $text.TrimEnd() + "`r`n" + $method + "`r`n", [Text.UTF8Encoding]::new($false))
}

& $java -jar $apktool b -p $framework $decoded -o $unsigned
if ($LASTEXITCODE) { throw "apktool build failed" }
& $zipalign -p -f 4 $unsigned $aligned
if ($LASTEXITCODE) { throw "zipalign failed" }
& $apksigner sign --ks $keystore --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out $output $aligned
if ($LASTEXITCODE) { throw "sign failed" }
& $apksigner verify --verbose $output
if ($LASTEXITCODE) { throw "verify failed" }
Write-Host "Built: $output"
