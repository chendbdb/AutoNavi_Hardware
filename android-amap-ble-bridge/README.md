# 高德 9.5 红绿灯转发 App

独立 Android 应用，支持 Android 8.0 及以上。通过本机红绿灯广播处理灯色和倒计时，并连接 ESP32-C3。App 同时提供 USB OTG 固件烧录入口。

## 使用方法

1. 在[高德官方下载页](https://www.amapauto.com/download)下载并安装 9.5 原版。
2. 安装本项目构建的转发 App，开启蓝牙和应用请求的权限。
3. 在转发 App 点击「启动桥接」，等待状态显示已连接 AMAP-TRAFFIC-LIGHT。也可使用红、黄、绿、关按钮试灯。
4. 切到高德开始导航或巡航。应用处理 `AUTONAVI_STANDARD_BROADCAST_SEND` 中的 `KEY_TYPE=60073`。巡航灯组发给支持该功能的固件，其余使用 `TL1`。
5. 如需烧录，在转发 App 首页点「USB 烧录 ESP32-C3」。手机需支持 USB OTG。使用[固件和接线说明](../esp32c3-traffic-light/README.md)核对板型，选择内置的 C3 v1.4.0 固件或导入合并镜像。

巡航首页和悬浮窗优先显示直行灯。全屏查看三方向灯态、车道通行方向及当前道路。连接新版 C3 后，App 的「蜂鸣器提示音」开关会同步到设备。

## 设备设置

- 「整 10 秒提示音」在 30、20、10 秒等正整十秒短鸣一次，受蜂鸣器总开关控制。
- 「数码管水平镜像」用于挡风玻璃反射。默认直接观看。
- 「主红黄绿 LED 公共端」默认接 GND（共阴）。选择接 3.3 V（共阳）时，按实际接线将公共阳极接 3.3 V，各阴极经限流电阻接对应 GPIO。
- 「开机自动启动桥接」在系统开机后于后台启动桥接。须先授予蓝牙权限，部分车机还需允许应用自启动。

使用同一签名直接覆盖升级会保留 App 设置。前三项设备设置需要 C3 v1.4.0 固件，连接后同步。

## 从源码构建

准备 JDK 17、Android SDK Platform 34。Windows 在本目录用 PowerShell 运行：

```powershell
.\gradlew.bat assembleDebug
```

APK 输出为 `app/build/outputs/apk/debug/app-debug.apk`。USB 烧录界面复用同级 [firmware-flasher](../firmware-flasher/) 的源码、C3 固件资源和 USB 串口依赖。首次构建需要获取 Gradle 和 Android Gradle 插件。

## 验证

原版 9.5.0.600013 已在 Android 12 手机上确认进入地图，并收到真实单灯红灯倒计时。实测桥接连接到 C3 的 GATT 服务。试灯、实际导航广播、USB 写入是三个不同的验证环节。

公开下载的桥接 App v1.2.1 与新版签名不同。请先卸载旧桥接 App 再安装新版。
