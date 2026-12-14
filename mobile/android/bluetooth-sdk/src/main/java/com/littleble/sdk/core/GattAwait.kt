package com.littleble.sdk.core

import kotlinx.coroutines.*
import kotlinx.coroutines.selects.select

/** One callback or disconnection, bounded by the operation deadline. Never consumes a later operation's callback. */
internal suspend fun <T : Any> awaitGatt(
    timeoutMs: Long, lost: Deferred<Unit>, disconnectError: () -> Throwable, block: suspend () -> T,
): T? = withTimeoutOrNull(timeoutMs) {
    coroutineScope {
        val callback = async(start = CoroutineStart.UNDISPATCHED) { block() }
        try { select { lost.onAwait { throw disconnectError() }; callback.onAwait { it } } }
        finally { callback.cancel() }
    }
}
