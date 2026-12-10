# 高德蓝牙红绿灯

把高德车机版的灯色和倒计时通过 BLE 转发给 ESP32-C3 外接信号灯。

| 方案 | 安装与下载 | 源码与说明 |
| --- | --- | --- |
| 9.1 内置蓝牙红绿灯版 | [现有 APK](https://github.com/chendbdb/AutoNavi_Hardware/releases/download/gg/9.1.apk) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/gg/9.1.apk) | [9.1 构建说明](amap-auto-9.1-minimal-integrated-ble/README.md) |
| 9.5 原版 + 红绿灯转发 App | [v1.4.2 官网直链](https://0tttt.com/files/v1.4.2/AMap-BLE-Bridge-C3-v1.4.2.apk) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.4.2/AMap-BLE-Bridge-C3-v1.4.2.apk) | [安装、试灯和构建说明](android-amap-ble-bridge/README.md) |
| ESP32-C3 固件 | [v1.4.2 官网直链](https://0tttt.com/files/v1.4.2/esp32c3-v1.4.2.merged.bin) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.4.2/esp32c3-v1.4.2.merged.bin) | [固件说明](esp32c3-traffic-light/README.md) · [接线图](esp32c3-traffic-light/WIRING.md) |
| 独立 USB 烧录工具 | [v1.0.10 官网直链](https://0tttt.com/files/v1.4.2/TrafficLightFirmwareFlasher-v1.0.10.apk) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.4.2/TrafficLightFirmwareFlasher-v1.0.10.apk) | 内置 C3 v1.4.2 · [官网接线图](https://0tttt.com/wiring.html) |

[v1.4.2 更新说明](RELEASE-v1.4.2.md) · [v1.3.3 订正版说明](RELEASE-v1.3.3.md) · [v1.3.2 更新说明](RELEASE-v1.3.2.md)

## 9.1 内置蓝牙红绿灯版

给 ESP32-C3 上电。安装集成版后，在高德「设置 → 其他 → 信号灯蓝牙」或通知栏打开设置，授权蓝牙，连接并试灯。9.1 集成版与 9.5 原版的包名相同，切换前先备份需要保留的数据。覆盖安装取决于签名和内部版本号。

## 9.5 原版 + 转发 App

安装高德官网发布的 9.5 和独立转发 App。打开转发 App，允许蓝牙扫描所需的权限，点「启动桥接」。连接 ESP32-C3 后打开高德开始导航或巡航。现有实机记录确认原版 9.5 可发送标准单灯倒计时，能否收到取决于导航场景和路口数据覆盖。

## ESP32-C3 固件

主红、黄、绿灯分别接 GPIO0、GPIO1、GPIO2。两位 74HC595 模块的 SDI、SCLK、LOAD 分别接 GPIO7、GPIO8、GPIO9。未内置限流的 188 五线直驱数码管接 GPIO5–9，每根线各串 220 Ω。可在转发 App 中选择数码管类型，并调节亮度与蜂鸣器音量。独立烧录工具可开启开机自动启动。

[在线文档](https://0tttt.com/) · [高德广播报文和示例](https://0tttt.com/broadcast.html) · [GitHub Releases](https://github.com/chendbdb/AutoNavi_Hardware/releases)
