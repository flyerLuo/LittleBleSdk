#ifndef DEVICE_SDK_TYPES_H
#define DEVICE_SDK_TYPES_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/** 不透明 SDK 句柄。 */
typedef struct device_sdk device_sdk_t;

/** 连接句柄。 */
typedef uint16_t device_conn_id_t;

/** 属性句柄（GATT attribute handle）。 */
typedef uint16_t device_attr_handle_t;

/**
 * BLE / GATT / 存储 / 定时器 / 日志 / 安全 / OTA 的硬件抽象层接口统一定义在
 * hal/ 目录（ble_hal.h / gatt_hal.h / storage_hal.h ...），厂商只需实现 HAL，
 * 即可适配到自己的芯片/协议栈。
 */

/** 连接/会话信息。 */
typedef struct {
    device_conn_id_t conn_id;
    uint8_t authenticated;
    uint16_t mtu;
    uint8_t cccd_response;
    uint8_t cccd_event;
    uint8_t cccd_telemetry;
} device_connection_t;

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_SDK_TYPES_H */
