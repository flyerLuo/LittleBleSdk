#include "device_sdk_internal.h"
#include "hal/ble_hal.h"
#include "device_sdk_error.h"
#include "common.pb.h"
#include "pb_encode.h"

#include <string.h>

/* A single bounded assembly per connection. HAL serializes all callbacks. */
#define FRAGMENT_FLAG_FIRST 0x01u
#define FRAGMENT_FLAG_LAST  0x02u
#define FRAGMENT_HEADER_SIZE 6u
#define FIRST_FRAGMENT_HEADER 14u
#define MAX_FRAGMENT_PAYLOAD UINT8_MAX
#define ATT_HEADER_SIZE 3u

#define MESSAGE_TYPE(name) device_protocol_v1_MessageType_##name
#define ERROR_CODE(name) device_protocol_v1_ErrorCode_##name

typedef struct {
    uint8_t active;
    device_conn_id_t conn_id;
    uint16_t transaction_id;
    uint16_t next_index;
    uint32_t total_length;
    uint32_t expected_crc;
    size_t used;
    uint8_t bytes[DEVICE_SDK_MAX_MESSAGE_SIZE];
} assembly_t;

static assembly_t g_assemblies[DEVICE_SDK_MAX_CONNECTIONS];

/* ---- 通用字节序与编码辅助 ---- */

/** 读取大端 16 位无符号整数。 */
static uint16_t read_u16_be(const uint8_t *data)
{
    return (uint16_t)(((uint16_t)data[0] << 8) | data[1]);
}

/** 读取大端 32 位无符号整数。 */
static uint32_t read_u32_be(const uint8_t *data)
{
    return ((uint32_t)data[0] << 24) | ((uint32_t)data[1] << 16) |
           ((uint32_t)data[2] << 8) | (uint32_t)data[3];
}

/** 以大端写入 16 位无符号整数。 */
static void write_u16_be(uint8_t *out, uint16_t value)
{
    out[0] = (uint8_t)(value >> 8);
    out[1] = (uint8_t)value;
}

/** 以大端写入 32 位无符号整数。 */
static void write_u32_be(uint8_t *out, uint32_t value)
{
    out[0] = (uint8_t)(value >> 24);
    out[1] = (uint8_t)(value >> 16);
    out[2] = (uint8_t)(value >> 8);
    out[3] = (uint8_t)value;
}

/* CRC-32（IEEE，与移动端 FrameDecoder/FrameEncoder 一致）。 */
static uint32_t calculate_crc32(const uint8_t *data, size_t length)
{
    uint32_t crc = 0xFFFFFFFFu;
    size_t i;
    unsigned bit;

    for (i = 0; i < length; ++i) {
        crc ^= data[i];
        for (bit = 0; bit < 8; ++bit) {
            crc = (crc >> 1) ^ ((crc & 1u) ? 0xEDB88320u : 0u);
        }
    }
    return crc ^ 0xFFFFFFFFu;
}

/* ---- 组装槽位 ---- */

/** 查找该连接的组装槽位，未找到返回 NULL。 */
static assembly_t *find_assembly(device_conn_id_t conn_id)
{
    size_t i;

    for (i = 0; i < DEVICE_SDK_MAX_CONNECTIONS; ++i) {
        if (g_assemblies[i].active && g_assemblies[i].conn_id == conn_id) {
            return &g_assemblies[i];
        }
    }
    return NULL;
}

/** 查找空闲组装槽位，无空闲返回 NULL。 */
static assembly_t *find_free_assembly(void)
{
    size_t i;

    for (i = 0; i < DEVICE_SDK_MAX_CONNECTIONS; ++i) {
        if (!g_assemblies[i].active) {
            return &g_assemblies[i];
        }
    }
    return NULL;
}

/** 释放指定连接占用的组装槽位。 */
void protocol_dispatcher_reset(device_conn_id_t conn_id)
{
    assembly_t *assembly = find_assembly(conn_id);

    if (assembly) {
        assembly->active = 0;
    }
}

typedef struct {
    const uint8_t *bytes;
    size_t length;
} response_result_t;

static bool encode_result(pb_ostream_t *stream, const pb_field_t *field, void *const *arg)
{
    const response_result_t *result = *arg;
    return pb_encode_tag_for_field(stream, field) &&
           pb_encode_string(stream, result->bytes, result->length);
}

