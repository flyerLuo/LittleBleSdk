#include <stddef.h>
#include <stdint.h>

/*
 * 设备身份：每台设备独立身份密钥，不使用共享固定密钥。
 * 私钥应存放于 Secure Element / TrustZone / eFuse。
 */

/** 获取设备唯一身份 ID。 */
const char *device_identity_get_id(void)
{
    /* TODO: 从安全存储读取设备 ID */
    return "";
}

/** 获取设备证书（DER）。 */
const uint8_t *device_identity_get_certificate(size_t *len)
{
    /* TODO: 从安全存储读取设备证书 */
    if (len) *len = 0;
    return NULL;
}

/** 使用设备私钥签名（由安全存储执行，私钥不出安全存储）。 */
int device_identity_sign(const uint8_t *digest, size_t digest_len,
                         uint8_t *sig, size_t *sig_len)
{
    (void)digest; (void)digest_len; (void)sig;
    if (sig_len) *sig_len = 0;
    return -1;
}
