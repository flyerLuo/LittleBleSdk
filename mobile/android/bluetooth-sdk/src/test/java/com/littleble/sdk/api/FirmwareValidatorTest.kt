package com.littleble.sdk.api

import java.security.MessageDigest
import org.junit.Test

class FirmwareValidatorTest {
    private val bytes = byteArrayOf(1, 2, 3)
    private val manifest = FirmwareManifest("product", "A1", "A3", "1.0", 3,
        MessageDigest.getInstance("SHA-256").digest(bytes), 1, "ECDSA_P256_SHA256", byteArrayOf(1))
    @Test fun acceptsConsistentManifestForFurtherSignatureVerification() {
        FirmwareValidator.validate(manifest, bytes)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsWrongDigest() {
        FirmwareValidator.validate(manifest.copy(sha256 = ByteArray(32)), bytes)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsWrongSize() {
        FirmwareValidator.validate(manifest.copy(imageSize = 4), bytes)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnsignedImage() {
        FirmwareValidator.validate(manifest.copy(signature = byteArrayOf()), bytes)
    }
}
