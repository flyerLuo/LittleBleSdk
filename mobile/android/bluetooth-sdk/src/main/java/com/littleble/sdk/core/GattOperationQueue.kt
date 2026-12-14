package com.littleble.sdk.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * GATT 操作队列：串行化需要回调确认的 GATT 操作。
 *
 * Android GATT 操作异步，必须按回调推进，不能同步连续调用。
 * 简化实现：以 [Mutex] 串行化每条连接上的 GATT 操作；完整实现应按回调
 * 匹配（DiscoverServices/RequestMtu/Read/Write/Descriptor/ReadRssi）逐项推进。
 * @author jokerLuo
 */
internal class GattOperationQueue(private val capacity: Int = 32) {

    private val mutex = Mutex()

    /** 串行执行一个 GATT 操作块。 */
    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock { block() }
}
