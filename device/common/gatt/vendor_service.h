#ifndef DEVICE_VENDOR_SERVICE_H
#define DEVICE_VENDOR_SERVICE_H

/*
 * Vendor Main Service 定义（数据）。
 *
 * 由核心持有服务表数据，厂商无需手写 UUID/属性；UUID 真源见
 * protocol/uuid/uuid_registry.h（正式产品由企业自行分配）。
 */

#include <stddef.h>

#include "hal/gatt_hal.h"
#include "hal/ble_hal.h"

#ifdef __cplusplus
extern "C" {
#endif

#include "uuid_registry.h"

#define VENDOR_SERVICE_UUID      UUID_VENDOR_MAIN_SERVICE
#define VENDOR_CHAR_CAPABILITIES UUID_CHAR_CAPABILITIES
#define VENDOR_CHAR_COMMAND      UUID_CHAR_COMMAND
#define VENDOR_CHAR_RESPONSE     UUID_CHAR_RESPONSE
#define VENDOR_CHAR_EVENT        UUID_CHAR_EVENT
#define VENDOR_CHAR_TELEMETRY    UUID_CHAR_TELEMETRY
#define VENDOR_CHAR_BULK_RX      UUID_CHAR_BULK_RX
#define VENDOR_CHAR_BULK_TX      UUID_CHAR_BULK_TX
#define VENDOR_CHAR_AUTH         UUID_CHAR_AUTH

/** 核心定义的服务表。 */
const device_service_def_t *vendor_service_table(size_t *count);

/**
 * 核心提供：按特征值 UUID 设置 device_attr_handles_t 对应字段。
 * 供 HAL 在 GATT 注册完成后回填属性句柄。
 */
void vendor_service_set_handle(device_attr_handles_t *handles,
                               const char *char_uuid,
                               device_attr_handle_t handle);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_VENDOR_SERVICE_H */
