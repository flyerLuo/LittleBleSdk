# ESP-IDF NimBLE 设备接入

`example/` 是可独立构建的 BLE 外设工程。它链接 C 核心、NimBLE 适配与由共享协议生成的 nanopb 源码。示例和 CI 固定使用 ESP-IDF **v5.4.4**，构建目标为 ESP32 和 ESP32-C3。[ESP-IDF NimBLE 文档](https://docs.espressif.com/projects/esp-idf/en/v5.4.4/esp32/api-reference/bluetooth/nimble/index.html)

## 构建、烧录和手机联调

在已加载 ESP-IDF 环境的终端中，进入 `device/esp-idf/example`。以 ESP32-C3 为例。

```sh
idf.py set-target esp32c3
idf.py build
idf.py -p COM5 flash monitor
```

原版 ESP32 使用 `idf.py set-target esp32`。把 `COM5` 换成开发板实际串口，例如 Linux 下的 `/dev/ttyUSB0`。构建输出位于 `build/`，可用 `idf.py size` 查看 RAM 和 Flash 占用。

手机扫描 `LittleBle Demo`，也可用共享 Vendor Service UUID 过滤。Android 或 iOS SDK 完成能力查询后进入 `READY`。示例提供以下请求。

| 请求 | 示例行为 |
| --- | --- |
| GET_CAPABILITIES | 返回 `littleble.demo`、目标型号、协议 1.0、4096 字节入站上限、单连接 |
| GET_DEVICE_INFO | 返回示例厂商、目标型号、固件版本 |
| GET_STATUS | 返回启动以来的毫秒数和 UTF-8 状态 `{"online":true}` |
| GET_CONFIG | 返回只读快照，revision 为 1 |
| SUBSCRIBE | 订阅 `telemetry.demo`，周期 250–10000 ms。发送空话题列表停止推送 |
| DIAGNOSTIC_READ | 传入 `uptime_ms`，返回包含启动时长的 JSON |
| OTA_QUERY | 返回 `IDLE` |

遥测也要求手机订阅 Telemetry 特征值的 Notify。断连后，示例停止定时器并恢复广播，手机重连后可重新订阅。两端 SDK 的真机验收见 [硬件验证清单](../../test/hardware/README.md)。

## 嵌入现有 ESP-IDF 固件

将完整仓库保留在项目的第三方依赖目录，使适配组件可访问 `device/common` 和 `protocol/uuid`。把 `device/esp-idf` 加入项目顶层的 `EXTRA_COMPONENT_DIRS`，并在调用 SDK 的组件中添加 `PRIV_REQUIRES esp-idf`。将示例的 NimBLE 外设配置合并到项目的 `sdkconfig.defaults`，并核对已有 `sdkconfig` 是否覆盖这些默认值。

启动时调用 `littleble_esp_init(&sdk, &config, "产品广播名")`。用 `device_sdk_register_read_handler` 注册产品读取命令，然后调用 `littleble_esp_start(sdk)`。查看 [示例入口](example/main/main.c) 中的注册和 nanopb 编码。SDK 用 NVS 初始化返回值报告错误，NVS 分区迁移与恢复由宿主负责。启动结果为成功表示 NimBLE 已开始启动，广播会在 host sync 之后发出。

该组件独占 NimBLE host 并由固件在一次启动中初始化。广播名限 1–29 字节，服务 UUID 在主广播包中，完整名称在扫描响应中。默认示例使用单连接。产品增大连接数时需要同时调整 SDK 配置、NimBLE 和芯片的连接资源，并按每条连接保存业务订阅状态。

业务读取回调运行在 NimBLE host 上，应快速读取缓存并返回。采样、Flash 或外设 I/O 在业务任务中执行。应用向 host 投递任务后再调用 SDK，示例用 NimBLE callout 演示定时推送。固件需要已有 NimBLE host、自定义 GATT 服务注册流程或其他芯片时，可实现 `device/common/hal/` 中的接口接入同一核心。

开发示例使用公开数据和开发 UUID。配置写入、设备动作和 OTA 传输需要设备认证与签名信任设计，当前协议分发层拒绝这些命令。
