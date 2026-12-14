package com.littleble.sdk.protocol

import java.nio.ByteBuffer

/**
 * 帧编码器：将一条业务消息编码为若干 GATT 分片。
 *
 * 每片携带 transaction_id + fragment_index + flags（START/END/ACK_REQUIRED/ERROR）；
 * START 片额外携带 total_length + crc32，供接收端校验完整性与完整性摘要。
 * @author jokerLuo
 */
internal class FrameEncoder {

    /** 将消息编码为若干 GATT 分片。 */
    fun encode(message: ByteArray, mtu: Int, transactionId: Int): List<ByteArray> {
        require(message.isNotEmpty()) { "empty message" }
        require(mtu >= 23) { "mtu too small: $mtu" }

        val totalCrc = crc32(message)
        val fragments = mutableListOf<ByteArray>()

        var offset = 0
        var index = 0
        while (offset < message.size) {
            val isStart = index == 0
            val headerSize = FRAG_HEADER_SIZE + if (isStart) FRAG_START_EXTRA_SIZE else 0
            // 单片 payload 受 ATT MTU 与 uint8 长度字段双重限制
            val payloadSize = minOf(message.size - offset, mtu - 3 - headerSize, FRAG_MAX_PAYLOAD)
            require(payloadSize > 0) { "mtu $mtu 不足以承载分片头" }
            val isEnd = offset + payloadSize >= message.size

            var flags = 0
            if (isStart) flags = flags or FRAG_FLAG_START
            if (isEnd) flags = flags or FRAG_FLAG_END

            val buffer = ByteBuffer.allocate(headerSize + payloadSize)
            buffer.put(flags.toByte())
            buffer.putShort(transactionId.toShort())
            buffer.putShort(index.toShort())
            buffer.put(payloadSize.toByte())
            if (isStart) {
                buffer.putInt(message.size)
                buffer.putInt(totalCrc.toInt())
            }
            buffer.put(message, offset, payloadSize)

            fragments.add(buffer.array())
            offset += payloadSize
            index++
        }
        return fragments
    }
}
