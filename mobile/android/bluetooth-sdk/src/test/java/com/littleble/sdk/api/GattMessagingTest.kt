package com.littleble.sdk.api

import org.junit.Assert.*
import org.junit.Test

class GattMessagingTest {
    @Test fun parsesWhitespacePrefixesAndUnsignedBytes() {
        assertArrayEquals(byteArrayOf(0, -1, -96), GattPayloadCodec.parseHex("0x00 ff\n0xA0"))
        assertEquals("00 FF A0", GattPayloadCodec.toHex(byteArrayOf(0, -1, -96)))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsPartialByte() { GattPayloadCodec.parseHex("A") }
    @Test(expected = IllegalArgumentException::class) fun rejectsNonHex() { GattPayloadCodec.parseHex("GG") }
    @Test(expected = IllegalArgumentException::class) fun rejectsEmpty() { GattPayloadCodec.parseHex(" ") }
    @Test fun distinguishesWriteModesAndNotifyTypes() {
        val c = GattCharacteristicInfo("service", "char", 0x24)
        assertTrue(c.canWriteWithoutResponse); assertFalse(c.canWrite)
        assertTrue(c.canIndicate); assertFalse(c.canNotify)
    }
    @Test(expected = IllegalArgumentException::class) fun enforcesUtf8BytesRatherThanCharacterCount() {
        GattPayloadCodec.encode("中文", false, 5)
    }
    @Test fun encodesTextWithinByteLimit() {
        assertArrayEquals("中文".toByteArray(Charsets.UTF_8), GattPayloadCodec.encode("中文", false, 6))
    }
}
