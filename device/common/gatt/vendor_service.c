/*
 * vendor_service.c — Vendor Main Service 定义（数据）。
 *
 * 核心持有服务表数据，厂商通过 device_gatt_ops_t::register_services 把表注册到
 * 协议栈，无需手写 UUID/属性；UUID 真源见 protocol/uuid/uuid_registry.h。
 */

#include "gatt/vendor_service.h"

#include <string.h>

static const device_char_def_t g_vendor_chars[] = {
    { VENDOR_CHAR_CAPABILITIES, DEVICE_CHAR_FLAG_READ },
    { VENDOR_CHAR_COMMAND,      DEVICE_CHAR_FLAG_WRITE | DEVICE_CHAR_FLAG_WRITE_NR },
    { VENDOR_CHAR_RESPONSE,     DEVICE_CHAR_FLAG_NOTIFY },
    { VENDOR_CHAR_EVENT,        DEVICE_CHAR_FLAG_NOTIFY | DEVICE_CHAR_FLAG_INDICATE },
    { VENDOR_CHAR_TELEMETRY,    DEVICE_CHAR_FLAG_NOTIFY },
    { VENDOR_CHAR_BULK_RX,      DEVICE_CHAR_FLAG_WRITE | DEVICE_CHAR_FLAG_WRITE_NR },
    { VENDOR_CHAR_BULK_TX,      DEVICE_CHAR_FLAG_NOTIFY },
    { VENDOR_CHAR_AUTH,         DEVICE_CHAR_FLAG_WRITE | DEVICE_CHAR_FLAG_INDICATE },
};

static const device_service_def_t g_vendor_service[] = {
    {
        VENDOR_SERVICE_UUID,
        g_vendor_chars,
        sizeof(g_vendor_chars) / sizeof(g_vendor_chars[0]),
    },
};

/** 获取厂家服务表及其表项数量。 */
const device_service_def_t *vendor_service_table(size_t *count)
{
    if (count) *count = sizeof(g_vendor_service) / sizeof(g_vendor_service[0]);
    return g_vendor_service;
}

/** 按特征 UUID 回填对应的属性句柄。 */
void vendor_service_set_handle(device_attr_handles_t *handles,
                               const char *char_uuid,
                               device_attr_handle_t handle)
{
    if (!handles || !char_uuid) return;

    if (strcmp(char_uuid, VENDOR_CHAR_CAPABILITIES) == 0) {
        handles->capabilities = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_COMMAND) == 0) {
        handles->command = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_RESPONSE) == 0) {
        handles->response = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_EVENT) == 0) {
        handles->event = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_TELEMETRY) == 0) {
        handles->telemetry = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_BULK_RX) == 0) {
        handles->bulk_rx = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_BULK_TX) == 0) {
        handles->bulk_tx = handle;
    } else if (strcmp(char_uuid, VENDOR_CHAR_AUTH) == 0) {
        handles->auth = handle;
    }
}
