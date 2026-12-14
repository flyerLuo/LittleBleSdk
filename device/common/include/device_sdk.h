#ifndef DEVICE_SDK_H
#define DEVICE_SDK_H

#include <stddef.h>
#include <stdint.h>

#include "device_sdk_config.h"
#include "device_sdk_types.h"

#ifdef __cplusplus
extern "C" {
#endif

/**
 * Device SDK 主入口。
 *
 * 每个进程支持一个 SDK 实例。启动后，应用调用和 BLE HAL 回调必须在同一
 * 串行执行上下文中运行。命令回调应读取缓存并立即返回。
 */

/**
 * 初始化 SDK 实例。
 * @param out   输出 SDK 句柄
 * @param config 配置（product_id/model/protocol 版本/回调等）
 * @return 0 成功，非 0 失败（见 device_sdk_error.h）
 */
int device_sdk_init(device_sdk_t **out, const device_sdk_config_t *config);

/** 启动 SDK：注册 GATT 服务、开始广播。 */
int device_sdk_start(device_sdk_t *sdk);

/** 停止广播并请求断开连接。HAL 完成断连回调后可重新启动。 */
int device_sdk_stop(device_sdk_t *sdk);

/** 向所有已认证连接推送遥测数据。 */
int device_sdk_publish_telemetry(device_sdk_t *sdk,
                                 const uint8_t *data, size_t len);

/** 向订阅连接发送公开 Event / Telemetry Protobuf 数据。不得传入敏感数据。 */
int device_sdk_publish_public(device_sdk_t *sdk, uint16_t message_type,
                              const uint8_t *data, size_t len);

/**
 * 业务读取回调。返回 common.proto 的 ErrorCode，成功时填写 result 和长度。
 * result 由 SDK 提供，容量由 result_capacity 指定；所有缓冲区仅在回调期间有效。
 */
typedef int (*device_read_handler_t)(device_conn_id_t conn_id, uint16_t message_type,
                                    const uint8_t *payload, size_t payload_len,
                                    uint8_t *result, size_t result_capacity,
                                    size_t *result_len, void *user_data);

/**
 * 安装或替换单个公开读取命令的处理器。允许设备信息、状态、配置快照、
 * 订阅、诊断读取、OTA 进度查询。初始化后、启动前调用。
 */
int device_sdk_register_read_handler(device_sdk_t *sdk, uint16_t message_type,
                                     device_read_handler_t handler, void *user_data);

/** 更新设备能力描述（供 GET_CAPABILITIES 返回）。 */
int device_sdk_update_capabilities(device_sdk_t *sdk,
                                   const uint8_t *data, size_t len);

/** 释放 SDK 资源。 */
void device_sdk_deinit(device_sdk_t *sdk);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_SDK_H */
