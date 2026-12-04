# USB 烧录 ESP32-C3

独立烧录工具 v1.0.6 和转发 App v1.2.2 内置相同的 C3 v1.2.2 三灯与两位数码管固件。独立工具支持 Android 6.0 及以上及 USB OTG。

1. 用 USB OTG 数据线连接 C3，刷新 USB 设备并检测芯片。
2. 选择内置 C3 v1.2.2 固件，或导入 4 MiB 合并镜像。合并镜像从 `0x0` 写入。
3. 点「开始烧录」并授权 USB。等待 Flash 校验通过，再按开发板 RESET 或 EN。

在「启动设置」开启「开机自动启动」，默认关闭。Android 10 及以上可点「允许开机打开界面」，在系统设置为此 App 开启「显示在其他应用上层」。若只允许通知，可在开机后点通知打开。部分车机还需要在系统里允许应用自启动。写入固件仍需手动确认。

[官网下载](https://0tttt.com/files/TrafficLightFirmwareFlasher.apk) · [接线图](https://0tttt.com/wiring.html)

在 Windows 上准备 Android SDK Platform 35、Build Tools 36.0.0、JDK 和 Arduino CLI。运行 `./build.ps1` 从当前 C3 工程编译并打包，也可用 `-Firmware` 指定已编译的 4 MiB 合并镜像。

官网 v1.0.5 与新版签名不同，请先卸载旧版再安装。
