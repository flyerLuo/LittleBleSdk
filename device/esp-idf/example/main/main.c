#include "littleble_esp.h"
#include "sdkconfig.h"
#include "command.pb.h"
#include "common.pb.h"
#include "config.pb.h"
#include "device.pb.h"
#include "ota.pb.h"
#include "telemetry.pb.h"
#include "pb_decode.h"
#include "pb_encode.h"

#include "esp_log.h"
#include "esp_timer.h"
#include "nimble/nimble_npl.h"
#include "nimble/nimble_port.h"

#include <inttypes.h>
#include <stdio.h>
#include <string.h>

#define TYPE(name) device_protocol_v1_MessageType_##name
#define CODE(name) device_protocol_v1_ErrorCode_##name

static const char *const TAG = "littleble_example";
static const char *const TOPIC = "telemetry.demo";
static device_sdk_t *g_sdk;
static struct ble_npl_callout g_telemetry_timer;
static uint32_t g_interval_ms;
static uint32_t g_sequence;
static bool g_timer_initialized;

static uint64_t uptime_ms(void)
{
    return (uint64_t)esp_timer_get_time() / 1000;
}

static bool encode_text(pb_ostream_t *stream, const pb_field_t *field, void *const *arg)
{
    const char *text = *arg;
    return pb_encode_tag_for_field(stream, field) &&
           pb_encode_string(stream, (const uint8_t *)text, strlen(text));
}

static pb_callback_t text_field(const char *text)
{
    pb_callback_t field = {.funcs.encode = encode_text, .arg = (void *)text};
    return field;
}

typedef struct {
    const char *expected;
    bool matched;
} filter_t;

static bool decode_filter(pb_istream_t *stream, const pb_field_t *field, void **arg)
{
    filter_t *filter = *arg;
    char received[32];
    size_t size = stream->bytes_left;
    (void)field;
    if (filter->matched || size >= sizeof(received) ||
        size != strlen(filter->expected) || !pb_read(stream, (uint8_t *)received, size)) {
        return false;
    }
    filter->matched = memcmp(received, filter->expected, size) == 0;
    return filter->matched;
}

static void telemetry_tick(struct ble_npl_event *event)
{
    uint8_t bytes[96];
    char sample[48];
    device_protocol_v1_Telemetry telemetry = device_protocol_v1_Telemetry_init_zero;
    pb_ostream_t stream = pb_ostream_from_buffer(bytes, sizeof(bytes));
    (void)event;
    if (!g_interval_ms) return;

    telemetry.timestamp_ms = uptime_ms();
    telemetry.sequence = ++g_sequence;
    telemetry.topic = text_field(TOPIC);
    snprintf(sample, sizeof(sample), "{\"uptime_ms\":%" PRIu64 "}", telemetry.timestamp_ms);
    telemetry.sample = text_field(sample);
    if (pb_encode(&stream, device_protocol_v1_Telemetry_fields, &telemetry)) {
        int result = device_sdk_publish_public(g_sdk, TYPE(TELEMETRY), bytes, stream.bytes_written);
        if (result != 0) ESP_LOGW(TAG, "Telemetry send failed: %d", result);
    }
    ble_npl_callout_reset(&g_telemetry_timer, ble_npl_time_ms_to_ticks32(g_interval_ms));
}

static int subscribe(const uint8_t *payload, size_t length)
{
    filter_t topics = {.expected = TOPIC};
    device_protocol_v1_Subscribe request = device_protocol_v1_Subscribe_init_zero;
    pb_istream_t stream = pb_istream_from_buffer(payload, length);
    request.topics.funcs.decode = decode_filter;
    request.topics.arg = &topics;

    if (!pb_decode(&stream, device_protocol_v1_Subscribe_fields, &request)) {
        return CODE(INVALID_ARGUMENT);
    }
    if (!topics.matched) {
        g_interval_ms = 0;
        ble_npl_callout_stop(&g_telemetry_timer);
        return CODE(OK);
    }
    if (request.interval_ms < 250 || request.interval_ms > 10000) return CODE(INVALID_ARGUMENT);

    if (ble_npl_callout_reset(&g_telemetry_timer, ble_npl_time_ms_to_ticks32(request.interval_ms)) != 0) {
        return CODE(INTERNAL_ERROR);
    }
    g_interval_ms = request.interval_ms;
    return CODE(OK);
}

