# 转发 App v1.3.3 订正版

- 修正「USB 烧录 ESP32-C3」的内置固件按钮和校验结果文案，两处统一显示「内置 C3 v1.3.2 · 巡航直行优先」。
- 重新构建并签名转发 APK。已从成品提取 `assets/firmware/c3.merged.bin`，确认其 4 MiB 镜像与公开下载的 [C3 v1.3.2 合并固件](https://0tttt.com/files/v1.3.2/esp32c3-three-lights-dual-digit.merged.bin) 的 SHA-256 一致。
- 转发 App v1.3.2 可以直接覆盖升级。官网旧版转发 App v1.2.2 的签名不同，需先卸载旧版。

安装后，在转发 App 打开「USB 烧录 ESP32-C3」，选择内置 C3 v1.3.2 固件。独立 USB 烧录工具仍提供 v1.0.7。

[官网下载](https://0tttt.com/#downloads) · [上个版本说明](RELEASE-v1.3.2.md)
