#ifndef DEVICE_STORAGE_HAL_H
#define DEVICE_STORAGE_HAL_H

/*
 * 非易失存储硬件抽象层：统一保存配置与配对/绑定信息。
 * 厂商映射到 NVS / Settings 子系统 / 文件 / 数据库 / 内部 Flash。
 */

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct {
    int (*init)(void);
    /** 读取 key 对应数据；*len 为入参缓冲大小，出参实际长度。 */
    int (*read)(const char *key, uint8_t *buf, size_t *len);
    int (*write)(const char *key, const uint8_t *buf, size_t len);
    int (*erase)(const char *key);
} device_storage_ops_t;

void device_storage_hal_set(const device_storage_ops_t *ops);
const device_storage_ops_t *device_storage_hal_get(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_STORAGE_HAL_H */
