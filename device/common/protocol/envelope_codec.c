#include "device_sdk_internal.h"

#include <limits.h>
#include <string.h>

/*
 * Envelope 的最小 protobuf wire 编解码实现（仅覆盖公共信封，业务 payload 由上层处理）。
 *
 * Envelope 字段（protocol/proto/common.proto）：
 *   1 protocol_major  varint      5 device_counter varint
 *   2 protocol_minor  varint      6 payload        bytes
 *   3 request_id      varint      7 auth_tag       bytes
 *   4 type            varint
 *
 * 解码结果中的 payload/auth_tag 直接指向输入缓冲区，调用方负责其生命周期。
 */

#define ENVELOPE_SCALAR_FIELD_COUNT 5u
#define ENVELOPE_FIELD_PAYLOAD      6u
#define ENVELOPE_FIELD_AUTH_TAG     7u
#define MAX_ENVELOPE_SIZE           65536u
#define MAX_VARINT_BYTES            10u

/* protobuf wire type。 */
#define WIRE_VARINT   0u
#define WIRE_FIXED64  1u
#define WIRE_LENGTH   2u
#define WIRE_FIXED32  5u

/* 写入一个 varint，成功返回 0，缓冲区不足返回 -1。 */
static int put_varint(uint8_t *buffer, size_t capacity, size_t *offset, uint64_t value)
{
    do {
        if (*offset >= capacity) {
            return -1;
        }
        buffer[*offset] = (uint8_t)((value & 0x7Fu) | (value > 0x7Fu ? 0x80u : 0u));
        ++(*offset);
        value >>= 7;
    } while (value != 0);
    return 0;
}

/* 读取一个 varint，成功返回 0，数据不完整或溢出返回 -1。 */
static int get_varint(const uint8_t *buffer, size_t length, size_t *offset, uint64_t *value)
{
    unsigned byte_index;

    *value = 0;
    for (byte_index = 0; byte_index < MAX_VARINT_BYTES; ++byte_index) {
        uint8_t current;

        if (*offset >= length) {
            return -1;
        }
        current = buffer[(*offset)++];
        /* uint64 最多 10 字节，第 10 字节只能保留 1 位。 */
        if (byte_index == MAX_VARINT_BYTES - 1 && current > 1u) {
            return -1;
        }
        *value |= (uint64_t)(current & 0x7Fu) << (byte_index * 7);
        if ((current & 0x80u) == 0) {
            return 0;
        }
    }
    return -1;
}

/** 编码 Envelope，成功返回 0。 */
int envelope_codec_encode(uint8_t *buffer, size_t capacity, uint16_t protocol_major,
                          uint16_t protocol_minor, uint32_t request_id, uint16_t type,
                          uint64_t device_counter, const uint8_t *payload, size_t payload_length,
                          const uint8_t *auth_tag, size_t auth_tag_length, size_t *out_length)
{
    uint64_t scalar_fields[ENVELOPE_SCALAR_FIELD_COUNT];
    const uint8_t *blob_fields[2];
    size_t blob_lengths[2];
    size_t offset = 0;
    size_t i;

    if (out_length) {
        *out_length = 0;
    }
    if (!buffer || !out_length || (payload_length != 0 && !payload) ||
        (auth_tag_length != 0 && !auth_tag)) {
        return -1;
    }

    scalar_fields[0] = protocol_major;
    scalar_fields[1] = protocol_minor;
    scalar_fields[2] = request_id;
    scalar_fields[3] = type;
    scalar_fields[4] = device_counter;

    /* proto3 不序列化默认值（0）。 */
    for (i = 0; i < ENVELOPE_SCALAR_FIELD_COUNT; ++i) {
        if (scalar_fields[i] == 0) {
            continue;
        }
        if (put_varint(buffer, capacity, &offset, (i + 1) * 8) != 0 ||
            put_varint(buffer, capacity, &offset, scalar_fields[i]) != 0) {
            return -1;
        }
    }

    blob_fields[0] = payload;
    blob_fields[1] = auth_tag;
    blob_lengths[0] = payload_length;
    blob_lengths[1] = auth_tag_length;
    for (i = 0; i < 2; ++i) {
        size_t field_number = ENVELOPE_FIELD_PAYLOAD + i;

        if (blob_lengths[i] == 0) {
            continue;
        }
        /* 先写入字段标签、长度，再确认剩余容量足够放数据。 */
        if (put_varint(buffer, capacity, &offset, (field_number * 8) | WIRE_LENGTH) != 0 ||
            put_varint(buffer, capacity, &offset, blob_lengths[i]) != 0 ||
            blob_lengths[i] > capacity - offset) {
            return -1;
        }
        memcpy(buffer + offset, blob_fields[i], blob_lengths[i]);
        offset += blob_lengths[i];
    }

    *out_length = offset;
    return 0;
}

