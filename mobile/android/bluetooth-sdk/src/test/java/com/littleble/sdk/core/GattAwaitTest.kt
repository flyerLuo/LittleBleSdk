package com.littleble.sdk.core

import com.littleble.sdk.api.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class GattAwaitTest {
    @Test fun preservesFailureStatus() = runBlocking {
        val result = CompletableDeferred<Int>().apply { complete(133) }
        assertEquals(133, awaitGatt(100, CompletableDeferred(), { error("lost") }) { result.await() })
    }
    @Test fun disconnectInterruptsMissingCallback() = runBlocking {
        val lost = CompletableDeferred<Unit>().apply { complete(Unit) }
        try {
            awaitGatt(1000, lost, { BleSdkError.ConnectionLost }) { awaitCancellation() }
            fail("expected disconnect")
        } catch (_: BleSdkError.ConnectionLost) { }
    }
    @Test fun missingCallbackReturnsTimeout() = runBlocking {
        assertNull(awaitGatt(1, CompletableDeferred(), { error("lost") }) { delay(1000); 1 })
    }
}
