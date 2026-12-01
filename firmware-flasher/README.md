# USB 烧录 ESP32-C3

烧录页面由[高德红绿灯转发 App](../android-amap-ble-bridge/)内置。在支持 USB OTG 的 Android 设备上，使用数据线连接 C3，在 App 首页打开「USB 烧录 ESP32-C3」。

1. 刷新 USB 列表并检测芯片。
2. 选择内置 C3 外接灯固件，或导入 4 MiB 的 [C3 合并镜像](https://github.com/chendbdb/AutoNavi_Hardware/releases/download/v1.1.0/esp32c3-traffic-light.merged.bin)。
3. 点击「开始烧录」并授权 USB。等待 Flash 校验通过，再按开发板 RESET 或 EN。

USB 握手超时时，按住 BOOT，按一下 RESET 或 EN，然后松开 BOOT 重试。导入的合并镜像从 0x0 写入，覆盖范围内原数据可能被擦除。

`src/` 和 `assets/` 由转发 App 构建复用。USB 串口组件是 [usb-serial-for-android 3.9.0](https://github.com/mik3y/usb-serial-for-android/tree/3.9.0)，[许可证](assets/licenses/usb-serial-for-android.txt)随源码和 APK 保留。
