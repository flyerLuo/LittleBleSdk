#include "hal/ota_hal.h"

#include <stddef.h>
#include <stdint.h>

/*
 * OTA 管理：接收分片、持久化进度、校验镜像、调用 Bootloader。
 * 断点续传以设备端持久化状态（session_id/offset/状态/摘要）为续传依据。
 * 存储与启动通过 ota_hal（厂商适配 OTA 分区 / MCUboot slot / 文件系统）。
 */

/** 查询当前 OTA 进度与可恢复 offset。 */
int ota_manager_query(uint8_t *session_id, size_t session_id_len,
                      uint32_t *received_offset, uint32_t *total_size,
                      uint8_t *state)
{
    (void)session_id;
    (void)session_id_len;
    if (received_offset) *received_offset = 0;
    if (total_size) *total_size = 0;
    if (state) *state = 0;
    return -1;
}

/** 写入一个 OTA 分片。 */
int ota_manager_write(uint32_t offset, const uint8_t *data, size_t len)
{
    const device_ota_ops_t *ota = device_ota_hal_get();
    if (ota && ota->write) {
        return ota->write(offset, data, len);
    }
    return -1;
}

/** 结束传输并触发完整性校验。 */
int ota_manager_finish(void)
{
    const device_ota_ops_t *ota = device_ota_hal_get();
    if (ota && ota->finish) {
        return ota->finish();
    }
    return -1;
}

/** 取消升级。 */
int ota_manager_abort(void)
{
    const device_ota_ops_t *ota = device_ota_hal_get();
    if (ota && ota->abort) {
        return ota->abort();
    }
    return -1;
}
