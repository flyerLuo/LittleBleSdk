# Zephyr 平台适配

> 本目录仅提供适配设计和构建骨架。

nRF52 / nRF53 及通用 MCU 的 Zephyr 设备端适配，实现 `device/common/hal/` 中的
`device_ble_ops_t` / `device_gatt_ops_t`。

## 要点

- 使用 Zephyr Bluetooth GATT Server API 注册服务。
- 使用 Settings 子系统持久化配置（实现 `storage_hal`）。
- 使用 MCUmgr / SMP 作为设备管理和 BLE OTA 可选基础。
- 使用 MCUboot 验证签名镜像、执行升级和回滚。
- 使用 Kconfig 控制功能裁剪，生成最小/完整配置。

## 接入

通过 Zephyr Module 引入，在 `zephyr/module.yml` 声明，构建时依赖 `device/common`，
实现 HAL 接口并注册。
