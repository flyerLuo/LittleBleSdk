#include <stddef.h>
#include <stdint.h>

/*
 * 认证管理：HELLO -> AUTH_START(ECDH) -> AUTH_CHALLENGE -> AUTH_FINISH -> AUTH_OK。
 * 建议 P-256 ECDH、ECDSA P-256、HKDF-SHA256、AES-CCM/GCM。
 * 认证失败应限速并记录安全事件。
 */

/** 处理认证流程的一步，返回下一步响应或完成状态。 */
int auth_manager_handle(uint16_t step, const uint8_t *payload, size_t len,
                        uint8_t *out, size_t *out_len)
{
    (void)step; (void)payload; (void)len; (void)out;
    if (out_len) *out_len = 0;
    return -1;
}

/** 派生会话密钥。 */
int auth_manager_derive_session_keys(uint8_t *enc_key, size_t enc_key_len,
                                     uint8_t *mac_key, size_t mac_key_len)
{
    (void)enc_key; (void)enc_key_len; (void)mac_key; (void)mac_key_len;
    return -1;
}
