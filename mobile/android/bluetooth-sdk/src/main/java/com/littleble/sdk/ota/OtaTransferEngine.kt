package com.littleble.sdk.ota

import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.CommandResult

/**
 * OTA 传输引擎：分片发送、ACK 校验。
 *
 * 当前实现为逐片发送（每片等待 ACK）；大文件高吞吐可扩展为窗口 + credit flow
 * control（一次发多片再统一确认），避免无节制发送。
 * @author jokerLuo
 */
internal class OtaTransferEngine {

    /**
     * 顺序传输固件，每片等待 [sendChunk] 返回的 ACK。
     *
     * @param firmware 完整固件字节。
     * @param chunkSize 单片大小（受 MTU 与分片头限制）。
     * @param sendChunk 发送一片并返回结果（code==0 为成功）。
     */
    suspend fun transfer(
        firmware: ByteArray,
        chunkSize: Int,
        sendChunk: suspend (offset: Int, chunk: ByteArray) -> CommandResult,
    ) {
        var offset = 0
        while (offset < firmware.size) {
            val end = minOf(offset + chunkSize, firmware.size)
            val chunk = firmware.copyOfRange(offset, end)
            val result = sendChunk(offset, chunk)
            if (result.code != 0) {
                throw BleSdkError.DeviceRejected(result.code)
            }
            offset = end
        }
    }
}
