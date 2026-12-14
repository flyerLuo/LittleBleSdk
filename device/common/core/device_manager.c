#include "device_sdk.h"
#include "device_sdk_error.h"
#include "device_sdk_internal.h"

#include "hal/ble_hal.h"
#include "hal/gatt_hal.h"
#include "gatt/vendor_service.h"
#include "common.pb.h"

#include <stdlib.h>

struct device_sdk {
    device_event_callback_t callback;
    void *user_data;
    uint8_t started;
    uint8_t ble_initialized;
    uint8_t services_registered;
};

/* HAL callbacks and protocol buffers are shared within one serialized context. */
static device_sdk_t *g_sdk;

static void emit_connection_event(device_event_type_t event, device_conn_id_t conn_id)
{
    if (g_sdk->callback) {
        g_sdk->callback(event, &conn_id, sizeof(conn_id), g_sdk->user_data);
    }
}

static int on_connected(device_conn_id_t conn_id)
{
    if (!g_sdk || !g_sdk->started || session_manager_on_connected(conn_id) != 0) {
        return DEVICE_SDK_ERR_BUSY;
    }
    emit_connection_event(DEVICE_EVENT_CONNECTED, conn_id);
    return DEVICE_SDK_OK;
}

static int on_disconnected(device_conn_id_t conn_id)
{
    if (g_sdk && session_manager_on_disconnected(conn_id) == 0) {
        emit_connection_event(DEVICE_EVENT_DISCONNECTED, conn_id);
    }
    return DEVICE_SDK_OK;
}

static int on_write(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                    const uint8_t *data, size_t len)
{
    if (!g_sdk || !g_sdk->started) return DEVICE_SDK_ERR_NOT_INITIALIZED;
    return protocol_dispatcher_on_write(conn_id, attr_handle, data, len);
}

static const device_ble_event_cb_t g_callbacks = {
    .on_connected = on_connected,
    .on_disconnected = on_disconnected,
    .on_write = on_write,
    .on_read = capability_manager_on_read,
    .on_subscribe = session_manager_on_subscribe,
    .on_mtu_changed = session_manager_on_mtu_changed,
};

int device_sdk_init(device_sdk_t **out, const device_sdk_config_t *config)
{
    device_sdk_t *sdk;
    if (!out) return DEVICE_SDK_ERR_INVALID_ARG;
    *out = NULL;
    if (!config || !config->product_id ||
        config->max_connections > DEVICE_SDK_MAX_CONNECTIONS ||
        config->protocol_major > 1 || config->protocol_minor != 0) {
        return DEVICE_SDK_ERR_INVALID_ARG;
    }
    if (g_sdk) return DEVICE_SDK_ERR_BUSY;
    sdk = calloc(1, sizeof(*sdk));
    if (!sdk) return DEVICE_SDK_ERR_NO_RESOURCE;
    if (capability_manager_initialize(config) != 0) {
        free(sdk);
        return DEVICE_SDK_ERR_INVALID_ARG;
    }
    sdk->callback = config->callback;
    sdk->user_data = config->user_data;
    g_sdk = sdk;
    session_manager_init(config->max_connections ? config->max_connections : 1);
    device_ble_hal_set_event_cb(&g_callbacks);
    *out = sdk;
    return DEVICE_SDK_OK;
}

int device_sdk_register_read_handler(device_sdk_t *sdk, uint16_t message_type,
                                     device_read_handler_t handler, void *user_data)
{
    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    if (sdk->started) return DEVICE_SDK_ERR_BUSY;
    return command_router_register_read(message_type, handler, user_data);
}

int device_sdk_start(device_sdk_t *sdk)
{
    const device_gatt_ops_t *gatt = device_gatt_hal_get();
    const device_ble_ops_t *ble = device_ble_hal_get();
    const device_service_def_t *services;
    size_t count;
    int result;

    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    if (sdk->started) return DEVICE_SDK_ERR_ALREADY_STARTED;
    if (session_manager_connections(NULL) != 0) return DEVICE_SDK_ERR_BUSY;
    if (!gatt || !gatt->register_services || !ble || !ble->start_advertising ||
        !ble->stop_advertising || !ble->disconnect || !ble->send_notify) {
        return DEVICE_SDK_ERR_BLE_UNAVAILABLE;
    }
    if (!sdk->ble_initialized && ble->init) {
        result = ble->init();
        if (result != 0) return result;
        sdk->ble_initialized = 1;
    }
    if (!sdk->services_registered) {
        services = vendor_service_table(&count);
        result = gatt->register_services(services, count);
        if (result != 0) return result;
        sdk->services_registered = 1;
    }
    sdk->started = 1;
    result = ble->start_advertising(NULL, 0);
    if (result != 0) sdk->started = 0;
    return result;
}

int device_sdk_stop(device_sdk_t *sdk)
{
    const device_ble_ops_t *ble = device_ble_hal_get();
    device_conn_id_t ids[DEVICE_SDK_MAX_CONNECTIONS];
    size_t count;
    size_t i;
    int result = DEVICE_SDK_OK;

    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    if (sdk->started) {
        result = ble && ble->stop_advertising ? ble->stop_advertising() : DEVICE_SDK_ERR_BLE_UNAVAILABLE;
        if (result == DEVICE_SDK_OK) sdk->started = 0;
    }
    count = session_manager_connections(ids);
    for (i = 0; i < count; ++i) {
        int disconnected = ble && ble->disconnect ? ble->disconnect(ids[i]) : DEVICE_SDK_ERR_BLE_UNAVAILABLE;
        if (result == 0) result = disconnected;
    }
    return result;
}

int device_sdk_publish_telemetry(device_sdk_t *sdk, const uint8_t *data, size_t length)
{
    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    if (!sdk->started) return DEVICE_SDK_ERR_NOT_INITIALIZED;
    return protocol_dispatcher_publish(device_protocol_v1_MessageType_TELEMETRY, data, length, 1);
}

int device_sdk_publish_public(device_sdk_t *sdk, uint16_t message_type,
                              const uint8_t *data, size_t length)
{
    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    if (!sdk->started) return DEVICE_SDK_ERR_NOT_INITIALIZED;
    return protocol_dispatcher_publish(message_type, data, length, 0);
}

int device_sdk_update_capabilities(device_sdk_t *sdk, const uint8_t *data, size_t length)
{
    if (!sdk || sdk != g_sdk) return DEVICE_SDK_ERR_INVALID_ARG;
    return capability_manager_update(data, length) == 0 ? DEVICE_SDK_OK : DEVICE_SDK_ERR_INVALID_ARG;
}

void device_sdk_deinit(device_sdk_t *sdk)
{
    if (!sdk || sdk != g_sdk) return;
    (void)device_sdk_stop(sdk);
    device_ble_hal_set_event_cb(NULL);
    session_manager_init(DEVICE_SDK_MAX_CONNECTIONS);
    command_router_reset();
    g_sdk = NULL;
    free(sdk);
}
