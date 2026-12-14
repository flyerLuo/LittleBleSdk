#ifndef DEVICE_LOG_HAL_H
#define DEVICE_LOG_HAL_H

/*
 * 日志硬件抽象层：核心可观测性出口。
 * 厂商映射到 ESP_LOG / Zephyr LOG / syslog / printf。
 * 隐私要求：不记录明文密钥、完整敏感配置。
 */

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    DEVICE_LOG_VERBOSE = 0,
    DEVICE_LOG_DEBUG,
    DEVICE_LOG_INFO,
    DEVICE_LOG_WARN,
    DEVICE_LOG_ERROR,
} device_log_level_t;

typedef struct {
    void (*log)(device_log_level_t level, const char *tag, const char *fmt, ...);
} device_log_ops_t;

void device_log_hal_set(const device_log_ops_t *ops);
const device_log_ops_t *device_log_hal_get(void);

/** 核心统一日志入口。 */
#define DEVICE_LOG(tag, level, ...) \
    do { \
        const device_log_ops_t *ops_ = device_log_hal_get(); \
        if (ops_ && ops_->log) ops_->log((level), (tag), __VA_ARGS__); \
    } while (0)

#define DEVICE_LOGV(tag, ...) DEVICE_LOG(tag, DEVICE_LOG_VERBOSE, __VA_ARGS__)
#define DEVICE_LOGD(tag, ...) DEVICE_LOG(tag, DEVICE_LOG_DEBUG, __VA_ARGS__)
#define DEVICE_LOGI(tag, ...) DEVICE_LOG(tag, DEVICE_LOG_INFO, __VA_ARGS__)
#define DEVICE_LOGW(tag, ...) DEVICE_LOG(tag, DEVICE_LOG_WARN, __VA_ARGS__)
#define DEVICE_LOGE(tag, ...) DEVICE_LOG(tag, DEVICE_LOG_ERROR, __VA_ARGS__)

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_LOG_HAL_H */
