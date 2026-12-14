package com.littleble.sdk.api

import java.security.MessageDigest

/**
 * @author jokerLuo
 */
object FirmwareValidator {
    /** 校验固件长度、摘要与签名清单。 */
    fun validate(manifest: FirmwareManifest, firmware: ByteArray) {
        require(firmware.isNotEmpty() && manifest.imageSize == firmware.size) { "固件长度不匹配" }
        require(manifest.sha256.size == 32 && MessageDigest.isEqual(manifest.sha256,
            MessageDigest.getInstance("SHA-256").digest(firmware))) { "固件摘要不匹配" }
        require(manifest.productId.isNotBlank() && manifest.firmwareVersion.isNotBlank()) { "缺少产品或版本信息" }
        require(manifest.signatureAlgorithm == "ECDSA_P256_SHA256" && manifest.signature.isNotEmpty()) { "缺少有效签名清单" }
    }
}
