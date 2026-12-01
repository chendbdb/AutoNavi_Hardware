# 高德 9.1 最小 BLE 集成版

本工程以已验证可在小米手机运行的 `amap-auto-cruise-wrapper-20260523.apk` 为底包。

设计原则：

- 使用 apktool 2.9.3 的 `-r` 模式，不重编 `resources.arsc`。
- 保留原 APK 的 `HookApplication`、`b90` 签名绕过和 wrapper 广播补丁。
- 只增加一个进程内 BLE 运行时，不新增 Android Service、Activity 或 Manifest 组件。
- 在高德「设置 → 其他」页的右上角显示「信号灯蓝牙」，点击打开同一 APK 内的设置弹窗。入口通过识别原生设置页显示，支持 Android 8.0 及以上，适配当前底包的横屏布局。
- 通知栏保留「信号灯蓝牙设置」入口，便于布局识别不匹配时使用。
- 新安装默认开启 BLE 转发。新版 C3 接收完整巡航灯组，旧固件和导航单灯继续使用 `TL1,序号,颜色,秒数`。设置中手动关闭后会记住选择。
- 扫描超时、连接失败或断开后，等待 5 秒再次尝试。系统蓝牙关闭或权限尚未授予时，会继续检查，条件满足后自动开始扫描。

构建需要 JDK、Android SDK Platform 34、Build Tools 34.0.0 或更新版本，以及本地 Android 调试密钥。脚本会从 Android SDK 环境变量、`adb` 的安装位置和常见目录查找 SDK，并选择已安装的最新兼容 Build Tools。也可以用 `-BuildToolsVersion` 指定版本。

准备相容的 9.1 底包。脚本依次查找仓库根目录和同级的 `GaoDe` 目录，也可以用 `-InputApk` 指定文件。底包和输出 APK 不随源码提交。

```powershell
.\build.ps1 -JavaHome 'C:\path\to\jdk' -AndroidSdk 'C:\path\to\Android\Sdk'
```

输出：`dist/AMapAuto_9.1.0.600087_minimal_integrated_ble.apk`

运行时源文件包含：

- `BleRuntime.java`：广播解析、BLE 连接、通知入口和设置界面。
- `SettingsEntry.java`：识别横屏「其他」页并显示蓝牙设置入口。
- `DiagnoseActivity.java`：复用原 APK 已注册的诊断页面作为设置入口。

`tools/apktool_2.9.3.jar` 是构建依赖，因此随工程保留。每次构建在 `work/` 下创建独立目录，构建结束后可删除以释放空间。

从内部版本号为 `29000002` 的 9.5 测试版恢复时，构建命令需加上 `-VersionCode 29000003`。覆盖安装要求签名一致。

## 查看左转、直行、右转车道数据

运行时会监听高德 `KEY_TYPE=13012` 的车道广播并解析 `EXTRA_DRIVE_WAY`。
车道日志不受“启用蓝牙转发”开关影响，启动高德后执行：

```powershell
adb logcat -s AmapLaneData:I
```

如需同时查看“从左到右的具体车道方向”和“当前红绿灯”，使用：

```powershell
adb logcat -v time -s AmapRoadState:I AmapLaneData:I
```

合并日志示例：

```text
I/AmapRoadState: 当前红绿灯=红灯 75秒；车道数=3 数据=第1条(number=0):左转(icon=16) | 第2条(number=1):直行(icon=15)[建议] | 第3条(number=2):右转(icon=18)
```

车道顺序按照高德 `drive_way_number` 从左到右输出。车道线和红绿灯来自两路独立广播。巡航只用 `lightsData[]` 的 `dir` 标记灯组方向，每个方向可以有多条车道。

日志会同时输出原始 JSON 和解析结果，例如：

```text
I/AmapLaneData: 车道数=3 数据=第1条(number=0):左转(icon=16) | 第2条(number=1):直行(icon=15)[建议] | 第3条(number=2):右转(icon=18)
```

相同的车道 JSON 只打印一次，避免高德重复广播造成日志刷屏。方向支持左转、
直行、右转、掉头以及组合车道；未知图标仍会保留原始 `icon` 编号，便于继续适配。

设置入口使用单独的应用内弹出窗口，退出「其他」页后收起。
