package com.littleble.sdk.api

/**
 * @author jokerLuo
 */
data class GattCharacteristicInfo(
    val serviceUuid: String, val uuid: String, val properties: Int,
    val notificationManagedBySdk: Boolean = false,
    val allowsRawWrite: Boolean = true,
    /** 服务发现返回的描述符 UUID，不触发额外的 GATT 读操作。 */
    val descriptorUuids: List<String> = emptyList(),
) {
    val canRead: Boolean get() = properties and 0x02 != 0
    val canWrite: Boolean get() = properties and 0x08 != 0
    val canWriteWithoutResponse: Boolean get() = properties and 0x04 != 0
    val canNotify: Boolean get() = properties and 0x10 != 0
    val canIndicate: Boolean get() = properties and 0x20 != 0
    val key: String get() = "$serviceUuid/$uuid"
}

/**
 * @author jokerLuo
 */
data class GattNotification(val serviceUuid: String, val characteristicUuid: String, val value: ByteArray)

/**
 * @author jokerLuo
 */
object GattPayloadCodec {
    /** 将文本编码为待写入的字节。 */
    fun encode(text: String, hex: Boolean, maxBytes: Int): ByteArray {
        val bytes = if (hex) parseHex(text) else text.toByteArray(Charsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= maxBytes) { "消息需为 1..$maxBytes 字节，当前为 ${bytes.size} 字节" }
        return bytes
    }
    /** 解析空格分隔的十六进制字符串。 */
    fun parseHex(text: String): ByteArray {
        val hex = text.replace(Regex("0[xX]"), "").filterNot { it.isWhitespace() }
        require(hex.isNotEmpty() && hex.length % 2 == 0 && hex.all { it.digitToIntOrNull(16) != null }) {
            "请输入完整的十六进制字节，例如 01 FF A0"
        }
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
    /** 将字节数组格式化为十六进制文本。 */
    fun toHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 255) }
}
