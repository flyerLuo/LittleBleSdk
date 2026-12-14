package com.littleble.sdk.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ReconnectPolicyTest {
    @Test
    fun zeroJitterProducesExactCappedExponentialDelays() {
        val policy = ReconnectPolicy.Custom(1_000, 5_000, 10, 0)
        val actual = (0..5).map { policy.nextDelayMs(it) }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 5_000L, 5_000L, 5_000L), actual)
    }

    @Test
    fun defaultDelayRemainsCappedForLargeAttempts() {
        for (attempt in listOf(54, 63, 64, 100, Int.MAX_VALUE)) {
            assertTrue(ReconnectPolicy.Default.nextDelayMs(attempt) in 30_000L..30_199L)
        }
    }

    @Test
    fun customDelayDoesNotOverflowBeforeReachingItsCap() {
        val policy = ReconnectPolicy.Custom(Long.MAX_VALUE / 2 + 1, Long.MAX_VALUE, 3, 0)
        assertEquals(Long.MAX_VALUE, policy.nextDelayMs(1))
        assertEquals(Long.MAX_VALUE, policy.nextDelayMs(Int.MAX_VALUE))
    }

    @Test
    fun jitterAdditionSaturatesInsteadOfWrappingNegative() {
        val policy = ReconnectPolicy.Custom(Long.MAX_VALUE, Long.MAX_VALUE, 3, 100)
        repeat(100) {
            assertEquals(Long.MAX_VALUE, policy.nextDelayMs(0))
        }
    }

    @Test
    fun rejectsNegativeAttempts() {
        assertThrows(IllegalArgumentException::class.java) {
            ReconnectPolicy.Default.nextDelayMs(-1)
        }
    }

    @Test
    fun rejectsInvalidCustomParameters() {
        val invalid = listOf(
            longArrayOf(0, 1_000, 3, 0),
            longArrayOf(-1, 1_000, 3, 0),
            longArrayOf(1_000, 999, 3, 0),
            longArrayOf(1_000, 1_000, -1, 0),
            longArrayOf(1_000, 1_000, 3, -1),
        )
        for (values in invalid) {
            assertThrows(IllegalArgumentException::class.java) {
                ReconnectPolicy.Custom(values[0], values[1], values[2].toInt(), values[3])
            }
        }
    }

    @Test
    fun disabledPolicyRetainsItsSentinel() {
        assertEquals(-1L, ReconnectPolicy.Disabled.nextDelayMs(0))
    }
}
