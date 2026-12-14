# Android 设备端 GATT Server 适配

Android 设备通过以下系统 API 提供 Peripheral 能力：

- `BluetoothLeAdvertiser`：广播。
- `BluetoothGattServer`：注册 GATT 服务和接收读写。
- `BluetoothGattServerCallback`：处理连接、读写、CCCD 订阅。
- `notifyCharacteristicChanged`：向客户端推送数据。

## 要点

- Android API 33 起优先使用带明确 `value` 参数的新 `notifyCharacteristicChanged`。
- 需处理蓝牙权限、蓝牙开关、后台服务、厂商系统限制、服务进程被杀后的恢复。

## 说明

本目录为 Android 设备端（Peripheral）适配的设计与示例占位。核心逻辑复用
`device/common` 的 C 层，通过 JNI 桥接，或直接以 Kotlin 实现等价设备端逻辑。
