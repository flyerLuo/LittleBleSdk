#ifndef DEVICE_OTA_HAL_H
#define DEVICE_OTA_HAL_H

/*
 * OTA 硬件抽象层：固件接收存储与启动/回滚。
 * 厂商映射到 ESP-IDF OTA 分区 / MCUboot slot / RAUC / 文件系统。
 */

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct {
    int (*begin)(uint32_t total_size);
    int (*write)(uint32_t offset, const uint8_t *data, size_t len);
    int (*finish)(void);       /* 接收完成，触发完整性校验 */
    int (*abort)(void);        /* 取消升级 */
    int (*commit)(void);       /* 触发 Bootloader 切换/重启 */
    int (*rollback)(void);     /* 新固件启动失败，回滚 */
} device_ota_ops_t;

void device_ota_hal_set(const device_ota_ops_t *ops);
const device_ota_ops_t *device_ota_hal_get(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_OTA_HAL_H */
