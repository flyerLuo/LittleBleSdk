/* ble_gatt.h — NimBLE 桩（仅用于语法检查） */
#ifndef STUB_BLE_GATT_H
#define STUB_BLE_GATT_H

#include <stdint.h>
#include "host/ble_hs.h"

/* ---- 服务/特征值常量 ---- */
#define BLE_GATT_SVC_TYPE_PRIMARY 0
#define BLE_GATT_CHR_F_READ           0x0002
#define BLE_GATT_CHR_F_WRITE          0x0008
#define BLE_GATT_CHR_F_WRITE_NO_RSP   0x0004
#define BLE_GATT_CHR_F_NOTIFY         0x0010
#define BLE_GATT_CHR_F_INDICATE       0x0020

/* ---- access 操作类型 ---- */
#define BLE_GATT_ACCESS_OP_READ_CHR   0
#define BLE_GATT_ACCESS_OP_WRITE_CHR  1

/* ---- 属性错误码 ---- */
#define BLE_ATT_ERR_INSUFFICIENT_RES         0x80
#define BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN   0x0d
#define BLE_ATT_ERR_UNLIKELY                 0x0e

/* ---- 注册操作类型 ---- */
#define BLE_GATT_REGISTER_OP_SVC 0
#define BLE_GATT_REGISTER_OP_CHR 1

/* ---- GATT 服务/特征值定义 ---- */
struct ble_gatt_access_ctxt {
    uint16_t op;
    struct os_mbuf *om;
};

typedef int (*ble_gatt_access_fn)(uint16_t conn_handle, uint16_t attr_handle,
                                  struct ble_gatt_access_ctxt *ctxt, void *arg);

struct ble_gatt_chr_def {
    const ble_uuid_t *uuid;
    ble_gatt_access_fn access_cb;
    uint16_t flags;
    uint16_t *val_handle; /* 真实 NimBLE API 为指针，由栈填充 */
};

struct ble_gatt_svc_def {
    uint8_t type;
    const ble_uuid_t *uuid;
    struct ble_gatt_chr_def *characteristics;
};

struct ble_gatt_register_ctxt {
    int op;
    union {
        struct {
            const struct ble_gatt_svc_def *svc_def;
        } svc;
        struct {
            uint16_t val_handle;
            const struct ble_gatt_chr_def *chr_def;
        } chr;
    };
};

/* ---- GATT Server 函数 ---- */
int ble_gatts_count_cfg(const struct ble_gatt_svc_def *svcs);
int ble_gatts_add_svcs(const struct ble_gatt_svc_def *svcs);
int ble_gatts_notify_custom(uint16_t conn_handle, uint16_t attr_handle, struct os_mbuf *om);
int ble_gatts_indicate_custom(uint16_t conn_handle, uint16_t attr_handle, struct os_mbuf *om);

#endif /* STUB_BLE_GATT_H */
