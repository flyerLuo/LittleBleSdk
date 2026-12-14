#include "device_sdk_internal.h"
#include "device_sdk_config.h"
#include "hal/ble_hal.h"

#include <stddef.h>
#include <string.h>

/*
 * 能力管理：维护 GET_CAPABILITIES 返回的 DeviceCapabilities 描述。
 *
 * 能力消息由本模块按 protobuf wire format 手工编码（字段定义见
 * protocol/proto/device.proto），只声明已实现的能力，避免误导客户端。
 */

#define MAX_CAPABILITIES_LEN DEVICE_SDK_MAX_RESULT_SIZE
#define MAX_STRING_LENGTH 127

/* DeviceCapabilities 的 protobuf 字段标签：field_number << 3 | wire_type。 */
#define CAP_TAG_PRODUCT_ID        0x0Au /* field 1, string */
#define CAP_TAG_MODEL             0x12u /* field 2, string */
#define CAP_TAG_PROTOCOL_MAJOR    0x20u /* field 4, varint */
#define CAP_TAG_PROTOCOL_MINOR    0x28u /* field 5, varint */
#define CAP_TAG_MAX_MESSAGE_SIZE  0x38u /* field 7, varint */
#define CAP_TAG_MAX_CONNECTIONS   0x40u /* field 8, varint */

static uint8_t g_capabilities[MAX_CAPABILITIES_LEN];
static size_t g_capabilities_length = 0;

/* 写入一个 varint，返回写入字节数。 */
static size_t encode_varint(uint8_t *buffer, unsigned value)
{
    size_t length = 0;

    do {
        buffer[length] = (uint8_t)((value & 0x7Fu) | (value > 0x7Fu ? 0x80u : 0u));
        ++length;
        value >>= 7;
    } while (value != 0);
    return length;
}

/* 写入一个 string 字段（长度 + 内容），返回写入字节数。 */
static size_t encode_string_field(uint8_t *buffer, uint8_t tag,
                                  const char *value, size_t value_length)
{
    size_t offset = 0;

    buffer[offset++] = tag;
    buffer[offset++] = (uint8_t)value_length;
    memcpy(buffer + offset, value, value_length);
    return offset + value_length;
}

/** 按配置编码能力描述并缓存，失败返回 -1。 */
int capability_manager_initialize(const device_sdk_config_t *config)
{
    uint8_t buffer[MAX_CAPABILITIES_LEN];
    size_t offset = 0;
    size_t length;
    unsigned protocol_major = config->protocol_major ? config->protocol_major : 1;
    unsigned protocol_minor = config->protocol_minor;
    unsigned max_connections = config->max_connections ? config->max_connections : 1;
    const char *model = config->model ? config->model : "";

    if (max_connections > DEVICE_SDK_MAX_CONNECTIONS) {
        return -1;
    }
    length = strlen(config->product_id);
    if (length == 0 || length > MAX_STRING_LENGTH) {
        return -1;
    }
    offset += encode_string_field(buffer + offset, CAP_TAG_PRODUCT_ID,
                                  config->product_id, length);

    length = strlen(model);
    if (length > MAX_STRING_LENGTH) {
        return -1;
    }
    if (length != 0) {
        offset += encode_string_field(buffer + offset, CAP_TAG_MODEL, model, length);
    }

    buffer[offset++] = CAP_TAG_PROTOCOL_MAJOR;
    offset += encode_varint(buffer + offset, protocol_major);

    if (protocol_minor != 0) {
        buffer[offset++] = CAP_TAG_PROTOCOL_MINOR;
        offset += encode_varint(buffer + offset, protocol_minor);
    }

    buffer[offset++] = CAP_TAG_MAX_MESSAGE_SIZE;
    offset += encode_varint(buffer + offset, DEVICE_SDK_MAX_MESSAGE_SIZE);

    buffer[offset++] = CAP_TAG_MAX_CONNECTIONS;
    buffer[offset++] = (uint8_t)max_connections;

    memcpy(g_capabilities, buffer, offset);
    g_capabilities_length = offset;
    return 0;
}

/** 覆盖缓存的能力字节序列。 */
int capability_manager_update(const uint8_t *data, size_t length)
{
    if (!data || length > MAX_CAPABILITIES_LEN) {
        return -1;
    }
    memcpy(g_capabilities, data, length);
    g_capabilities_length = length;
    return 0;
}

/** 获取能力字节序列，并回填长度。 */
const uint8_t *capability_manager_get(size_t *length)
{
    if (length) {
        *length = g_capabilities_length;
    }
    return g_capabilities;
}

/* GATT 读取 Capabilities 特征值时由 HAL 回调。 */
size_t capability_manager_on_read(device_conn_id_t conn_id,
                                  device_attr_handle_t attr_handle,
                                  uint8_t *out, size_t out_capacity)
{
    const device_attr_handles_t *handles = device_ble_hal_handles();
    size_t length;

    (void)conn_id;

    if (attr_handle != handles->capabilities) {
        return 0;
    }

    length = g_capabilities_length;
    if (length > out_capacity) {
        length = out_capacity;
    }
    if (length != 0) {
        memcpy(out, g_capabilities, length);
    }
    return length;
}
