#ifndef DEVICE_TIMER_HAL_H
#define DEVICE_TIMER_HAL_H

/*
 * 定时器硬件抽象层：用于命令超时、重连退避、心跳等。
 * 厂商映射到 RTOS 定时器 / 硬件定时器 / POSIX timer。
 */

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef int32_t device_timer_t;
typedef void (*device_timer_cb_t)(device_timer_t timer_id, void *arg);

#define DEVICE_TIMER_INVALID ((device_timer_t)(-1))

typedef struct {
    /** 创建定时器；type 由厂商定义（单次/周期）。 */
    device_timer_t (*create)(uint8_t type, device_timer_cb_t cb, void *arg);
    int (*start)(device_timer_t timer_id, uint32_t period_ms);
    int (*stop)(device_timer_t timer_id);
    int (*destroy)(device_timer_t timer_id);
} device_timer_ops_t;

void device_timer_hal_set(const device_timer_ops_t *ops);
const device_timer_ops_t *device_timer_hal_get(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_TIMER_HAL_H */