/** 解码 Envelope，成功返回 0。 */
int envelope_codec_decode(const uint8_t *buffer, size_t length, uint16_t *protocol_major,
                          uint16_t *protocol_minor, uint32_t *request_id, uint16_t *type,
                          uint64_t *device_counter, const uint8_t **payload,
                          size_t *payload_length, const uint8_t **auth_tag,
                          size_t *auth_tag_length)
{
    uint64_t scalar_fields[ENVELOPE_SCALAR_FIELD_COUNT] = {0};
    size_t offset = 0;

    if (!buffer || length == 0 || length > MAX_ENVELOPE_SIZE) {
        return -1;
    }
    if (payload) {
        *payload = NULL;
    }
    if (auth_tag) {
        *auth_tag = NULL;
    }
    if (payload_length) {
        *payload_length = 0;
    }
    if (auth_tag_length) {
        *auth_tag_length = 0;
    }

    while (offset < length) {
        uint64_t key;
        uint64_t value;
        unsigned field_number;
        unsigned wire_type;

        if (get_varint(buffer, length, &offset, &key) != 0 || key > UINT32_MAX ||
            (key >> 3) == 0) {
            return -1;
        }
        field_number = (unsigned)(key >> 3);
        wire_type = (unsigned)(key & 7u);

        if (field_number <= ENVELOPE_SCALAR_FIELD_COUNT && wire_type != WIRE_VARINT) {
            return -1;
        }
        if ((field_number == ENVELOPE_FIELD_PAYLOAD || field_number == ENVELOPE_FIELD_AUTH_TAG) &&
            wire_type != WIRE_LENGTH) {
            return -1;
        }

        if (wire_type == WIRE_VARINT) {
            if (get_varint(buffer, length, &offset, &value) != 0) {
                return -1;
            }
            if (field_number <= ENVELOPE_SCALAR_FIELD_COUNT) {
                scalar_fields[field_number - 1] = value;
            }
        } else if (wire_type == WIRE_LENGTH) {
            if (get_varint(buffer, length, &offset, &value) != 0 || value > length - offset) {
                return -1;
            }
            if (field_number == ENVELOPE_FIELD_PAYLOAD) {
                if (payload) {
                    *payload = buffer + offset;
                }
                if (payload_length) {
                    *payload_length = (size_t)value;
                }
            } else if (field_number == ENVELOPE_FIELD_AUTH_TAG) {
                if (auth_tag) {
                    *auth_tag = buffer + offset;
                }
                if (auth_tag_length) {
                    *auth_tag_length = (size_t)value;
                }
            }
            offset += (size_t)value;
        } else if (wire_type == WIRE_FIXED64 || wire_type == WIRE_FIXED32) {
            size_t skip = (wire_type == WIRE_FIXED64) ? 8u : 4u;

            if (skip > length - offset) {
                return -1;
            }
            offset += skip;
        } else {
            return -1;
        }
    }

    if (scalar_fields[0] > UINT16_MAX || scalar_fields[1] > UINT16_MAX ||
        scalar_fields[2] > UINT32_MAX || scalar_fields[3] > UINT16_MAX) {
        return -1;
    }
    if (protocol_major) {
        *protocol_major = (uint16_t)scalar_fields[0];
    }
    if (protocol_minor) {
        *protocol_minor = (uint16_t)scalar_fields[1];
    }
    if (request_id) {
        *request_id = (uint32_t)scalar_fields[2];
    }
    if (type) {
        *type = (uint16_t)scalar_fields[3];
    }
    if (device_counter) {
        *device_counter = scalar_fields[4];
    }
    return 0;
}
