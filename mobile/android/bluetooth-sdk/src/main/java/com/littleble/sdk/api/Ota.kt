package com.littleble.sdk.api

/**
 * 固件 Manifest（由可信发布系统签名）。
 * @author jokerLuo
 */
data class FirmwareManifest(
    val productId: String,
    val hardwareRevisionMin: String,
    val hardwareRevisionMax: String,
    val firmwareVersion: String,
    val imageSize: Int,
    val sha256: ByteArray,
    val securityVersion: Int,
    val signatureAlgorithm: String,
    val signature: ByteArray,
)

/**
 * OTA 进度（设备端返回）。
 * @author jokerLuo
 */
data class OtaProgress(
    val sessionId: ByteArray,
    val receivedOffset: Int,
    val totalSize: Int,
    val state: String,
)

/**
 * OTA 升级结果。
 * @author jokerLuo
 */
sealed interface OtaResult {
    data class Success(val version: String) : OtaResult
    data class Failed(val code: Int, val message: String?) : OtaResult
}
