# 高德蓝牙红绿灯

把高德车机版的灯色和倒计时通过 BLE 转发给 ESP32-C3 外接信号灯。

作者 [桃子](#作者与捐赠)

| 方案 | 安装与下载 | 源码与说明 |
| --- | --- | --- |
| 9.1 内置蓝牙红绿灯版 | [现有 APK](https://github.com/chendbdb/AutoNavi_Hardware/releases/download/gg/9.1.apk) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/gg/9.1.apk) | [9.1 构建说明](amap-auto-9.1-minimal-integrated-ble/README.md) |
| 9.5 原版 + 红绿灯转发 App | [v1.4.3 官网直链](https://0tttt.com/files/v1.4.3/AMap-BLE-Bridge-C3-v1.4.3.apk) · [GitHub 下载](https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.4.3/AMap-BLE-Bridge-C3-v1.4.3.apk) | [官网图文教程](https://0tttt.com/#troubleshooting) · [安装、试灯和构建说明](android-amap-ble-bridge/README.md) |
| ESP32-C3 固件 | [v1.4.2 官网直链](https://0tttt.com/files/v1.4.2/esp32c3-v1.4.2.merged.bin) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.4.2/esp32c3-v1.4.2.merged.bin) | [固件说明](esp32c3-traffic-light/README.md) · [接线图](esp32c3-traffic-light/WIRING.md) |
| 独立 USB 烧录工具 | [v1.0.10 官网直链](https://0tttt.com/files/v1.4.2/TrafficLightFirmwareFlasher-v1.0.10.apk) · [加速](https://ghfast.top/https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.4.2/TrafficLightFirmwareFlasher-v1.0.10.apk) | 内置 C3 v1.4.2 · [官网接线图](https://0tttt.com/wiring.html) |

[v1.4.3 更新说明](RELEASE-v1.4.3.md) · [v1.4.2 更新说明](RELEASE-v1.4.2.md) · [v1.3.3 订正版说明](RELEASE-v1.3.3.md)

## 9.1 内置蓝牙红绿灯版

给 ESP32-C3 上电。安装集成版后，在高德「设置 → 其他 → 信号灯蓝牙」或通知栏打开设置，授权蓝牙，连接并试灯。9.1 集成版与 9.5 原版的包名相同，切换前先备份需要保留的数据。覆盖安装取决于签名和内部版本号。

## 9.5 原版 + 转发 App

在同一台 Android 设备安装高德官网发布的 9.5 和独立转发 App。先点「启动桥接」并允许蓝牙权限。连接 ESP32-C3 后，点击首页的「打开高德地图车机版」，在高德中开始导航或巡航。现有实机记录确认原版 9.5 可发送标准单灯倒计时，能否收到取决于导航场景和路口数据覆盖。

高德通过 Android 广播发送灯态，转发 App 解析后通过 BLE 发给 C3，由 C3 驱动三色灯和数码管。首页底部的「设置」用于选择数码管、调音量和亮度，「固件烧录」用于检测芯片及写入固件。[车机版使用逻辑](https://0tttt.com/#logic) · [广播字段与实测示例](https://0tttt.com/broadcast.html)

## ESP32-C3 固件

主红、黄、绿灯分别接 GPIO0、GPIO1、GPIO2。两位 74HC595 模块的 SDI、SCLK、LOAD 分别接 GPIO7、GPIO8、GPIO9。未内置限流的 188 五线直驱数码管接 GPIO5–9，每根线各串 220 Ω。可在转发 App 中选择数码管类型，并调节亮度与蜂鸣器音量。独立烧录工具可开启开机自动启动。

[在线文档](https://0tttt.com/) · [高德广播报文和示例](https://0tttt.com/broadcast.html) · [GitHub Releases](https://github.com/chendbdb/AutoNavi_Hardware/releases)

## 作者与捐赠

项目作者 **桃子**，抖音号 **938017796**。点击二维码可查看原图，用对应 App 扫码。

| 抖音 | 支付宝捐赠 | 微信捐赠 |
| :---: | :---: | :---: |
| <a href="files/author/douyin.jpg"><img src="files/author/douyin.jpg" width="140" alt="桃子的抖音二维码"></a> | <a href="files/author/alipay.jpg"><img src="files/author/alipay.jpg" width="140" alt="支付宝捐赠二维码"></a> | <a href="files/author/wechat-pay.jpg"><img src="files/author/wechat-pay.jpg" width="140" alt="微信捐赠二维码"></a> |

[官网作者与捐赠](https://0tttt.com/#author)
