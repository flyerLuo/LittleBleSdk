#ifndef DEVICE_SDK_CONFIG_H
#define DEVICE_SDK_CONFIG_H

#include <stdint.h>

#include "device_sdk_event.h"

#ifdef __cplusplus
extern "C" {
#endif

/** SDK 初始化配置。 */
typedef struct {
    const char *product_id;
    const char *model;
    uint16_t protocol_major;
    uint16_t protocol_minor;
    uint8_t max_connections;
    /** 连接和断连事件。payload 为 device_conn_id_t，仅在回调时有效。 */
    device_event_callback_t callback;
    void *user_data;
} device_sdk_config_t;

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_SDK_CONFIG_H */
