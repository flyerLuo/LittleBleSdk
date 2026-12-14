#include "device_sdk_internal.h"
#include "device_sdk_error.h"
#include "common.pb.h"

#include <stddef.h>
#include <string.h>

/*
 * 命令路由：将接收到的协议命令分发到对应处理器（HELLO/AUTH/GET_STATUS/
 * SET_CONFIG/EXEC_ACTION/OTA_* 等）。业务插件在此注册命令处理器。
 * 使用有界表，避免无界增长。
 */

#define MAX_HANDLERS 32

typedef struct {
    uint16_t message_type;
    command_handler_t handler;
} route_t;

static route_t g_routes[MAX_HANDLERS];
static size_t g_route_count = 0;

typedef struct {
    device_read_handler_t handler;
    void *user_data;
} read_route_t;

static read_route_t g_read_routes[device_protocol_v1_MessageType_OTA_QUERY + 1];

static int is_public_read(uint16_t type)
{
    switch (type) {
    case device_protocol_v1_MessageType_GET_DEVICE_INFO:
    case device_protocol_v1_MessageType_GET_STATUS:
    case device_protocol_v1_MessageType_GET_CONFIG:
    case device_protocol_v1_MessageType_SUBSCRIBE:
    case device_protocol_v1_MessageType_DIAGNOSTIC_READ:
    case device_protocol_v1_MessageType_OTA_QUERY:
        return 1;
    default:
        return 0;
    }
}

int command_router_register_read(uint16_t message_type,
                                 device_read_handler_t handler, void *user_data)
{
    if (!handler || !is_public_read(message_type)) return DEVICE_SDK_ERR_INVALID_ARG;
    g_read_routes[message_type].handler = handler;
    g_read_routes[message_type].user_data = user_data;
    return DEVICE_SDK_OK;
}

int command_router_dispatch_read(device_conn_id_t conn_id, uint16_t message_type,
                                 const uint8_t *payload, size_t payload_len,
                                 uint8_t *result, size_t capacity, size_t *result_len)
{
    const read_route_t *route;
    *result_len = 0;
    if (!is_public_read(message_type)) {
        return device_protocol_v1_ErrorCode_UNSUPPORTED_COMMAND;
    }
    route = &g_read_routes[message_type];
    if (!route->handler) return device_protocol_v1_ErrorCode_UNSUPPORTED_COMMAND;
    return route->handler(conn_id, message_type, payload, payload_len,
                          result, capacity, result_len, route->user_data);
}

void command_router_reset(void)
{
    g_route_count = 0;
    memset(g_read_routes, 0, sizeof(g_read_routes));
}

/** 注册命令处理器（按 message type）。 */
int command_router_register(uint16_t message_type, command_handler_t handler)
{
    if (!handler || g_route_count >= MAX_HANDLERS) {
        return -1;
    }
    g_routes[g_route_count].message_type = message_type;
    g_routes[g_route_count].handler = handler;
    g_route_count++;
    return 0;
}

/** 分发一条命令。未注册返回 UNSUPPORTED_COMMAND。 */
int command_router_dispatch(uint16_t message_type,
                            uint32_t request_id,
                            const uint8_t *payload, size_t payload_len)
{
    size_t i;
    for (i = 0; i < g_route_count; i++) {
        if (g_routes[i].message_type == message_type) {
            return g_routes[i].handler(request_id, payload, payload_len);
        }
    }
    return device_protocol_v1_ErrorCode_UNSUPPORTED_COMMAND;
}
