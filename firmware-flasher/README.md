# USB 烧录 ESP32-C3

独立烧录工具 v1.0.5 和[高德红绿灯转发 App](../android-amap-ble-bridge/)均内置 C3 v1.2.1 固件。在支持 USB OTG 的 Android 设备上，打开独立工具，或在转发 App 首页打开「USB 烧录 ESP32-C3」。

1. 刷新 USB 列表并检测芯片。
2. 选择内置 C3 v1.2.1 固件，或导入 4 MiB 的 [C3 合并镜像](https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.2.1/esp32c3-cruise-74hc595.merged.bin)。
3. 点击「开始烧录」并授权 USB。等待 Flash 校验通过，再按开发板 RESET 或 EN。

USB 握手超时时，按住 BOOT，按一下 RESET 或 EN，然后松开 BOOT 重试。导入的合并镜像从 0x0 写入，覆盖范围内原数据可能被擦除。

[官网烧录工具下载](https://0tttt.com/files/TrafficLightFirmwareFlasher.apk) · [官网接线说明](https://0tttt.com/wiring.html)

官网旧独立烧录工具与 v1.0.5 的签名不同，已安装旧工具时，先卸载「信号灯固件烧录」再安装新版。

`src/` 和 `assets/` 由转发 App 构建复用。USB 串口组件是 [usb-serial-for-android 3.9.0](https://github.com/mik3y/usb-serial-for-android/tree/3.9.0)，[许可证](assets/licenses/usb-serial-for-android.txt)随源码和 APK 保留。
