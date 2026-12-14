#ifndef DEVICE_GATT_HAL_H
#define DEVICE_GATT_HAL_H

/*
 * GATT 硬件抽象层：数据驱动的服务注册。
 *
 * 核心层定义服务表（数据），厂商只实现「把服务表注册到协议栈」，
 * 无需理解 Vendor Service 细节（对齐 LLSync 的 ble_services_add 思路）。
 */

#include <stddef.h>
#include <stdint.h>

#include "device_sdk_types.h"

#ifdef __cplusplus
extern "C" {
#endif

/* 特征值属性标志 */
#define DEVICE_CHAR_FLAG_READ       0x0001
#define DEVICE_CHAR_FLAG_WRITE      0x0002
#define DEVICE_CHAR_FLAG_WRITE_NR   0x0004
#define DEVICE_CHAR_FLAG_NOTIFY     0x0008
#define DEVICE_CHAR_FLAG_INDICATE   0x0010

/** 特征值描述（数据，由核心定义）。 */
typedef struct {
    const char *uuid;   /* 128-bit UUID 字符串 */
    uint16_t flags;     /* DEVICE_CHAR_FLAG_* 组合 */
} device_char_def_t;

/** 服务描述（数据，由核心定义）。 */
typedef struct {
    const char *service_uuid;      /* 128-bit UUID 字符串 */
    const device_char_def_t *chars;
    size_t char_count;
} device_service_def_t;

/** GATT 操作接口（厂商实现）。 */
typedef struct {
    /**
     * 把核心定义的服务表注册到协议栈。
     * 注册完成后，厂商应通过 device_ble_hal_set_handles() 回填属性句柄。
     */
    int (*register_services)(const device_service_def_t *svcs, size_t count);
} device_gatt_ops_t;

/** 厂商在初始化时注册 GATT 实现。 */
int device_gatt_hal_register(const device_gatt_ops_t *ops);
const device_gatt_ops_t *device_gatt_hal_get(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_GATT_HAL_H */