static int read_command(device_conn_id_t conn, uint16_t type, const uint8_t *payload,
                        size_t length, uint8_t *result, size_t capacity,
                        size_t *result_length, void *user_data)
{
    pb_ostream_t stream = pb_ostream_from_buffer(result, capacity);
    bool encoded;
    (void)conn;
    (void)user_data;

    switch (type) {
    case TYPE(GET_DEVICE_INFO): {
        device_protocol_v1_DeviceInfo info = device_protocol_v1_DeviceInfo_init_zero;
        info.manufacturer = text_field("LittleBle Demo");
        info.model = text_field(CONFIG_IDF_TARGET);
        info.firmware_version = text_field("1.0.0");
        encoded = pb_encode(&stream, device_protocol_v1_DeviceInfo_fields, &info);
        break;
    }
    case TYPE(GET_STATUS): {
        device_protocol_v1_DeviceStatus status = device_protocol_v1_DeviceStatus_init_zero;
        status.timestamp_ms = uptime_ms();
        status.state = text_field("{\"online\":true}");
        encoded = pb_encode(&stream, device_protocol_v1_DeviceStatus_fields, &status);
        break;
    }
    case TYPE(GET_CONFIG): {
        const device_protocol_v1_ConfigSnapshot snapshot = {.revision = 1};
        encoded = pb_encode(&stream, device_protocol_v1_ConfigSnapshot_fields, &snapshot);
        break;
    }
    case TYPE(OTA_QUERY): {
        const device_protocol_v1_OtaProgress progress = {.state = device_protocol_v1_OtaState_IDLE};
        encoded = pb_encode(&stream, device_protocol_v1_OtaProgress_fields, &progress);
        break;
    }
    case TYPE(SUBSCRIBE):
        return subscribe(payload, length);
    case TYPE(DIAGNOSTIC_READ): {
        filter_t codes = {.expected = "uptime_ms"};
        device_protocol_v1_DiagnosticRead request = device_protocol_v1_DiagnosticRead_init_zero;
        pb_istream_t input = pb_istream_from_buffer(payload, length);
        request.codes.funcs.decode = decode_filter;
        request.codes.arg = &codes;
        if (!pb_decode(&input, device_protocol_v1_DiagnosticRead_fields, &request) || !codes.matched) {
            return CODE(INVALID_ARGUMENT);
        }
        int printed = snprintf((char *)result, capacity, "{\"uptime_ms\":%" PRIu64 "}", uptime_ms());
        if (printed < 0 || (size_t)printed >= capacity) return CODE(INSUFFICIENT_RESOURCE);
        *result_length = (size_t)printed;
        return CODE(OK);
    }
    default:
        return CODE(UNSUPPORTED_COMMAND);
    }

    if (!encoded) return CODE(INSUFFICIENT_RESOURCE);
    *result_length = stream.bytes_written;
    return CODE(OK);
}

static void on_connection(device_event_type_t type, const void *payload, size_t length, void *user_data)
{
    (void)payload;
    (void)length;
    (void)user_data;
    if (type == DEVICE_EVENT_CONNECTED && !g_timer_initialized) {
        ble_npl_callout_init(&g_telemetry_timer, nimble_port_get_dflt_eventq(), telemetry_tick, NULL);
        g_timer_initialized = true;
    } else if (type == DEVICE_EVENT_DISCONNECTED && g_timer_initialized) {
        g_interval_ms = 0;
        ble_npl_callout_stop(&g_telemetry_timer);
    }
}

void app_main(void)
{
    const device_sdk_config_t config = {
        .product_id = "littleble.demo",
        .model = CONFIG_IDF_TARGET,
        .callback = on_connection,
    };
    const uint16_t commands[] = {
        TYPE(GET_DEVICE_INFO), TYPE(GET_STATUS), TYPE(GET_CONFIG),
        TYPE(SUBSCRIBE), TYPE(DIAGNOSTIC_READ), TYPE(OTA_QUERY)
    };
    int result = littleble_esp_init(&g_sdk, &config, "LittleBle Demo");
    size_t i;
    for (i = 0; result == 0 && i < sizeof(commands) / sizeof(commands[0]); ++i) {
        result = device_sdk_register_read_handler(g_sdk, commands[i], read_command, NULL);
    }
    if (result == 0) result = littleble_esp_start(g_sdk);
    if (result != 0) ESP_LOGE(TAG, "LittleBle startup failed: %d", result);
}
