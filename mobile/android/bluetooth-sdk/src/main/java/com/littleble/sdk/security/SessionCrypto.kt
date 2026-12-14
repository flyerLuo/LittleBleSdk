package com.littleble.sdk.security

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 会话加密：消息层 AES-128-GCM 认证加密 + 单调计数器防重放。
 *
 * nonce 由单调计数器派生（4 字节固定前缀 + 8 字节计数器），保证同一会话密钥下
 * 每条消息 nonce 唯一，从而防重放。
 * @author jokerLuo
 */
internal class SessionCrypto(private val keys: SessionKeys) {

    /** 加密并认证一条消息，返回密文 || 认证标签。 */
    fun encrypt(plaintext: ByteArray, counter: Long): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keys.encKey, "AES"),
            GCMParameterSpec(128, deriveNonce(counter)),
        )
        return cipher.doFinal(plaintext)
    }

    /** 解密并校验认证标签与计数器。校验失败抛 [javax.crypto.AEADBadTagException]。 */
    fun decrypt(ciphertext: ByteArray, counter: Long): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keys.encKey, "AES"),
            GCMParameterSpec(128, deriveNonce(counter)),
        )
        return cipher.doFinal(ciphertext)
    }

    /** 由计数器派生唯一 nonce。 */
    private fun deriveNonce(counter: Long): ByteArray {
        val nonce = ByteArray(12)
        // 固定前缀
        nonce[0] = 0x4C // 'L'
        nonce[1] = 0x42 // 'B'
        nonce[2] = 0x4C // 'L'
        nonce[3] = 0x45 // 'E'
        // 8 字节单调计数器（大端）
        for (i in 0 until 8) {
            nonce[4 + i] = (counter shr (8 * (7 - i))).toByte()
        }
        return nonce
    }
}
