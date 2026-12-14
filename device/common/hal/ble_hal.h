#ifndef DEVICE_BLE_HAL_H
#define DEVICE_BLE_HAL_H

/*
 * BLE 硬件抽象层（HAL）。
 *
 * 设计思路参考 LLSync SDK：核心组件与硬件抽象层分离，厂商只需实现本接口，
 * 即可让 SDK 核心适配到自己的芯片/协议栈（NimBLE / Zephyr / BlueZ / Android GattServer）。
 */

#include <stddef.h>
#include <stdint.h>

#include "device_sdk_types.h"

#ifdef __cplusplus
extern "C" {
#endif

/* ---- BLE 操作接口（厂商按芯片实现） ---- */
typedef struct {
    /** 初始化 BLE 协议栈。 */
    int (*init)(void);
    /** 开始广播（data/len 由核心构造，厂商负责填充到广播/扫描响应）。 */
    int (*start_advertising)(const uint8_t *data, size_t len);
    int (*stop_advertising)(void);
    /** 向连接推送 Notify（不要求 ATT 确认）。 */
    int (*send_notify)(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                       const uint8_t *data, size_t len);
    /** 向连接推送 Indicate（要求 ATT 确认）。 */
    int (*send_indicate)(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                         const uint8_t *data, size_t len);
    int (*disconnect)(device_conn_id_t conn_id);
} device_ble_ops_t;

/* ---- 事件回调（核心实现；HAL 在协议栈事件里调用） ---- */
typedef struct {
    int (*on_connected)(device_conn_id_t conn_id);
    int (*on_disconnected)(device_conn_id_t conn_id);
    /** 特征值被写入。核心按 attr_handle 路由（command/auth/bulk_rx）。 */
    int (*on_write)(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                    const uint8_t *data, size_t len);
    /** 特征值被读取。核心填充 out 并返回字节数（0=无数据）。 */
    size_t (*on_read)(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                      uint8_t *out, size_t out_cap);
    /** CCCD 订阅状态变化。 */
    int (*on_subscribe)(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                        uint8_t enable);
    /** MTU 协商结果。 */
    int (*on_mtu_changed)(device_conn_id_t conn_id, uint16_t mtu);
} device_ble_event_cb_t;

/* ---- Vendor Service 固定特征值集合的属性句柄 ---- */
typedef struct {
    device_attr_handle_t capabilities;
    device_attr_handle_t command;
    device_attr_handle_t response;
    device_attr_handle_t event;
    device_attr_handle_t telemetry;
    device_attr_handle_t bulk_rx;
    device_attr_handle_t bulk_tx;
    device_attr_handle_t auth;
} device_attr_handles_t;

/* ---- 注册/获取 ---- */

/** 厂商在初始化时注册 BLE 操作实现。 */
int device_ble_hal_register(const device_ble_ops_t *ops);
const device_ble_ops_t *device_ble_hal_get(void);

/** 核心在初始化时注册事件回调，传 NULL 清除。HAL 在协议栈事件里调用。 */
void device_ble_hal_set_event_cb(const device_ble_event_cb_t *cb);
const device_ble_event_cb_t *device_ble_hal_event_cb(void);

/** HAL 在 GATT 注册完成后回填属性句柄；核心据此发送 notify/indicate。 */
void device_ble_hal_set_handles(const device_attr_handles_t *handles);
const device_attr_handles_t *device_ble_hal_handles(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_BLE_HAL_H */
