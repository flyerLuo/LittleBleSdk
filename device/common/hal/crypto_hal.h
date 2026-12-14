#ifndef DEVICE_CRYPTO_HAL_H
#define DEVICE_CRYPTO_HAL_H

/*
 * 安全硬件抽象层：提供认证与会话加密所需密码原语。
 * 厂商映射到 mbedTLS / wolfCrypt / 硬件加速 / Secure Element。
 * 按安全等级 L0~L3 决定实现程度；L0 可全部留空。
 */

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define DEVICE_SHA256_LEN 32

typedef struct {
    /** 真随机数（TRNG / 硬件 RNG）。 */
    int (*random_bytes)(uint8_t *out, size_t len);

    int (*sha256)(const uint8_t *in, size_t in_len, uint8_t out[DEVICE_SHA256_LEN]);

    int (*hmac_sha256)(const uint8_t *key, size_t key_len,
                       const uint8_t *in, size_t in_len,
                       uint8_t out[DEVICE_SHA256_LEN]);

    /** AES-CCM 加密（认证加密）。tag_len 通常 4~16。 */
    int (*aes_ccm_encrypt)(const uint8_t *key, const uint8_t *nonce, size_t nonce_len,
                           const uint8_t *plain, size_t plain_len,
                           uint8_t *cipher, uint8_t *tag, size_t tag_len);

    int (*aes_ccm_decrypt)(const uint8_t *key, const uint8_t *nonce, size_t nonce_len,
                           const uint8_t *cipher, size_t cipher_len,
                           const uint8_t *tag, size_t tag_len, uint8_t *plain);

    /** P-256 ECDH：peer_pub 为对端公钥，priv 为本端私钥，输出共享密钥。 */
    int (*ecdh_p256)(const uint8_t *peer_pub, size_t peer_len,
                     const uint8_t *priv, uint8_t *shared, size_t *shared_len);
} device_crypto_ops_t;

void device_crypto_hal_set(const device_crypto_ops_t *ops);
const device_crypto_ops_t *device_crypto_hal_get(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_CRYPTO_HAL_H */
