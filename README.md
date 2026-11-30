# 高德巡航信号灯 → BLE → ESP32-C3 / ESP32-S3

高德车机版 9.1 在应用进程内接收信号灯广播，并通过 BLE 把灯态发送给 ESP32。
ESP32-C3 驱动外接主灯和两路指示灯，ESP32-S3 使用开发板自带 RGB 灯。

仓库提交源码和接线说明。既有安装包可查看 [GitHub Releases](https://github.com/chendbdb/AutoNavi_Hardware/releases)。


## 子工程

| 目录 | 用途 |
| --- | --- |
| [Android 9.1](amap-auto-9.1-minimal-integrated-ble/) | BLE 桥接、设置入口和构建说明 |
| [ESP32-C3](esp32c3-traffic-light/) | 外接 LED 固件和[接线说明](esp32c3-traffic-light/WIRING.md) |
| [ESP32-S3](esp32s3-traffic-light/) | 板载 RGB 固件 |

## 数据链路

1. 高德车机版补丁发送 `AUTONAVI_STANDARD_BROADCAST_SEND`。
2. BLE 运行时从 `KEY_TYPE=60073` 信号灯广播读取灯态，优先解析 `lightsData`。车道广播独立记录到日志。
3. 运行时选择广播中的第一盏灯，将状态转换为
   `TL1,<序号>,<R|Y|G|O>,<倒计时>\n`。
4. ESP32 通过 BLE 接收指令。C3 未连接时循环显示主灯，连接后按收到的灯态显示。

## 快速部署

ESP32-C3 外接三灯：

```text
用 Arduino IDE 打开 esp32c3-traffic-light/esp32c3-traffic-light.ino
选择实际 ESP32-C3 开发板和串口
按接线修改文件顶部 RED_PIN / YELLOW_PIN / GREEN_PIN
上传
```

ESP32-S3 板载 RGB：

```text
用 Arduino IDE 打开 esp32s3-traffic-light/esp32s3-traffic-light.ino
选择与硬件一致的 ESP32-S3 板型
上传；不需要外接 LED
```

按 [Android 构建说明](amap-auto-9.1-minimal-integrated-ble/README.md) 准备底包和工具链，再构建和安装集成版高德：

```powershell
cd amap-auto-9.1-minimal-integrated-ble
.\build.ps1
adb install -r .\dist\AMapAuto_9.1.0.600087_minimal_integrated_ble.apk
```

启动高德后，打开「设置 → 其他 → 信号灯蓝牙」。也可从通知栏进入。蓝牙转发默认开启，启动自动连接，断线自动重试。
可先用红、黄、绿、关按钮验证硬件，再开始高德巡航。

修改和重签第三方 APK 可能触发签名校验，也可能受软件许可或当地法规限制；
请只处理你有权修改的安装包，并先备份。

## 默认接线

默认按“GPIO 输出高电平点亮”配置，每个 LED 必须串联 220–330Ω 电阻：

| ESP32-C3 | 器件 |
| --- | --- |
| GPIO 0 | 红灯正极 |
| GPIO 1 | 绿灯正极 |
| GPIO 2 | 黄灯正极 |
| GPIO 3 | LED3 红灯正极，主绿灯时亮 |
| GPIO 4 | LED4 绿灯正极，主红灯时亮 |
| GPIO 21 | 模式按钮，按下接 GND |
| GND | LED 负极和按钮公共地 |

如果是共阳极模块，把固件中的 `ACTIVE_HIGH` 改成 `false`。不要让裸 LED 不经限流电阻直连。
