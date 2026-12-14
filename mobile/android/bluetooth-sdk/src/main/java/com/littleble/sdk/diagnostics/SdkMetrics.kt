package com.littleble.sdk.diagnostics

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * SDK 指标：记录连接耗时、命令 RTT、丢包/重传、OTA 阶段与错误码。
 * @author jokerLuo
 */
internal object SdkMetrics {

    private val counters = ConcurrentHashMap<String, AtomicLong>()
    private val timings = ConcurrentHashMap<String, MutableList<Long>>()

    /** 记录一次事件（如 CONNECT_STARTED / COMMAND_SENT / OTA_SUCCESS）。 */
    fun recordEvent(name: String, attrs: Map<String, String> = emptyMap()) {
        counters.computeIfAbsent("event.$name") { AtomicLong(0) }.incrementAndGet()
        attrs.forEach { (k, v) ->
            counters.computeIfAbsent("attr.$name.$k.$v") { AtomicLong(0) }.incrementAndGet()
        }
    }

    /** 记录一次耗时（如 connect_ms / command_rtt_ms）。 */
    fun recordTiming(name: String, durationMs: Long) {
        timings.getOrPut(name) { CopyOnWriteArrayList<Long>() }.add(durationMs)
    }

    /** 返回当前指标快照。 */
    fun snapshot(): Map<String, Any> {
        val result = mutableMapOf<String, Any>()
        counters.forEach { (k, v) -> result["counter.$k"] = v.get() }
        timings.forEach { (k, v) ->
            if (v.isNotEmpty()) {
                val sorted = v.sorted()
                result["timing.$k.count"] = sorted.size
                result["timing.$k.avg_ms"] = sorted.average()
                result["timing.$k.p95_ms"] = percentile(sorted, 95).toDouble()
                result["timing.$k.max_ms"] = sorted.last().toDouble()
            }
        }
        return result
    }

    /** 重置所有指标。 */
    fun reset() {
        counters.clear()
        timings.clear()
    }

    /** 计算升序列表中第 p 百分位的值。 */
    private fun percentile(sorted: List<Long>, p: Int): Long {
        val idx = ((p / 100.0) * (sorted.size - 1)).toInt().coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }
}
