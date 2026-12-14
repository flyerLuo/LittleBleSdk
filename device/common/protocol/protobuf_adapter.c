#include <stddef.h>
#include <stdint.h>

/*
 * Protobuf 适配：封装 nanopb 生成代码的编解码入口。
 * 限制消息最大长度、重复字段数量与嵌套深度，防止解析超大/恶意消息。
 */

/** 解析 payload 为指定消息结构（由 nanopb 生成代码填充）。 */
int protobuf_adapter_decode(const uint8_t *buf, size_t len, void *msg, size_t msg_size)
{
    /* TODO: 调用 nanopb pb_decode，限制最大长度与字段数 */
    (void)buf; (void)len; (void)msg; (void)msg_size;
    return -1;
}

/** 编码消息结构为字节序列。 */
int protobuf_adapter_encode(uint8_t *buf, size_t buf_len, const void *msg,
                            size_t *out_len)
{
    /* TODO: 调用 nanopb pb_encode */
    (void)buf; (void)buf_len; (void)msg;
    if (out_len) *out_len = 0;
    return -1;
}
