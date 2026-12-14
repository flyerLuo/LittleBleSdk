#include "device_sdk.h"
#include "device_sdk_error.h"
#include "device_sdk_internal.h"
#include "hal/ble_hal.h"
#include "hal/gatt_hal.h"
#include "common.pb.h"
#include "device.pb.h"
#include "pb_encode.h"

#include <assert.h>
#include <string.h>

#define TYPE(name) device_protocol_v1_MessageType_##name
#define CODE(name) device_protocol_v1_ErrorCode_##name

static uint8_t response[600];
static size_t received;
static size_t notifications;
static size_t max_fragment;
static device_attr_handle_t last_attribute;

static int notify(device_conn_id_t conn, device_attr_handle_t attr, const uint8_t *data, size_t len)
{
    size_t header = (data[0] & 1) ? 14 : 6;
    assert(conn == 1 && len <= max_fragment && len == header + data[5]);
    if (data[0] & 1) received = 0;
    assert(received + data[5] <= sizeof(response));
    memcpy(response + received, data + header, data[5]);
    received += data[5];
    last_attribute = attr;
    ++notifications;
    return 0;
}

static uint32_t crc32(const uint8_t *bytes, size_t length)
{
    uint32_t crc = 0xffffffffu;
    size_t i;
    unsigned bit;
    for (i = 0; i < length; ++i) {
        crc ^= bytes[i];
        for (bit = 0; bit < 8; ++bit) crc = (crc >> 1) ^ ((crc & 1) ? 0xedb88320u : 0);
    }
    return crc ^ 0xffffffffu;
}

static size_t request(uint16_t type, uint8_t *frame)
{
    uint8_t input[32];
    size_t length;
    uint32_t checksum;
    assert(envelope_codec_encode(input, sizeof(input), 1, 0, 42, type,
                                  0, NULL, 0, NULL, 0, &length) == 0);
    memset(frame, 0, 14);
    checksum = crc32(input, length);
    frame[0] = 3;
    frame[2] = 42;
    frame[5] = (uint8_t)length;
    frame[9] = (uint8_t)length;
    frame[10] = (uint8_t)(checksum >> 24);
    frame[11] = (uint8_t)(checksum >> 16);
    frame[12] = (uint8_t)(checksum >> 8);
    frame[13] = (uint8_t)checksum;
    memcpy(frame + 14, input, length);
    return 14 + length;
}

static void check_envelope(uint16_t expected_type, uint32_t expected_id,
                            const uint8_t *expected_payload, size_t expected_length)
{
    uint16_t type;
    uint32_t id;
    const uint8_t *payload;
    size_t length;
    assert(envelope_codec_decode(response, received, NULL, NULL, &id, &type,
                                  NULL, &payload, &length, NULL, NULL) == 0);
    assert(id == expected_id && type == expected_type);
    assert(length == expected_length && memcmp(payload, expected_payload, length) == 0);
}

static int get_status(device_conn_id_t conn, uint16_t type, const uint8_t *payload,
                       size_t length, uint8_t *result, size_t capacity,
                       size_t *result_length, void *context)
{
    const device_protocol_v1_DeviceStatus *status = context;
    pb_ostream_t stream = pb_ostream_from_buffer(result, capacity);
    assert(conn == 1 && type == TYPE(GET_STATUS) && !payload && length == 0);
    assert(pb_encode(&stream, device_protocol_v1_DeviceStatus_fields, status));
    *result_length = stream.bytes_written;
    return CODE(OK);
}

static int advertise(const uint8_t *data, size_t length)
{
    (void)data;
    (void)length;
    return 0;
}

static int register_services(const device_service_def_t *services, size_t count)
{
    (void)services;
    assert(count == 1);
    return 0;
}

static int stop_advertising(void)
{
    return 0;
}

static int disconnect(device_conn_id_t conn)
{
    (void)conn;
    return 0;
}

