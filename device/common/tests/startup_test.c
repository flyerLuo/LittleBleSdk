#include "device_sdk.h"
#include "device_sdk_error.h"
#include "device_sdk_internal.h"
#include "gatt/vendor_service.h"
#include "hal/ble_hal.h"
#include "hal/gatt_hal.h"

#include <assert.h>
#include <string.h>

static int registration_error;
static int advertising_error;
static int registrations;
static int advertising_calls;
static int initialized;
static int disconnect_calls;
static int connection_events;
static int disconnection_events;

static int initialize_ble(void)
{
    ++initialized;
    return 0;
}

static int advertise(const uint8_t *bytes, size_t length)
{
    (void)bytes;
    (void)length;
    ++advertising_calls;
    return advertising_error;
}

static int stop_advertising(void)
{
    return 0;
}

static int disconnect(device_conn_id_t conn)
{
    assert(conn == 7);
    ++disconnect_calls;
    return 0;
}

static int notify(device_conn_id_t conn, device_attr_handle_t attr, const uint8_t *data, size_t len)
{
    (void)conn;
    (void)attr;
    (void)data;
    (void)len;
    return 0;
}

static void on_connection(device_event_type_t type, const void *payload, size_t length, void *arg)
{
    assert(arg == &connection_events);
    assert(length == sizeof(device_conn_id_t) && *(const device_conn_id_t *)payload == 7);
    if (type == DEVICE_EVENT_CONNECTED) ++connection_events;
    if (type == DEVICE_EVENT_DISCONNECTED) ++disconnection_events;
}

static int register_services(const device_service_def_t *services, size_t count)
{
    size_t i;
    assert(count == 1);
    for (i = 0; i < services[0].char_count; ++i) {
        if (strcmp(services[0].chars[i].uuid, VENDOR_CHAR_RESPONSE) == 0) {
            assert(services[0].chars[i].flags & DEVICE_CHAR_FLAG_NOTIFY);
        }
    }
    ++registrations;
    return registration_error;
}

int main(void)
{
    static const device_ble_ops_t ble = {
        .init = initialize_ble,
        .start_advertising = advertise,
        .stop_advertising = stop_advertising,
        .send_notify = notify,
        .disconnect = disconnect,
    };
    static const device_gatt_ops_t gatt = {.register_services = register_services};
    const device_sdk_config_t config = {
        .product_id = "test",
        .model = "sensor",
        .callback = on_connection,
        .user_data = &connection_events,
    };
    const uint8_t expected[] = {10,4,'t','e','s','t',18,6,'s','e','n','s','o','r',32,1,56,0x80,0x20,64,1};
    device_sdk_t *sdk = NULL;
    device_sdk_t *another = NULL;
    const device_ble_event_cb_t *callbacks;
    size_t length;

    assert(device_sdk_init(&sdk, &config) == 0);
    assert(device_sdk_init(&another, &config) == DEVICE_SDK_ERR_BUSY && another == NULL);
    assert(capability_manager_get(&length) != NULL);
    assert(length == sizeof(expected) && memcmp(capability_manager_get(NULL), expected, length) == 0);
    assert(device_sdk_start(sdk) == DEVICE_SDK_ERR_BLE_UNAVAILABLE);
    assert(device_ble_hal_register(&ble) == 0);
    assert(device_gatt_hal_register(&gatt) == 0);

    registration_error = -1;
    assert(device_sdk_start(sdk) != 0 && advertising_calls == 0);
    registration_error = 0;
    advertising_error = -2;
    assert(device_sdk_start(sdk) != 0 && advertising_calls == 1);
    advertising_error = 0;
    assert(device_sdk_start(sdk) == 0 && advertising_calls == 2);
    assert(initialized == 1 && registrations == 2);

    callbacks = device_ble_hal_event_cb();
    assert(callbacks->on_connected(7) == 0 && connection_events == 1);
    assert(device_sdk_stop(sdk) == 0 && disconnect_calls == 1);
    assert(device_sdk_start(sdk) == DEVICE_SDK_ERR_BUSY);
    assert(callbacks->on_disconnected(7) == 0 && disconnection_events == 1);
    assert(device_sdk_start(sdk) == 0 && advertising_calls == 3);
    assert(initialized == 1 && registrations == 2);
    device_sdk_deinit(sdk);
    assert(callbacks->on_connected == NULL && callbacks->on_write == NULL);
    assert(device_sdk_init(&sdk, &config) == 0);
    device_sdk_deinit(sdk);
    return 0;
}
