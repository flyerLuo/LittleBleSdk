#include "device_sdk_internal.h"
#include "hal/ble_hal.h"

#include <string.h>

typedef struct {
    uint8_t active;
    device_connection_t connection;
} session_t;

static session_t g_sessions[DEVICE_SDK_MAX_CONNECTIONS];
static uint8_t g_limit = DEVICE_SDK_MAX_CONNECTIONS;

static device_connection_t *find_connection(device_conn_id_t conn_id)
{
    size_t i;
    for (i = 0; i < g_limit; ++i) {
        if (g_sessions[i].active && g_sessions[i].connection.conn_id == conn_id) {
            return &g_sessions[i].connection;
        }
    }
    return NULL;
}

void session_manager_init(uint8_t limit)
{
    size_t i;
    for (i = 0; i < g_limit; ++i) {
        if (g_sessions[i].active) {
            protocol_dispatcher_reset(g_sessions[i].connection.conn_id);
        }
    }
    memset(g_sessions, 0, sizeof(g_sessions));
    g_limit = limit;
}

int session_manager_on_connected(device_conn_id_t conn_id)
{
    size_t i;
    if (find_connection(conn_id)) {
        return -1;
    }
    for (i = 0; i < g_limit; ++i) {
        session_t *session = &g_sessions[i];
        if (!session->active) {
            memset(&session->connection, 0, sizeof(session->connection));
            session->connection.conn_id = conn_id;
            session->connection.mtu = 23;
            session->active = 1;
            return 0;
        }
    }
    return -1;
}

int session_manager_on_disconnected(device_conn_id_t conn_id)
{
    size_t i;
    for (i = 0; i < g_limit; ++i) {
        if (g_sessions[i].active && g_sessions[i].connection.conn_id == conn_id) {
            protocol_dispatcher_reset(conn_id);
            g_sessions[i].active = 0;
            return 0;
        }
    }
    return -1;
}

static uint8_t *notify_flag(device_connection_t *connection, device_attr_handle_t attr_handle)
{
    const device_attr_handles_t *handles = device_ble_hal_handles();
    if (!connection || !attr_handle) return NULL;
    if (attr_handle == handles->response) return &connection->cccd_response;
    if (attr_handle == handles->event) return &connection->cccd_event;
    if (attr_handle == handles->telemetry) return &connection->cccd_telemetry;
    return NULL;
}

int session_manager_on_subscribe(device_conn_id_t conn_id, device_attr_handle_t attr_handle,
                                 uint8_t enable)
{
    uint8_t *flag = notify_flag(find_connection(conn_id), attr_handle);
    if (flag) *flag = enable != 0;
    return 0;
}

int session_manager_can_notify(device_conn_id_t conn_id, device_attr_handle_t attr_handle)
{
    const uint8_t *flag = notify_flag(find_connection(conn_id), attr_handle);
    return flag && *flag;
}

int session_manager_on_mtu_changed(device_conn_id_t conn_id, uint16_t mtu)
{
    device_connection_t *connection = find_connection(conn_id);
    if (!connection || mtu < 23) return -1;
    connection->mtu = mtu;
    return 0;
}

uint16_t session_manager_mtu(device_conn_id_t conn_id)
{
    const device_connection_t *connection = find_connection(conn_id);
    return connection ? connection->mtu : 0;
}

int session_manager_set_authenticated(device_conn_id_t conn_id, uint8_t auth)
{
    device_connection_t *connection = find_connection(conn_id);
    if (!connection) return -1;
    connection->authenticated = auth != 0;
    return 0;
}

uint8_t session_manager_is_authenticated(device_conn_id_t conn_id)
{
    const device_connection_t *connection = find_connection(conn_id);
    return connection && connection->authenticated;
}

size_t session_manager_connections(device_conn_id_t *ids)
{
    size_t i;
    size_t count = 0;
    for (i = 0; i < g_limit; ++i) {
        if (g_sessions[i].active) {
            if (ids) ids[count] = g_sessions[i].connection.conn_id;
            ++count;
        }
    }
    return count;
}
