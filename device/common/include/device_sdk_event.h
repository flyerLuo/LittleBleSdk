#ifndef DEVICE_SDK_EVENT_H
#define DEVICE_SDK_EVENT_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/** 业务事件类型。 */
typedef enum {
    DEVICE_EVENT_CONNECTED = 0,
    DEVICE_EVENT_DISCONNECTED,
    DEVICE_EVENT_AUTHENTICATED,
    DEVICE_EVENT_COMMAND,
    DEVICE_EVENT_CONFIG_CHANGED,
    DEVICE_EVENT_OTA_PROGRESS,
    DEVICE_EVENT_ERROR
} device_event_type_t;

/**
 * 业务事件回调。由业务层注册，接收 SDK 上报的事件。
 * 回调中不得执行 Flash 写入、复杂解密、长时间等待或阻塞逻辑。
 */
typedef void (*device_event_callback_t)(device_event_type_t type,
                                        const void *payload,
                                        size_t payload_len,
                                        void *user_data);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_SDK_EVENT_H */
