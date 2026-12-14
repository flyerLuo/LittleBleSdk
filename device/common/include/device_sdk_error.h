#ifndef DEVICE_SDK_ERROR_H
#define DEVICE_SDK_ERROR_H

#ifdef __cplusplus
extern "C" {
#endif

/** SDK 平台层错误码（与协议业务错误码 device.protocol.v1.ErrorCode 区分）。 */
typedef enum {
    DEVICE_SDK_OK = 0,
    DEVICE_SDK_ERR_INVALID_ARG = -1,
    DEVICE_SDK_ERR_NOT_INITIALIZED = -2,
    DEVICE_SDK_ERR_ALREADY_STARTED = -3,
    DEVICE_SDK_ERR_NO_RESOURCE = -4,
    DEVICE_SDK_ERR_BLE_UNAVAILABLE = -5,
    DEVICE_SDK_ERR_SEND_FAILED = -6,
    DEVICE_SDK_ERR_TIMEOUT = -7,
    DEVICE_SDK_ERR_NOT_IMPLEMENTED = -8,
    DEVICE_SDK_ERR_BUSY = -9
} device_sdk_error_t;

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_SDK_ERROR_H */
