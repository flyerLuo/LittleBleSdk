package com.littleble.sdk.protocol

import org.junit.Assert.*
import org.junit.Test

class FrameCodecTest {
    @Test fun roundTripAtMinimumMtu() {
        val bytes = ByteArray(2048) { it.toByte() }
        val assembler = FragmentAssembler(4096)
        var result: ByteArray? = null
        FrameEncoder().encode(bytes, 23, 1).forEach {
            result = assembler.accept(FrameDecoder().decodeFragment(it))
        }
        assertArrayEquals(bytes, result)
    }
    @Test fun rejectsMissingIndexEvenWhenLengthAndCrcMatch() {
        val bytes = byteArrayOf(1, 2)
        val assembler = FragmentAssembler(100)
        assembler.accept(Fragment(FRAG_FLAG_START, 1, 0, byteArrayOf(1), 2, crc32(bytes)))
        assertNull(assembler.accept(Fragment(FRAG_FLAG_END, 1, 2, byteArrayOf(2))))
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsTruncatedHeader() { FrameDecoder().decodeFragment(byteArrayOf(1)) }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsTrailingBytes() {
        FrameDecoder().decodeFragment(FrameEncoder().encode(byteArrayOf(1), 23, 1).single() + byteArrayOf(2))
    }
}
