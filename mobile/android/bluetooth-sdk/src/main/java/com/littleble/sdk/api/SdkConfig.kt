package com.littleble.sdk.api

import com.littleble.sdk.core.ReconnectPolicy

/**
 * 日志级别。
 * @author jokerLuo
 */
enum class LogLevel { VERBOSE, DEBUG, INFO, WARN, ERROR }

/**
 * SDK 初始化配置。
 * @author jokerLuo
 */
data class BleSdkConfig(
    /** 保留的公司/厂商标识，当前不参与日志或指标输出。 */
    val companyId: String = "your-company",
    /** 日志最低输出级别；仅在 logEnabled=true 时生效。 */
    val logLevel: LogLevel = LogLevel.INFO,
    /** 重连策略，见 core.ReconnectPolicy。 */
    val reconnectPolicy: ReconnectPolicy = ReconnectPolicy.Default,
    /** 扫描超时（毫秒）。 */
    val scanTimeoutMs: Long = 10_000,
    val connectTimeoutMs: Long = 20_000,
    val serviceDiscoveryTimeoutMs: Long = 10_000,
    val commandTimeoutMs: Long = 5_000,
    /** 保留参数，认证未接入，当前不生效。 */
    val authTimeoutMs: Long = 10_000,
    /** 保留参数，当前不自动重试命令，此值不生效。 */
    val commandRetryCount: Int = 2,
    /** 保留的命令重试间隔（毫秒），当前不生效。 */
    val commandRetryDelayMs: Long = 200,
    /** 保留参数，当前通过互斥锁串行执行 GATT 操作，不限制等待队列容量。 */
    val gattQueueCapacity: Int = 32,
    /** 最大并发连接数（受系统蓝牙资源限制）。 */
    val maxConnections: Int = 4,
    /** 是否输出 SDK 日志；默认关闭。进程级配置，以最后一次初始化为准。 */
    val logEnabled: Boolean = false,
)
