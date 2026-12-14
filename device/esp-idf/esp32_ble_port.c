/*
 * esp32_ble_port.c — ESP32 NimBLE 平台适配（HAL 实现示例）。
 *
 * 实现 hal/ble_hal.h 与 hal/gatt_hal.h，把 device_sdk_core 接到 ESP32 NimBLE：
 *   - 服务表由核心定义（vendor_service_table），这里只负责转成 NimBLE 结构；
 *   - 协议栈事件通过 device_ble_event_cb_t 回调解耦，不直接调用核心函数。
 *
 * 依赖 ESP-IDF + esp-nimble；具体 API 签名随 IDF 版本变化，量产前需核对。
 */

#include <string.h>

#include "sdkconfig.h"
#include "esp_log.h"
#include "nvs_flash.h"

#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "host/ble_hs.h"
#include "host/ble_gap.h"
#include "host/ble_gatt.h"
#include "host/util/util.h"
#include "services/gap/ble_svc_gap.h"
#include "services/gatt/ble_svc_gatt.h"

#include "littleble_esp.h"
#include "device_sdk_error.h"
#include "hal/ble_hal.h"
#include "hal/gatt_hal.h"
#include "gatt/vendor_service.h"

#define TAG "esp32_ble_port"

/* 单次 GATT 读写缓冲上限（有界）。 */
#define ESP32_BLE_MAX_WRITE 512
/* 服务表可容纳的特征值数量（Vendor Service 当前 8 个）。 */
#define ESP32_MAX_CHARS 16

static device_sdk_t *g_sdk;
static uint16_t g_connections[CONFIG_BT_NIMBLE_MAX_CONNECTIONS];
static size_t g_connection_count;
static size_t g_connection_limit;
static char g_device_name[30];
static uint8_t g_own_address_type;
static uint8_t g_ble_initialized;
static uint8_t g_service_table_registered;
static uint8_t g_host_synced;
static uint8_t g_host_started;
static uint8_t g_advertising_requested;

/* ---- 数据驱动注册所需的静态存储 ---- */
static ble_uuid128_t g_service_uuid;
static ble_uuid128_t g_char_uuids[ESP32_MAX_CHARS];
static const char *g_char_uuid_strings[ESP32_MAX_CHARS];
static struct ble_gatt_chr_def g_char_defs[ESP32_MAX_CHARS + 1];
static struct ble_gatt_svc_def g_service_defs[2];

static int esp32_start_advertising(const uint8_t *data, size_t length);

static void resume_advertising(void)
{
    if (g_advertising_requested && g_connection_count < g_connection_limit) {
        int result = esp32_start_advertising(NULL, 0);
        if (result != 0) ESP_LOGE(TAG, "Advertising failed: %d", result);
    }
}

static void on_host_sync(void)
{
    int result = ble_hs_util_ensure_addr(0);
    if (result == 0) result = ble_hs_id_infer_auto(0, &g_own_address_type);
    if (result != 0) {
        ESP_LOGE(TAG, "BLE address unavailable: %d", result);
        return;
    }
    g_host_synced = 1;
    resume_advertising();
}

static void forget_connection(uint16_t conn_handle)
{
    const device_ble_event_cb_t *callbacks = device_ble_hal_event_cb();
    size_t i;
    for (i = 0; i < g_connection_count; ++i) {
        if (g_connections[i] == conn_handle) {
            g_connections[i] = g_connections[--g_connection_count];
            break;
        }
    }
    if (callbacks->on_disconnected) callbacks->on_disconnected(conn_handle);
}

static void on_host_reset(int reason)
{
    g_host_synced = 0;
    while (g_connection_count != 0) forget_connection(g_connections[0]);
    ESP_LOGW(TAG, "NimBLE host reset: %d", reason);
}

/* ---- UUID 字符串 -> ble_uuid128（BLE 使用小端序） ---- */

