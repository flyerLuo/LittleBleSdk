/*
 * hal.c — 硬件抽象层注册/获取的统一实现。
 *
 * 所有 HAL 的 set/get 都收敛到本文件，核心与厂商通过对应头文件使用。
 */

#include "hal/ble_hal.h"
#include "hal/gatt_hal.h"
#include "hal/storage_hal.h"
#include "hal/timer_hal.h"
#include "hal/log_hal.h"
#include "hal/crypto_hal.h"
#include "hal/ota_hal.h"

#include <stddef.h>

/* ---- BLE ---- */
static const device_ble_ops_t *g_ble_ops = NULL;
static device_ble_event_cb_t g_event_cb;
static device_attr_handles_t g_handles;

/** 注册 BLE 操作表，成功返回 0。 */
int device_ble_hal_register(const device_ble_ops_t *ops)
{
    if (!ops) return -1;
    g_ble_ops = ops;
    return 0;
}

/** 获取当前注册的 BLE 操作表。 */
const device_ble_ops_t *device_ble_hal_get(void)
{
    return g_ble_ops;
}

/** 保存核心事件回调表。 */
void device_ble_hal_set_event_cb(const device_ble_event_cb_t *cb)
{
    const device_ble_event_cb_t empty = {0};
    g_event_cb = cb ? *cb : empty;
}

/** 获取当前注册的事件回调表。 */
const device_ble_event_cb_t *device_ble_hal_event_cb(void)
{
    return &g_event_cb;
}

/** 保存各特征的属性句柄。 */
void device_ble_hal_set_handles(const device_attr_handles_t *handles)
{
    if (handles) g_handles = *handles;
}

/** 获取各特征的属性句柄。 */
const device_attr_handles_t *device_ble_hal_handles(void)
{
    return &g_handles;
}

/* ---- GATT ---- */
static const device_gatt_ops_t *g_gatt_ops = NULL;

/** 注册 GATT 操作表，成功返回 0。 */
int device_gatt_hal_register(const device_gatt_ops_t *ops)
{
    if (!ops) return -1;
    g_gatt_ops = ops;
    return 0;
}

/** 获取当前注册的 GATT 操作表。 */
const device_gatt_ops_t *device_gatt_hal_get(void)
{
    return g_gatt_ops;
}

/* ---- Storage ---- */
static const device_storage_ops_t *g_storage_ops = NULL;

/** 设置存储操作表。 */
void device_storage_hal_set(const device_storage_ops_t *ops)
{
    g_storage_ops = ops;
}

/** 获取当前存储操作表。 */
const device_storage_ops_t *device_storage_hal_get(void)
{
    return g_storage_ops;
}

/* ---- Timer ---- */
static const device_timer_ops_t *g_timer_ops = NULL;

/** 设置定时器操作表。 */
void device_timer_hal_set(const device_timer_ops_t *ops)
{
    g_timer_ops = ops;
}

/** 获取当前定时器操作表。 */
const device_timer_ops_t *device_timer_hal_get(void)
{
    return g_timer_ops;
}

/* ---- Log ---- */
static const device_log_ops_t *g_log_ops = NULL;

/** 设置日志操作表。 */
void device_log_hal_set(const device_log_ops_t *ops)
{
    g_log_ops = ops;
}

/** 获取当前日志操作表。 */
const device_log_ops_t *device_log_hal_get(void)
{
    return g_log_ops;
}

/* ---- Crypto ---- */
static const device_crypto_ops_t *g_crypto_ops = NULL;

/** 设置加密操作表。 */
void device_crypto_hal_set(const device_crypto_ops_t *ops)
{
    g_crypto_ops = ops;
}

/** 获取当前加密操作表。 */
const device_crypto_ops_t *device_crypto_hal_get(void)
{
    return g_crypto_ops;
}

/* ---- OTA ---- */
static const device_ota_ops_t *g_ota_ops = NULL;

/** 设置 OTA 操作表。 */
void device_ota_hal_set(const device_ota_ops_t *ops)
{
    g_ota_ops = ops;
}

/** 获取当前 OTA 操作表。 */
const device_ota_ops_t *device_ota_hal_get(void)
{
    return g_ota_ops;
}
