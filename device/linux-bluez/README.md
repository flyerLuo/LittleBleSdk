# Linux BlueZ 平台适配

> 本目录仅提供适配设计和构建骨架。

通过 BlueZ D-Bus API 注册 GATT Application/Service，实现 `device/common/hal/` 中的
`device_ble_ops_t` / `device_gatt_ops_t`。

## 要点

- 使用 `org.bluez.GattManager1` 注册服务。
- 按 BlueZ GATT API 实现 Service/Characteristic/Descriptor 对象。
- 使用 ObjectManager 导出服务对象树。
- 使用 systemd 管理 SDK 服务进程。
- 通过 D-Bus 与业务进程隔离，避免业务逻辑直接操作 HCI。
- 调试工具：`btmon`、`bluetoothctl`、日志、D-Bus。

## 限制

Linux 镜像通常较大，不建议将 BLE 作为主要固件下载通道。BLE 用于触发升级、
查询状态或传输小型辅助固件。