/* Send one complete Envelope on a subscribed characteristic. */
static int send_envelope_as_fragments(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                                      uint16_t transaction_id, const uint8_t *envelope, size_t length)
{
    const device_ble_ops_t *ble = device_ble_hal_get();
    uint16_t mtu = session_manager_mtu(conn_id);
    uint32_t checksum = calculate_crc32(envelope, length);
    size_t offset = 0;
    uint16_t index = 0;

    if (!ble || !ble->send_notify || !attr_handle || mtu < 23) {
        return DEVICE_SDK_ERR_SEND_FAILED;
    }
    while (offset < length) {
        size_t header = index == 0 ? FIRST_FRAGMENT_HEADER : FRAGMENT_HEADER_SIZE;
        size_t capacity = mtu - ATT_HEADER_SIZE - header;
        size_t chunk = length - offset;
        uint8_t fragment[FIRST_FRAGMENT_HEADER + MAX_FRAGMENT_PAYLOAD];

        if (chunk > capacity) chunk = capacity;
        if (chunk > MAX_FRAGMENT_PAYLOAD) chunk = MAX_FRAGMENT_PAYLOAD;
        fragment[0] = (uint8_t)((index == 0 ? FRAGMENT_FLAG_FIRST : 0u) |
                                (offset + chunk == length ? FRAGMENT_FLAG_LAST : 0u));
        write_u16_be(fragment + 1, transaction_id);
        write_u16_be(fragment + 3, index);
        fragment[5] = (uint8_t)chunk;
        if (index == 0) {
            write_u32_be(fragment + 6, (uint32_t)length);
            write_u32_be(fragment + 10, checksum);
        }
        memcpy(fragment + header, envelope + offset, chunk);
        if (ble->send_notify(conn_id, attr_handle, fragment, header + chunk) != 0) {
            return DEVICE_SDK_ERR_SEND_FAILED;
        }
        offset += chunk;
        ++index;
    }
    return DEVICE_SDK_OK;
}

int protocol_dispatcher_publish(uint16_t message_type, const uint8_t *data, size_t len,
                                int require_auth)
{
    const device_attr_handles_t *handles = device_ble_hal_handles();
    device_attr_handle_t attr_handle;
    device_conn_id_t ids[DEVICE_SDK_MAX_CONNECTIONS];
    uint8_t envelope[DEVICE_SDK_MAX_RESULT_SIZE + 32];
    size_t length;
    size_t count;
    size_t i;
    int result = DEVICE_SDK_OK;

    if (!data || len == 0 || len > DEVICE_SDK_MAX_RESULT_SIZE) {
        return DEVICE_SDK_ERR_INVALID_ARG;
    }
    if (message_type == MESSAGE_TYPE(EVENT)) {
        attr_handle = handles->event;
    } else if (message_type == MESSAGE_TYPE(TELEMETRY)) {
        attr_handle = handles->telemetry;
    } else {
        return DEVICE_SDK_ERR_INVALID_ARG;
    }
    if (envelope_codec_encode(envelope, sizeof(envelope), 1, 0, 0, message_type, 0,
                              data, len, NULL, 0, &length) != 0) {
        return DEVICE_SDK_ERR_SEND_FAILED;
    }

    count = session_manager_connections(ids);
    for (i = 0; i < count; ++i) {
        if (session_manager_can_notify(ids[i], attr_handle) &&
            (!require_auth || session_manager_is_authenticated(ids[i]))) {
            if (send_envelope_as_fragments(ids[i], attr_handle, 0, envelope, length) != 0) {
                result = DEVICE_SDK_ERR_SEND_FAILED;
            }
        }
    }
    return result;
}

static int requires_authenticated_session(uint16_t type)
{
    switch (type) {
    case MESSAGE_TYPE(SET_CONFIG):
    case MESSAGE_TYPE(EXEC_ACTION):
    case MESSAGE_TYPE(OTA_PREPARE):
    case MESSAGE_TYPE(OTA_START):
    case MESSAGE_TYPE(OTA_DATA):
    case MESSAGE_TYPE(OTA_FINISH):
    case MESSAGE_TYPE(OTA_ABORT):
        return 1;
    default:
        return 0;
    }
}

