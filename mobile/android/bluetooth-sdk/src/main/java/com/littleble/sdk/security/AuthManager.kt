package com.littleble.sdk.security

import com.google.protobuf.ByteString
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.protocol.CommandProto
import com.littleble.sdk.protocol.CommonProto
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 应用层认证管理：HELLO -> AUTH_START(ECDH) -> AUTH_CHALLENGE -> AUTH_FINISH -> AUTH_OK。
 *
 * 密码学：P-256 ECDH + HKDF-SHA256 派生会话密钥，后续消息用 AES-GCM 加密认证。
 * 设备证书/签名验证依赖企业 CA（部署时注入），此处留 TODO。
 * @author jokerLuo
 */
internal class AuthManager {

    /** 执行完整认证并返回会话密钥。 */
    suspend fun authenticate(transport: AuthTransport): Result<SessionKeys> {
        return try {
            Result.success(doAuthenticate(transport))
        } catch (e: Exception) {
            Result.failure(BleSdkError.AuthenticationFailed)
        }
    }

    /** 完成 HELLO 到 AUTH_FINISH 的握手流程。 */
    private suspend fun doAuthenticate(transport: AuthTransport): SessionKeys {
        // 1) HELLO：携带客户端随机数与协议版本
        val clientNonce = randomBytes(16)
        transport.send(
            CommonProto.MessageType.HELLO.number,
            CommandProto.Hello.newBuilder()
                .setClientNonce(ByteString.copyFrom(clientNonce))
                .setProtocolMajor(1)
                .setProtocolMinor(0)
                .build()
                .toByteArray(),
        )
        val helloAck = CommandProto.HelloAck.parseFrom(
            transport.receive(CommonProto.MessageType.HELLO.number)
        )
        // TODO: 验证设备证书（DER X.509，用企业 CA 根证书验签与身份）

        // 2) AUTH_START：生成 P-256 ECDH 临时密钥对
        val keyPair = generateEcKeyPair()
        transport.send(
            CommonProto.MessageType.AUTH_START.number,
            CommandProto.AuthStart.newBuilder()
                .setClientEphemeralPublicKey(ByteString.copyFrom(publicKeyBytes(keyPair)))
                .build()
                .toByteArray(),
        )
        val challenge = CommandProto.AuthChallenge.parseFrom(
            transport.receive(CommonProto.MessageType.AUTH_START.number)
        )
        // TODO: 验证设备签名（用设备证书公钥验签，防中间人）

        // 3) ECDH 共享密钥 + HKDF 派生会话密钥
        val shared = ecdhSharedSecret(keyPair, challenge.deviceEphemeralPublicKey.toByteArray())
        val sessionKeys = deriveSessionKeys(
            clientNonce,
            helloAck.deviceNonce.toByteArray(),
            shared,
        )

        // 4) AUTH_FINISH：proof = HMAC(macKey, client_nonce || device_nonce)
        val proof = hmacSha256(
            sessionKeys.macKey,
            clientNonce + helloAck.deviceNonce.toByteArray(),
        )
        transport.send(
            CommonProto.MessageType.AUTH_FINISH.number,
            CommandProto.AuthFinish.newBuilder()
                .setProof(ByteString.copyFrom(proof))
                .build()
                .toByteArray(),
        )
        val authOk = CommandProto.AuthOk.parseFrom(
            transport.receive(CommonProto.MessageType.AUTH_FINISH.number)
        )

        return sessionKeys.copy(sessionId = authOk.sessionId.toByteArray())
    }

    // ---- 密码学原语 ----

    /** 生成指定长度的安全随机字节。 */
    private fun randomBytes(len: Int): ByteArray = ByteArray(len).also { SecureRandom().nextBytes(it) }

    /** 生成 P-256 临时密钥对。 */
    private fun generateEcKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()

    /** 导出公钥的 X.509 编码字节。 */
    private fun publicKeyBytes(keyPair: KeyPair): ByteArray = keyPair.public.encoded

    /** 计算与对端公钥的 ECDH 共享密钥。 */
    private fun ecdhSharedSecret(keyPair: KeyPair, peerPublicKey: ByteArray): ByteArray {
        val keyFactory = KeyFactory.getInstance("EC")
        val peer = keyFactory.generatePublic(X509EncodedKeySpec(peerPublicKey))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(keyPair.private)
        agreement.doPhase(peer, true)
        return agreement.generateSecret()
    }

    /** 用 HKDF 从共享密钥派生加解密密钥。 */
    private fun deriveSessionKeys(clientNonce: ByteArray, deviceNonce: ByteArray, shared: ByteArray): SessionKeys {
        val salt = clientNonce + deviceNonce
        val okm = hkdfSha256(shared, salt, "littleble-session".toByteArray(), 32)
        return SessionKeys(
            sessionId = ByteArray(0), // 由 AUTH_OK 的 session_id 回填
            encKey = okm.copyOfRange(0, 16),
            macKey = okm.copyOfRange(16, 32),
        )
    }

    /** 计算 HMAC-SHA256 摘要。 */
    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(key, "HmacSHA256"))
        }.doFinal(data)

    /** HKDF-SHA256（RFC 5869）。 */
    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        mac.init(SecretKeySpec(effectiveSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        val okm = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, okm, offset, copy)
            offset += copy
            counter++
        }
        return okm
    }
}

/**
 * 认证所需的底层发送/接收通道抽象（由会话实现）。
 * @author jokerLuo
 */
internal interface AuthTransport {
    /** 发送一条认证消息。 */
    suspend fun send(type: Int, payload: ByteArray)
    /** 接收指定类型的认证响应。 */
    suspend fun receive(type: Int): ByteArray
}

/**
 * @author jokerLuo
 */
internal data class SessionKeys(
    val sessionId: ByteArray,
    val encKey: ByteArray,
    val macKey: ByteArray,
)
