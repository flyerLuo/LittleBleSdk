package com.littleble.sdk.core

import org.junit.Assert.*
import org.junit.Test

class ConnectionPolicyTest {
    @Test fun returnedMissingPermissionStatusIsHandledLikeSecurityException() {
        // Android 13 write APIs return status 6 when BLUETOOTH_CONNECT is missing.
        assertThrows(SecurityException::class.java) { ConnectionPolicy.isWriteAccepted(6) }
    }
    @Test fun writeStatusDistinguishesAcceptedAndRejectedRequests() {
        assertTrue(ConnectionPolicy.isWriteAccepted(0))
        assertFalse(ConnectionPolicy.isWriteAccepted(Int.MAX_VALUE))
    }
    @Test fun indicateOnlyUsesIndicationCccd() { assertArrayEquals(byteArrayOf(2, 0), ConnectionPolicy.cccdValue(0x20)) }
    @Test fun notifyUsesNotificationCccd() { assertArrayEquals(byteArrayOf(1, 0), ConnectionPolicy.cccdValue(0x10)) }
    @Test(expected = IllegalArgumentException::class)
    fun readOnlyCannotBeSubscribed() { ConnectionPolicy.cccdValue(0x02) }
}