static int handle_message(device_conn_id_t conn_id, const uint8_t *message, size_t message_length)
{
    const uint8_t *payload = NULL;
    size_t payload_length = 0;
    uint16_t protocol_major = 0;
    uint16_t type = 0;
    uint32_t request_id = 0;
    uint8_t result_buffer[DEVICE_SDK_MAX_RESULT_SIZE];
    uint8_t response_buffer[DEVICE_SDK_MAX_RESULT_SIZE + 16];
    uint8_t envelope[sizeof(response_buffer) + 24];
    response_result_t result = {result_buffer, 0};
    device_protocol_v1_Response response = device_protocol_v1_Response_init_zero;
    pb_ostream_t stream = pb_ostream_from_buffer(response_buffer, sizeof(response_buffer));
    size_t length = 0;
    int code;

    if (envelope_codec_decode(message, message_length, &protocol_major, NULL, &request_id,
                              &type, NULL, &payload, &payload_length, NULL, NULL) != 0) {
        return DEVICE_SDK_ERR_INVALID_ARG;
    }

    if (protocol_major != 1) {
        code = ERROR_CODE(UNSUPPORTED_VERSION);
    } else if (type == MESSAGE_TYPE(GET_CAPABILITIES)) {
        result.bytes = capability_manager_get(&result.length);
        code = result.length ? ERROR_CODE(OK) : ERROR_CODE(NOT_READY);
    } else if (requires_authenticated_session(type)) {
        /* Privileged capabilities require a verified session implementation. */
        code = ERROR_CODE(AUTH_REQUIRED);
    } else {
        code = command_router_dispatch_read(conn_id, type, payload, payload_length,
                                            result_buffer, sizeof(result_buffer), &result.length);
    }
    if (code < 0 || result.length > sizeof(result_buffer)) code = ERROR_CODE(INTERNAL_ERROR);
    response.request_id = request_id;
    response.code = (device_protocol_v1_ErrorCode)code;
    if (code == ERROR_CODE(OK) && result.length) {
        response.result.funcs.encode = encode_result;
        response.result.arg = &result;
    }
    if (!pb_encode(&stream, device_protocol_v1_Response_fields, &response) ||
        envelope_codec_encode(envelope, sizeof(envelope), 1, 0, request_id,
                              MESSAGE_TYPE(RESPONSE), 0, response_buffer, stream.bytes_written,
                              NULL, 0, &length) != 0) {
        return DEVICE_SDK_ERR_SEND_FAILED;
    }
    return send_envelope_as_fragments(conn_id, device_ble_hal_handles()->response,
                                      (uint16_t)request_id, envelope, length);
}

/** 接收一片指令数据，收齐后分派并回包。 */
int protocol_dispatcher_on_write(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                                 const uint8_t *data, size_t length)
{
    assembly_t *assembly;
    uint8_t flags;
    uint16_t transaction_id;
    uint16_t fragment_index;
    size_t header_size;
    size_t chunk_length;

    if (attr_handle != device_ble_hal_handles()->command) {
        return ERROR_CODE(UNSUPPORTED_COMMAND);
    }
    if (!session_manager_can_notify(conn_id, device_ble_hal_handles()->response)) {
        return ERROR_CODE(NOT_READY);
    }
    if (!data || length < FRAGMENT_HEADER_SIZE) {
        return -1;
    }

    flags = data[0];
    if ((flags & (uint8_t)~(FRAGMENT_FLAG_FIRST | FRAGMENT_FLAG_LAST)) != 0) {
        return -1;
    }

    transaction_id = read_u16_be(data + 1);
    fragment_index = read_u16_be(data + 3);
    header_size = (flags & FRAGMENT_FLAG_FIRST) ? FIRST_FRAGMENT_HEADER : FRAGMENT_HEADER_SIZE;
    chunk_length = data[5];

    if (length != header_size + chunk_length || chunk_length == 0) {
        return -1;
    }

    assembly = find_assembly(conn_id);
    if (flags & FRAGMENT_FLAG_FIRST) {
        uint32_t total_length;
        uint32_t expected_crc;

        if (fragment_index != 0) {
            return -1;
        }
        total_length = read_u32_be(data + 6);
        expected_crc = read_u32_be(data + 10);
        if (total_length == 0 || total_length > DEVICE_SDK_MAX_MESSAGE_SIZE) {
            return -1;
        }
        if (assembly == NULL) {
            assembly = find_free_assembly();
            if (assembly == NULL) {
                return ERROR_CODE(INSUFFICIENT_RESOURCE);
            }
        }
        assembly->active = 1;
        assembly->conn_id = conn_id;
        assembly->transaction_id = transaction_id;
        assembly->next_index = 0;
        assembly->total_length = total_length;
        assembly->expected_crc = expected_crc;
        assembly->used = 0;
    }
    if (assembly == NULL) {
        return -1;
    }

    if (assembly->transaction_id != transaction_id ||
        assembly->next_index != fragment_index ||
        chunk_length > assembly->total_length - assembly->used) {
        assembly->active = 0;
        return -1;
    }

    memcpy(assembly->bytes + assembly->used, data + header_size, chunk_length);
    assembly->used += chunk_length;
    assembly->next_index++;

    if (!(flags & FRAGMENT_FLAG_LAST)) {
        if (assembly->used == assembly->total_length) {
            assembly->active = 0;
            return DEVICE_SDK_ERR_INVALID_ARG;
        }
        return 0;
    }

    assembly->active = 0;
    if (assembly->used != assembly->total_length ||
        calculate_crc32(assembly->bytes, assembly->used) != assembly->expected_crc) {
        return ERROR_CODE(CHECKSUM_FAILED);
    }
    return handle_message(conn_id, assembly->bytes, assembly->used);
}
