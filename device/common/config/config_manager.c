#include "hal/storage_hal.h"

#include <stddef.h>
#include <stdint.h>

/*
 * 配置管理：设备端是运行时配置的最终权威来源。
 * 写入使用 expected_revision 做乐观并发控制，冲突返回 CONFIG_CONFLICT。
 * 持久化通过 storage_hal（厂商适配 NVS / Settings / 文件）。
 */

/** 读取配置快照（含 revision）。 */
int config_manager_get_snapshot(uint64_t *revision, uint8_t *buf, size_t *len)
{
    const device_storage_ops_t *storage = device_storage_hal_get();

    (void)storage; /* TODO: 通过 storage->read 读取快照 */
    (void)revision;
    (void)buf;
    if (len) *len = 0;
    return -1;
}

/** 写入配置变更；revision 匹配才提交，提交后通过 storage->write 持久化。 */
int config_manager_apply(uint64_t expected_revision,
                         const uint8_t *changes, size_t changes_len,
                         uint64_t *new_revision)
{
    const device_storage_ops_t *storage = device_storage_hal_get();

    (void)storage; /* TODO: 校验 revision + 持久化 */
    (void)expected_revision;
    (void)changes;
    (void)changes_len;
    if (new_revision) *new_revision = 0;
    return -1;
}
