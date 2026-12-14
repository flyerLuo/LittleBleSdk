#include <stddef.h>
#include <stdint.h>

/*
 * 重放防护：单调计数器校验。
 * 计数器异常返回 REPLAY_DETECTED。
 */

/** 校验并推进连接单调计数器。合法返回 0，重放返回非 0。 */
int replay_guard_check(uint16_t conn_id, uint64_t counter)
{
    /* TODO: 每连接维护最近计数器，单调递增校验 */
    (void)conn_id;
    (void)counter;
    return 0;
}
