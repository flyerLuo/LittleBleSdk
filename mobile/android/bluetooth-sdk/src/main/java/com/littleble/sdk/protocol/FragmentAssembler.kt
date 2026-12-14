package com.littleble.sdk.protocol

/**
 * 有界、按序的分片组装器。
 *
 * BLE 在同一连接上保证通知顺序，因此只按 fragment_index 顺序拼接；
 * 组装超时、序号跳变、CRC 不匹配的组装会被丢弃。
 * @author jokerLuo
 */
internal class FragmentAssembler(private val maxMessageSize: Int) {

    private class Pending(
        val bytes: ByteArray,
        val expectedCrc: Long,
        val createdAtNanos: Long = System.nanoTime(),
    ) {
        var receivedBytes = 0
        var nextFragmentIndex = 0
    }

    private val pendingAssemblies = linkedMapOf<Int, Pending>()

    /** 接收一个分片；完整且校验通过时返回消息，否则返回 null。 */
    fun accept(fragment: Fragment): ByteArray? {
        discardExpiredAssemblies()

        if (fragment.isStart) {
            startAssembly(fragment) ?: return null
        }
        val pending = pendingAssemblies[fragment.transactionId] ?: return null
        if (!appendFragment(pending, fragment)) {
            pendingAssemblies.remove(fragment.transactionId)
            return null
        }
        if (!fragment.isEnd) {
            return null
        }

        pendingAssemblies.remove(fragment.transactionId)
        val complete = pending.receivedBytes == pending.bytes.size
        return pending.bytes.takeIf {
            complete && crc32(pending.bytes) == pending.expectedCrc
        }
    }

    /** 丢弃指定事务尚未完成的分片。 */
    fun release(transactionId: Int) {
        pendingAssemblies.remove(transactionId)
    }

    /** 清空所有未完成的分片组装。 */
    fun clear() {
        pendingAssemblies.clear()
    }

    /** 清理超时未完成的组装。 */
    private fun discardExpiredAssemblies() {
        val now = System.nanoTime()
        pendingAssemblies.entries.removeAll {
            now - it.value.createdAtNanos > ASSEMBLY_TIMEOUT_NANOS
        }
    }

    /** 为 START 分片创建一次新的组装。 */
    private fun startAssembly(fragment: Fragment): Pending? {
        pendingAssemblies.remove(fragment.transactionId)
        if (fragment.fragmentIndex != 0 || fragment.totalLength !in 1..maxMessageSize) {
            return null
        }
        if (pendingAssemblies.size >= MAX_PENDING_ASSEMBLIES) {
            pendingAssemblies.remove(pendingAssemblies.keys.first())
        }
        val pending = Pending(
            bytes = ByteArray(fragment.totalLength),
            expectedCrc = fragment.crc32,
        )
        pendingAssemblies[fragment.transactionId] = pending
        return pending
    }

    /** 按序追加分片数据，序号不连续时返回 false。 */
    private fun appendFragment(pending: Pending, fragment: Fragment): Boolean {
        val remainingBytes = pending.bytes.size - pending.receivedBytes
        if (fragment.fragmentIndex != pending.nextFragmentIndex ||
            fragment.payload.isEmpty() ||
            fragment.payload.size > remainingBytes
        ) {
            return false
        }
        fragment.payload.copyInto(pending.bytes, pending.receivedBytes)
        pending.receivedBytes += fragment.payload.size
        pending.nextFragmentIndex++
        return true
    }

    private companion object {
        const val MAX_PENDING_ASSEMBLIES = 4
        const val ASSEMBLY_TIMEOUT_NANOS = 10_000_000_000L
    }
}