/** 把十六进制字符转为数值，非法返回 -1。 */
static int hex_digit_value(char c)
{
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

/** 解析 UUID 字符串并转为 NimBLE 小端格式。 */
static int uuid_string_to_ble128(const char *text, ble_uuid128_t *out)
{
    uint8_t bytes[16];
    int position = 0;
    int i;

    for (i = 0; text[i] != '\0' && position < 32; ++i) {
        int value;

        if (text[i] == '-') {
            continue;
        }
        value = hex_digit_value(text[i]);
        if (value < 0) {
            return -1;
        }
        if (position % 2 == 0) {
            bytes[position / 2] = (uint8_t)(value << 4);
        } else {
            bytes[position / 2] |= (uint8_t)value;
        }
        ++position;
    }
    if (position != 32) {
        return -1;
    }

    /* 字符串按大端书写，NimBLE 要求小端存放。 */
    for (i = 0; i < 16; ++i) {
        out->value[i] = bytes[15 - i];
    }
    out->u.type = BLE_UUID_TYPE_128;
    return 0;
}

/* ---- 属性标志转换：DEVICE_CHAR_FLAG_* -> NimBLE ---- */

/** 把特征标志转换为 NimBLE 属性位。 */
static uint16_t char_flags_to_nimble(uint16_t flags)
{
    uint16_t result = 0;

    if (flags & DEVICE_CHAR_FLAG_READ) result |= BLE_GATT_CHR_F_READ;
    if (flags & DEVICE_CHAR_FLAG_WRITE) result |= BLE_GATT_CHR_F_WRITE;
    if (flags & DEVICE_CHAR_FLAG_WRITE_NR) result |= BLE_GATT_CHR_F_WRITE_NO_RSP;
    if (flags & DEVICE_CHAR_FLAG_NOTIFY) result |= BLE_GATT_CHR_F_NOTIFY;
    if (flags & DEVICE_CHAR_FLAG_INDICATE) result |= BLE_GATT_CHR_F_INDICATE;
    return result;
}

/* ---- GATT access 回调：READ 转发 on_read，WRITE 转发 on_write ---- */

/** GATT 读写回调，转发到核心事件回调。 */
static int gatt_access_cb(uint16_t conn_handle, uint16_t attr_handle,
                          struct ble_gatt_access_ctxt *ctxt, void *arg)
{
    const device_ble_event_cb_t *callbacks = device_ble_hal_event_cb();

    (void)arg;

    if (ctxt->op == BLE_GATT_ACCESS_OP_READ_CHR) {
        uint8_t buffer[ESP32_BLE_MAX_WRITE];
        size_t length;

        if (!callbacks || !callbacks->on_read) {
            return BLE_ATT_ERR_UNLIKELY;
        }
        length = callbacks->on_read(conn_handle, attr_handle, buffer, sizeof(buffer));
        if (length == 0) {
            return BLE_ATT_ERR_INSUFFICIENT_RES;
        }
        return os_mbuf_append(ctxt->om, buffer, length) == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
    }

    if (ctxt->op == BLE_GATT_ACCESS_OP_WRITE_CHR) {
        uint8_t buffer[ESP32_BLE_MAX_WRITE];
        size_t length = OS_MBUF_PKTLEN(ctxt->om);

        if (length == 0 || length > sizeof(buffer)) {
            return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
        }
        if (os_mbuf_copydata(ctxt->om, 0, length, buffer) != 0) {
            return BLE_ATT_ERR_UNLIKELY;
        }
        if (!callbacks || !callbacks->on_write) {
            return BLE_ATT_ERR_UNLIKELY;
        }
        return callbacks->on_write(conn_handle, attr_handle, buffer, length) == 0
                   ? 0
                   : BLE_ATT_ERR_UNLIKELY;
    }

    return BLE_ATT_ERR_UNLIKELY;
}

/* ---- GATT 注册完成后按 UUID 回填属性句柄 ---- */

/** 按 UUID 回填已注册特征的属性句柄。 */
static void record_char_handle(const ble_uuid_t *uuid, uint16_t value_handle)
{
    device_attr_handles_t handles;
    int i;

    memcpy(&handles, device_ble_hal_handles(), sizeof(handles));
    for (i = 0; i < ESP32_MAX_CHARS; ++i) {
        if (g_char_uuid_strings[i] && ble_uuid_cmp(uuid, &g_char_uuids[i].u) == 0) {
            vendor_service_set_handle(&handles, g_char_uuid_strings[i], value_handle);
            break;
        }
    }
    device_ble_hal_set_handles(&handles);
}

/** GATT 注册回调，登记特征值句柄。 */
static void gatt_register_cb(struct ble_gatt_register_ctxt *ctxt, void *arg)
{
    (void)arg;

    if (ctxt->op == BLE_GATT_REGISTER_OP_CHR) {
        record_char_handle(ctxt->chr.chr_def->uuid, ctxt->chr.val_handle);
    }
}

/* ---- GAP 事件：转译为 device_ble_event_cb_t ---- */

/** 处理 GAP 事件并转译为核心事件。 */
static int gap_event_cb(struct ble_gap_event *event, void *arg)
{
    const device_ble_event_cb_t *callbacks = device_ble_hal_event_cb();

    (void)arg;

    switch (event->type) {
    case BLE_GAP_EVENT_CONNECT:
        if (event->connect.status == 0) {
            uint16_t conn = event->connect.conn_handle;
            if (g_connection_count >= g_connection_limit ||
                !callbacks->on_connected || callbacks->on_connected(conn) != 0) {
                int result = ble_gap_terminate(conn, BLE_ERR_REMOTE_USER_TERM_CONN);
                if (result != 0) ESP_LOGW(TAG, "Reject connection failed: %d", result);
                return 0;
            }
            g_connections[g_connection_count++] = conn;
        }
        resume_advertising();
        return 0;

    case BLE_GAP_EVENT_DISCONNECT:
        forget_connection(event->disconnect.conn.conn_handle);
        resume_advertising();
        return 0;

    case BLE_GAP_EVENT_ADV_COMPLETE:
        resume_advertising();
        return 0;

    case BLE_GAP_EVENT_MTU:
        if (callbacks->on_mtu_changed) {
            callbacks->on_mtu_changed(event->mtu.conn_handle, event->mtu.value);
        }
        return 0;

    case BLE_GAP_EVENT_SUBSCRIBE:
        if (callbacks && callbacks->on_subscribe) {
            callbacks->on_subscribe(event->subscribe.conn_handle,
                                    event->subscribe.attr_handle,
                                    event->subscribe.cur_notify ? 1 : 0);
        }
        return 0;

    default:
        return 0;
    }
}

/** NimBLE 主机任务入口，运行协议栈循环。 */
static void host_task(void *parameter)
{
    (void)parameter;
    nimble_port_run();
    nimble_port_freertos_deinit();
}

/* ---- device_ble_ops_t 实现 ---- */

/* Application owns NVS. Never erase the application's default partition. */
static int esp32_ble_init(void)
{
    int result;
    if (g_ble_initialized) return 0;

    result = nvs_flash_init();
    if (result != ESP_OK) return result;
    result = nimble_port_init();
    if (result != ESP_OK) return result;

    ble_svc_gap_init();
    ble_svc_gatt_init();
    result = ble_svc_gap_device_name_set(g_device_name);
    if (result != 0) {
        nimble_port_deinit();
        return result;
    }
    ble_hs_cfg.sync_cb = on_host_sync;
    ble_hs_cfg.reset_cb = on_host_reset;
    ble_hs_cfg.gatts_register_cb = gatt_register_cb;
    g_ble_initialized = 1;
    return 0;
}

/** 配置广播字段并启动广播。 */
static int esp32_start_advertising(const uint8_t *data, size_t length)
{
    struct ble_gap_adv_params adv_params = {0};
    struct ble_hs_adv_fields adv_fields = {0};
    struct ble_hs_adv_fields scan_response = {0};
    int result;

    (void)data;
    (void)length;

    g_advertising_requested = 1;
    if (!g_host_synced) {
        /* on_host_sync 会在协议栈就绪后重试。 */
        return 0;
    }

    if (g_connection_count >= g_connection_limit || ble_gap_adv_active()) return 0;

    adv_params.conn_mode = BLE_GAP_CONN_MODE_UND;
    adv_params.disc_mode = BLE_GAP_DISC_MODE_GEN;

    adv_fields.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
    adv_fields.uuids128 = &g_service_uuid;
    adv_fields.num_uuids128 = 1;
    adv_fields.uuids128_is_complete = 1;

    result = ble_gap_adv_set_fields(&adv_fields);
    if (result != 0) {
        return result;
    }
    scan_response.name = (uint8_t *)g_device_name;
    scan_response.name_len = (uint8_t)strlen(g_device_name);
    scan_response.name_is_complete = 1;
    result = ble_gap_adv_rsp_set_fields(&scan_response);
    if (result != 0) return result;

    return ble_gap_adv_start(g_own_address_type, NULL, BLE_HS_FOREVER,
                             &adv_params, gap_event_cb, NULL);
}

/** 停止广播并清除广播请求标记。 */
static int esp32_stop_advertising(void)
{
    int result = 0;
    g_advertising_requested = 0;
    if (g_host_synced && ble_gap_adv_active()) {
        result = ble_gap_adv_stop();
        if (result != 0) g_advertising_requested = 1;
    }
    return result;
}

/** 通过通知发送数据，失败返回错误码。 */
static int esp32_send_notify(uint16_t conn_id, uint16_t attr_handle,
                             const uint8_t *data, size_t length)
{
    struct os_mbuf *buffer = ble_hs_mbuf_from_flat(data, length);

    if (!buffer) {
        return BLE_HS_ENOMEM;
    }
    /* NimBLE consumes the mbuf on both success and failure. */
    return ble_gatts_notify_custom(conn_id, attr_handle, buffer);
}

/** 通过指示发送数据，失败返回错误码。 */
static int esp32_send_indicate(uint16_t conn_id, uint16_t attr_handle,
                               const uint8_t *data, size_t length)
{
    struct os_mbuf *buffer = ble_hs_mbuf_from_flat(data, length);

    if (!buffer) {
        return BLE_HS_ENOMEM;
    }
    /* NimBLE consumes the mbuf on both success and failure. */
    return ble_gatts_indicate_custom(conn_id, attr_handle, buffer);
}

/** 主动断开指定连接。 */
static int esp32_disconnect(uint16_t conn_id)
{
    return ble_gap_terminate(conn_id, BLE_ERR_REMOTE_USER_TERM_CONN);
}

static const device_ble_ops_t g_ble_ops = {
    esp32_ble_init,
    esp32_start_advertising,
    esp32_stop_advertising,
    esp32_send_notify,
    esp32_send_indicate,
    esp32_disconnect,
};

/* ---- device_gatt_ops_t 实现：把核心服务表注册到 NimBLE ---- */

/** 把核心服务表转换为 NimBLE 结构并注册。 */
static int esp32_register_services(const device_service_def_t *services, size_t count)
{
    size_t char_count = 0;
    size_t i;

    if (!services || count != 1 || services[0].char_count > ESP32_MAX_CHARS) {
        return DEVICE_SDK_ERR_INVALID_ARG;
    }
    if (g_service_table_registered) {
        return 0;
    }

    if (uuid_string_to_ble128(services[0].service_uuid, &g_service_uuid) != 0) {
        return -1;
    }

    for (i = 0; i < services[0].char_count; ++i) {
        const device_char_def_t *characteristic = &services[0].chars[i];

        if (uuid_string_to_ble128(characteristic->uuid, &g_char_uuids[char_count]) != 0) {
            return -1;
        }
        g_char_uuid_strings[char_count] = characteristic->uuid;
        memset(&g_char_defs[char_count], 0, sizeof(g_char_defs[char_count]));
        g_char_defs[char_count].uuid = &g_char_uuids[char_count].u;
        g_char_defs[char_count].access_cb = gatt_access_cb;
        g_char_defs[char_count].flags = char_flags_to_nimble(characteristic->flags);
        ++char_count;
    }
    memset(&g_char_defs[char_count], 0, sizeof(g_char_defs[char_count])); /* 结束标记 */

    memset(&g_service_defs[0], 0, sizeof(g_service_defs[0]));
    g_service_defs[0].type = BLE_GATT_SVC_TYPE_PRIMARY;
    g_service_defs[0].uuid = &g_service_uuid.u;
    g_service_defs[0].characteristics = g_char_defs;
    memset(&g_service_defs[1], 0, sizeof(g_service_defs[1])); /* 结束标记 */

    {
        int result = ble_gatts_count_cfg(g_service_defs);
        if (result != 0) {
            return result;
        }
        result = ble_gatts_add_svcs(g_service_defs);
        if (result != 0) {
            return result;
        }
    }
    g_service_table_registered = 1;
    return 0;
}

static const device_gatt_ops_t g_gatt_ops = {
    esp32_register_services,
};

int littleble_esp_init(device_sdk_t **out, const device_sdk_config_t *config, const char *name)
{
    int result;
    size_t name_length = name ? strlen(name) : 0;

    if (!out) return DEVICE_SDK_ERR_INVALID_ARG;
    *out = NULL;
    if (!config || name_length == 0 || name_length >= sizeof(g_device_name) ||
        config->max_connections > CONFIG_BT_NIMBLE_MAX_CONNECTIONS) {
        return DEVICE_SDK_ERR_INVALID_ARG;
    }
    if (g_sdk) return DEVICE_SDK_ERR_BUSY;

    result = device_sdk_init(out, config);
    if (result != 0) return result;
    g_sdk = *out;
    g_connection_limit = config->max_connections ? config->max_connections : 1;
    memcpy(g_device_name, name, name_length + 1);
    device_ble_hal_register(&g_ble_ops);
    device_gatt_hal_register(&g_gatt_ops);
    return 0;
}

int littleble_esp_start(device_sdk_t *sdk)
{
    int result;
    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    if (g_host_started) return DEVICE_SDK_ERR_ALREADY_STARTED;
    result = device_sdk_start(sdk);
    if (result != 0) return result;
    g_host_started = 1;
    nimble_port_freertos_init(host_task);
    return 0;
}
