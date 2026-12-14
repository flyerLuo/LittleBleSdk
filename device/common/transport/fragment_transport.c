#include <stddef.h>
#include <stdint.h>

/*
 * 分片传输：应用层分包/组包。
 * - 接收端校验序号、总长度、最大消息长度、CRC32。
 * - 超时未收齐则释放缓存并返回明确错误。
 * - 大文件传输采用窗口 + credit flow control。
 */

/** 接收一片数据。完整组包后返回消息，否则返回 NULL。 */
const uint8_t *fragment_transport_receive(uint16_t transaction_id,
                                          uint16_t fragment_index,
                                          const uint8_t *data, size_t len,
                                          size_t *out_len)
{
    (void)transaction_id;
    (void)fragment_index;
    (void)data;
    (void)len;
    /* TODO: 校验序号、累计长度、CRC32，完成后返回消息 */
    if (out_len) *out_len = 0;
    return NULL;
}

/** 释放指定 transaction 的缓存（超时）。 */
void fragment_transport_release(uint16_t transaction_id)
{
    (void)transaction_id;
    /* TODO */
}
