/* ble_gap.h — NimBLE 桩（仅用于语法检查） */
#ifndef STUB_BLE_GAP_H
#define STUB_BLE_GAP_H

#include <stdint.h>
#include "host/ble_hs.h"

/* ---- 事件类型 ---- */
#define BLE_GAP_EVENT_CONNECT       0
#define BLE_GAP_EVENT_DISCONNECT    1
#define BLE_GAP_EVENT_ADV_COMPLETE  2
#define BLE_GAP_EVENT_MTU           3
#define BLE_GAP_EVENT_SUBSCRIBE     4

/* ---- 广播参数常量 ---- */
#define BLE_GAP_CONN_MODE_UND  0
#define BLE_GAP_DISC_MODE_GEN  0
#define BLE_HS_ADV_F_DISC_GEN      0x01
#define BLE_HS_ADV_F_BREDR_UNSUP   0x04

/* ---- 事件结构 ---- */
struct ble_gap_event {
    int type;
    struct {
        int status;
        uint16_t conn_handle;
    } connect;
    struct {
        struct {
            uint16_t conn_handle;
        } conn;
        int reason;
    } disconnect;
    struct {
        uint16_t conn_handle;
        uint16_t value;
    } mtu;
    struct {
        uint16_t conn_handle;
        uint16_t attr_handle;
        uint8_t cur_notify;
    } subscribe;
};

/* ---- 广播结构 ---- */
struct ble_gap_adv_params {
    uint8_t conn_mode;
    uint8_t disc_mode;
};

struct ble_hs_adv_fields {
    uint8_t flags;
    const ble_uuid128_t *uuids128;
    uint8_t num_uuids128;
    uint8_t uuids128_is_complete;
    const uint8_t *name;
    uint8_t name_len;
    uint8_t name_is_complete;
};

/* ---- 广播函数 ---- */
int ble_gap_adv_set_fields(const struct ble_hs_adv_fields *adv_fields);
int ble_gap_adv_rsp_set_fields(const struct ble_hs_adv_fields *fields);
int ble_gap_adv_active(void);
int ble_gap_adv_start(uint8_t own_addr_type, const void *direct_addr,
                      int32_t duration_ms, const struct ble_gap_adv_params *adv_params,
                      int (*cb)(struct ble_gap_event *, void *), void *cb_arg);
int ble_gap_adv_stop(void);
int ble_gap_terminate(uint16_t conn_handle, uint8_t hci_reason);

#endif /* STUB_BLE_GAP_H */
