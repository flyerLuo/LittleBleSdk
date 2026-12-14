# Device SDK C99 核心

设备端核心通过 BLE 与 GATT HAL 接入协议栈。它提供有界的连接与分片组装、能力查询、公开读取命令路由以及订阅感知的遥测和事件推送。Android 和 iOS 使用同一套 `protocol/proto` 与 `protocol/uuid` 定义。

| 入口 | 用途 |
| --- | --- |
| `include/device_sdk.h` | 初始化、启动、关闭、业务读取注册、数据推送 |
| `hal/` | BLE、GATT 与可选的存储、日志、定时、密码和 OTA 适配接口 |
| `protocol/generated/` | 从共享 .proto 生成的 nanopb 类型，供业务读取和推送编码 |
| `sources.cmake` | 本机和 ESP-IDF 共用的源码和头文件清单 |

核心每个进程支持一个 SDK 实例，默认 1 条连接，最多 4 条。启动后，外部调用和 BLE 回调需串行执行。命令回调可返回最多 512 字节的 Protobuf 或业务约定的数据，回调输出和输入的存储仅在本次调用中有效。设备信息、状态和其他业务内容由硬件集成方提供。BLE 与 GATT 桩只用于主机验证。

## 本机构建和测试

```sh
cmake -S device/common -B build/device
cmake --build build/device --config Debug
ctest --test-dir build/device -C Debug --output-on-failure
```

Windows 也可在含 CMake、Ninja 和 C 编译器的终端中运行 `device\common\tests\build.cmd`，用 `CC_EXE` 指定编译器。

修改共享协议时按 [protocol-cli](../../tools/protocol-cli/README.md) 重新生成 nanopb 源码。ESP32 固件接入和烧录见 [ESP-IDF](../esp-idf/README.md)，其他芯片可实现 `device/common/hal/` 中的接口接入。
