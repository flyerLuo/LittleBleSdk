package com.littleble.sdk.ota

import com.google.protobuf.ByteString
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.FirmwareManifest
import com.littleble.sdk.api.OtaProgress
import com.littleble.sdk.api.OtaResult
import com.littleble.sdk.core.DeviceSessionImpl
import com.littleble.sdk.protocol.CommonProto
import com.littleble.sdk.protocol.OtaProto
import java.security.SecureRandom

/**
 * OTA 管理：下载固件、校验 Manifest、执行 BLE 传输、展示进度。
 * @author jokerLuo
 */
internal class OtaManager(private val session: DeviceSessionImpl) {

    /** 执行一次固件升级。 */
    suspend fun start(manifest: FirmwareManifest, firmware: ByteArray): OtaResult {
        // 1) OTA_PREPARE：校验升级前置条件
        val prepare = OtaProto.OtaPrepare.newBuilder()
            .setManifest(toProtoManifest(manifest))
            .build()
            .toByteArray()
        var result = session.sendCommand(CommonProto.MessageType.OTA_PREPARE, prepare)
        if (result.code != 0) return OtaResult.Failed(result.code, result.message)

        // 2) OTA_START：开始传输（offset=0 为全新升级，续传见 query）
        val sessionId = randomSessionId()
        val start = OtaProto.OtaStart.newBuilder()
            .setSessionId(ByteString.copyFrom(sessionId))
            .setOffset(0)
            .build()
            .toByteArray()
        result = session.sendCommand(CommonProto.MessageType.OTA_START, start)
        if (result.code != 0) return OtaResult.Failed(result.code, result.message)

        // 3) OTA_DATA：分片传输
        try {
            OtaTransferEngine().transfer(firmware, CHUNK_SIZE) { offset, chunk ->
                val data = OtaProto.OtaData.newBuilder()
                    .setSessionId(ByteString.copyFrom(sessionId))
                    .setOffset(offset)
                    .setChunk(ByteString.copyFrom(chunk))
                    .build()
                    .toByteArray()
                session.sendCommand(CommonProto.MessageType.OTA_DATA, data)
            }
        } catch (e: BleSdkError) {
            return OtaResult.Failed(-1, e.message)
        }

        // 4) OTA_FINISH：结束传输并触发完整性校验
        val finish = OtaProto.OtaFinish.newBuilder()
            .setSessionId(ByteString.copyFrom(sessionId))
            .build()
            .toByteArray()
        result = session.sendCommand(CommonProto.MessageType.OTA_FINISH, finish)
        if (result.code != 0) return OtaResult.Failed(result.code, result.message)

        return OtaResult.Success(manifest.firmwareVersion)
    }

    /** 查询设备端进度与可恢复 offset。 */
    suspend fun query(): OtaProgress {
        val q = OtaProto.OtaQuery.newBuilder().build().toByteArray()
        val result = session.sendCommand(CommonProto.MessageType.OTA_QUERY, q)
        if (result.code != 0) throw BleSdkError.DeviceRejected(result.code)
        val progress = OtaProto.OtaProgress.parseFrom(result.result ?: ByteArray(0))
        return OtaProgress(
            sessionId = progress.sessionId.toByteArray(),
            receivedOffset = progress.receivedOffset,
            totalSize = progress.totalSize,
            state = progress.state.name,
        )
    }

    /** 将业务清单转换为协议清单消息。 */
    private fun toProtoManifest(m: FirmwareManifest): OtaProto.FirmwareManifest =
        OtaProto.FirmwareManifest.newBuilder()
            .setProductId(m.productId)
            .setHardwareRevisionMin(m.hardwareRevisionMin)
            .setHardwareRevisionMax(m.hardwareRevisionMax)
            .setFirmwareVersion(m.firmwareVersion)
            .setImageSize(m.imageSize)
            .setSha256(ByteString.copyFrom(m.sha256))
            .setSecurityVersion(m.securityVersion)
            .setSignatureAlgorithm(m.signatureAlgorithm)
            .setSignature(ByteString.copyFrom(m.signature))
            .build()

    /** 生成随机的 OTA 会话 ID。 */
    private fun randomSessionId(): ByteArray =
        ByteArray(16).also { SecureRandom().nextBytes(it) }

    companion object {
        /** 单片大小（受 MTU 与分片头限制，取保守值）。 */
        private const val CHUNK_SIZE = 200
    }
}
