package com.littleble.sdk.core

import kotlin.random.Random

/**
 * 重连策略：指数退避 + 随机抖动。
 *
 * ```
 * delay = min(base * 2^attempt, maxDelay) + randomJitter
 * ```
 * @author jokerLuo
 */
sealed interface ReconnectPolicy {
    /** 默认策略：初始 1s，递增上限 30s。 */
    data object Default : ReconnectPolicy

    /** 禁用自动重连。 */
    data object Disabled : ReconnectPolicy

    /** 自定义退避；jitterMs=0 表示无抖动，maxAttempts=0 表示不尝试重连。 */
    data class Custom(
        val baseDelayMs: Long,
        val maxDelayMs: Long,
        val maxAttempts: Int,
        val jitterMs: Long,
    ) : ReconnectPolicy {
        init {
            require(baseDelayMs > 0) { "baseDelayMs must be positive" }
            require(maxDelayMs >= baseDelayMs) { "maxDelayMs must be at least baseDelayMs" }
            require(maxAttempts >= 0) { "maxAttempts must not be negative" }
            require(jitterMs >= 0) { "jitterMs must not be negative" }
        }
    }
}

/**
 * 计算第 [attempt] 次重试的退避延迟（毫秒）。
 */
fun ReconnectPolicy.nextDelayMs(attempt: Int): Long {
    require(attempt >= 0) { "attempt must not be negative" }
    return when (this) {
        is ReconnectPolicy.Disabled -> -1L
        is ReconnectPolicy.Default -> backoffDelayMs(1_000L, 30_000L, 200L, attempt)
        is ReconnectPolicy.Custom -> backoffDelayMs(baseDelayMs, maxDelayMs, jitterMs, attempt)
    }
}

/** 在乘法前检查上限；即使 attempt 极大，也最多迭代 63 次。 */
private fun backoffDelayMs(baseDelayMs: Long, maxDelayMs: Long, jitterMs: Long, attempt: Int): Long {
    var delayMs = baseDelayMs
    var remaining = attempt
    while (remaining > 0 && delayMs < maxDelayMs) {
        delayMs = if (delayMs > maxDelayMs / 2) maxDelayMs else delayMs * 2
        remaining--
    }
    val jitter = if (jitterMs == 0L) 0L else Random.nextLong(jitterMs)
    return minOf(delayMs, Long.MAX_VALUE - jitter) + jitter
}
