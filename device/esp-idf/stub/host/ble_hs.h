/* ble_hs.h — NimBLE 桩（仅用于语法检查） */
#ifndef STUB_BLE_HS_H
#define STUB_BLE_HS_H

#include <stdint.h>
#include <stddef.h>

/* ---- UUID ---- */
#define BLE_UUID_TYPE_128 128
typedef struct {
    uint8_t type;
} ble_uuid_t;

typedef struct {
    ble_uuid_t u;
    uint8_t value[16];
} ble_uuid128_t;

#define BLE_UUID128_INIT(...) ((ble_uuid128_t) { .u = { BLE_UUID_TYPE_128 }, .value = { __VA_ARGS__ } })

#define BLE_UUID_STR_LEN 37

int ble_uuid_cmp(const ble_uuid_t *a, const ble_uuid_t *b);
char *ble_uuid_to_str(const ble_uuid_t *uuid, char *dst);

/* ---- 连接句柄 / 常量 ---- */
#define BLE_HS_CONN_HANDLE_NONE 0xffff
#define BLE_HS_FOREVER 0x7fffffff
#define BLE_HS_ENOMEM 1
#define BLE_OWN_ADDR_PUBLIC 0
#define BLE_ERR_REMOTE_USER_TERM_CONN 0x13

/* ---- mbuf ---- */
struct os_mbuf;

struct os_mbuf *ble_hs_mbuf_from_flat(const void *buf, uint16_t len);
#define OS_MBUF_PKTLEN(om) ((size_t)0) /* 桩：仅语法检查 */

int os_mbuf_copydata(const struct os_mbuf *om, int off, int len, void *dst);
int os_mbuf_append(struct os_mbuf *om, const void *data, uint16_t len);
int os_mbuf_free_chain(struct os_mbuf *om);

/* ---- host 配置 ---- */
struct ble_gatt_register_ctxt;
typedef void (*ble_hs_cfg_sync_cb_t)(void);
typedef void (*ble_hs_cfg_reset_cb_t)(int reason);
typedef void (*ble_hs_cfg_gatts_register_cb_t)(struct ble_gatt_register_ctxt *ctxt, void *arg);

struct ble_hs_cfg {
    ble_hs_cfg_sync_cb_t sync_cb;
    ble_hs_cfg_reset_cb_t reset_cb;
    ble_hs_cfg_gatts_register_cb_t gatts_register_cb;
    uint8_t max_connections;
    uint16_t max_hs_attrs;
    uint8_t max_gattc_procs;
};
extern struct ble_hs_cfg ble_hs_cfg;

/* ---- GAP 事件回调 ---- */
struct ble_gap_event;
extern int (*ble_gap_event_cb)(struct ble_gap_event *event, void *arg);

#endif /* STUB_BLE_HS_H */