int main(void)
{
    static const device_ble_ops_t ble = {
        .start_advertising = advertise,
        .stop_advertising = stop_advertising,
        .send_notify = notify,
        .disconnect = disconnect,
    };
    static const device_gatt_ops_t gatt = {.register_services = register_services};
    static const device_attr_handles_t handles = {.command = 1, .response = 2, .telemetry = 3};
    const device_sdk_config_t config = {.product_id = "test"};
    device_protocol_v1_DeviceStatus status = {.timestamp_ms = 7};
    device_sdk_t *sdk = NULL;
    const device_ble_event_cb_t *callbacks;
    uint8_t frame[64];
    size_t length;
    const uint8_t caps_response[] = {8,42,34,5,32,1,56,0x80,0x20};
    const uint8_t status_response[] = {8,42,34,2,8,7};
    const uint8_t auth_error[] = {8,42,16,0xef,7};
    const uint8_t unsupported[] = {8,42,16,0xea,7};
    const uint8_t telemetry[] = {8,1};

    device_ble_hal_register(&ble);
    device_ble_hal_set_handles(&handles);
    device_gatt_hal_register(&gatt);
    assert(device_sdk_init(&sdk, &config) == 0);
    assert(device_sdk_register_read_handler(sdk, TYPE(GET_STATUS), get_status, &status) == 0);
    assert(device_sdk_register_read_handler(sdk, TYPE(SET_CONFIG), get_status, &status) != 0);
    assert(device_sdk_start(sdk) == 0);

    callbacks = device_ble_hal_event_cb();
    assert(callbacks->on_connected(1) == 0);
    assert(callbacks->on_connected(2) != 0);
    length = request(TYPE(GET_CAPABILITIES), frame);
    assert(callbacks->on_write(1, 1, frame, length) == CODE(NOT_READY));
    assert(capability_manager_update(caps_response + 4, 5) == 0);
    callbacks->on_subscribe(1, 2, 1);
    max_fragment = 20;
    assert(callbacks->on_write(1, 1, frame, length) == 0);
    check_envelope(TYPE(RESPONSE), 42, caps_response, sizeof(caps_response));
    assert(notifications == 2);

    frame[13] ^= 1;
    assert(callbacks->on_write(1, 1, frame, length) == CODE(CHECKSUM_FAILED));
    assert(callbacks->on_write(1, 1, frame, 5) != 0);

    max_fragment = 244;
    assert(callbacks->on_mtu_changed(1, 247) == 0);
    length = request(TYPE(GET_STATUS), frame);
    assert(callbacks->on_write(1, 1, frame, length) == 0);
    check_envelope(TYPE(RESPONSE), 42, status_response, sizeof(status_response));
    assert(notifications == 3);
    length = request(TYPE(SET_CONFIG), frame);
    assert(callbacks->on_write(1, 1, frame, length) == 0);
    check_envelope(TYPE(RESPONSE), 42, auth_error, sizeof(auth_error));
    length = request(TYPE(DIAGNOSTIC_READ), frame);
    assert(callbacks->on_write(1, 1, frame, length) == 0);
    check_envelope(TYPE(RESPONSE), 42, unsupported, sizeof(unsupported));

    callbacks->on_subscribe(1, 3, 1);
    assert(device_sdk_publish_telemetry(sdk, telemetry, sizeof(telemetry)) == 0);
    assert(notifications == 5);
    assert(device_sdk_publish_public(sdk, TYPE(TELEMETRY), telemetry, sizeof(telemetry)) == 0);
    assert(last_attribute == 3 && notifications == 6);
    check_envelope(TYPE(TELEMETRY), 0, telemetry, sizeof(telemetry));
    assert(device_sdk_publish_public(sdk, TYPE(EXEC_ACTION), telemetry, sizeof(telemetry)) == DEVICE_SDK_ERR_INVALID_ARG);

    assert(callbacks->on_disconnected(1) == 0);
    assert(callbacks->on_connected(1) == 0);
    assert(callbacks->on_write(1, 1, frame, length) == CODE(NOT_READY));
    assert(device_sdk_publish_public(sdk, TYPE(TELEMETRY), telemetry, sizeof(telemetry)) == 0);
    assert(notifications == 6);
    callbacks->on_disconnected(1);
    device_sdk_deinit(sdk);
    assert(!device_ble_hal_event_cb()->on_write);
    return 0;
}
