package com.littleble.sdk.protocol

import java.nio.ByteBuffer
import java.util.zip.CRC32

/** 分片标志位。 */
internal const val FRAG_FLAG_START = 0x01
internal const val FRAG_FLAG_END = 0x02
internal const val FRAG_FLAG_ACK_REQUIRED = 0x04
internal const val FRAG_FLAG_ERROR = 0x08

/** 分片头长度：flags(1) + transaction_id(2) + fragment_index(2) + payload_length(1)。 */
internal const val FRAG_HEADER_SIZE = 6
/** START 片额外字段：total_length(4) + crc32(4)。 */
internal const val FRAG_START_EXTRA_SIZE = 8
/** 单片 payload 上限（payload_length 为 uint8）。 */
internal const val FRAG_MAX_PAYLOAD = 255

/**
 * 单个 GATT 分片。
 * @author jokerLuo
 */
internal data class Fragment(
    val flags: Int,
    val transactionId: Int,
    val fragmentIndex: Int,
    val payload: ByteArray,
    /** 仅 START 片有效。 */
    val totalLength: Int = 0,
    val crc32: Long = 0,
) {
    val isStart: Boolean get() = flags and FRAG_FLAG_START != 0
    val isEnd: Boolean get() = flags and FRAG_FLAG_END != 0
}

/** CRC32 校验值（跨语言一致：IEEE CRC-32）。 */
internal fun crc32(data: ByteArray): Long {
    val crc = CRC32()
    crc.update(data)
    return crc.value
}

/**
 * 帧解码器：解析单个 GATT 分片。
 *
 * 分片头格式：
 * ```
 * flags(1) transaction_id(2) fragment_index(2) payload_length(1)
 * [START 片] total_length(4) crc32(4)
 * payload(...)
 * ```
 * @author jokerLuo
 */
internal class FrameDecoder {

    /** 解析单个 GATT 分片的头部与负载。 */
    fun decodeFragment(bytes: ByteArray): Fragment {
        require(bytes.size >= FRAG_HEADER_SIZE) { "truncated fragment header" }
        val buffer = ByteBuffer.wrap(bytes)
        val flags = buffer.get().toInt() and 0xFF
        val transactionId = buffer.short.toInt() and 0xFFFF
        val fragmentIndex = buffer.short.toInt() and 0xFFFF
        val payloadLength = buffer.get().toInt() and 0xFF

        var totalLength = 0
        var crc = 0L
        if (flags and FRAG_FLAG_START != 0) {
            require(buffer.remaining() >= FRAG_START_EXTRA_SIZE) { "truncated start header" }
            totalLength = buffer.int
            crc = buffer.int.toLong() and 0xFFFFFFFFL
        }

        require(payloadLength > 0 && buffer.remaining() == payloadLength) { "invalid fragment length" }
        require(flags and 0xF0 == 0) { "invalid flags" }
        val payload = ByteArray(payloadLength)
        buffer.get(payload)
        return Fragment(flags, transactionId, fragmentIndex, payload, totalLength, crc)
    }
}
