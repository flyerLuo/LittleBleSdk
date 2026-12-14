package com.littleble.sdk.diagnostics

import android.util.Log
import com.littleble.sdk.api.LogLevel

/**
 * SDK 日志统一入口，默认关闭。
 *
 * 由 [com.littleble.sdk.api.BleSdkConfig.logEnabled] 控制开关，
 * [com.littleble.sdk.api.BleSdkConfig.logLevel] 控制最低输出级别。
 * 这是进程级配置，以最后一次 SDK 初始化为准。
 *
 * 隐私要求：
 * - 不记录明文密码、会话密钥、认证证明、完整敏感配置。
 * - 设备序列号按需脱敏。
 * - 默认关闭原始数据包持久化。
 * @author jokerLuo
 */
internal object SdkLogger {

    @Volatile
    private var enabled = false

    @Volatile
    var level: LogLevel = LogLevel.INFO

    /** 日志输出端；默认丢弃，测试或宿主可替换。 */
    @Volatile
    var sink: (level: LogLevel, tag: String, message: String) -> Unit = { _, _, _ -> }

    /** 按 SDK 初始化配置打开/关闭日志并设置最低级别。 */
    fun configure(enable: Boolean, minLevel: LogLevel) {
        enabled = enable
        level = minLevel
        sink = if (enable) ::writeToLogcat else { _, _, _ -> }
    }

    /** 输出 VERBOSE 级别日志。 */
    fun v(tag: String, message: String) = log(LogLevel.VERBOSE, tag, message)

    /** 输出 DEBUG 级别日志。 */
    fun d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)

    /** 输出 INFO 级别日志。 */
    fun i(tag: String, message: String) = log(LogLevel.INFO, tag, message)

    /** 输出 WARN 级别日志。 */
    fun w(tag: String, message: String) = log(LogLevel.WARN, tag, message)

    /** 输出 ERROR 级别日志。 */
    fun e(tag: String, message: String) = log(LogLevel.ERROR, tag, message)

    /** 按开关和级别过滤后交给 sink。 */
    private fun log(logLevel: LogLevel, tag: String, message: String) {
        if (!enabled || logLevel.ordinal < level.ordinal) {
            return
        }
        sink(logLevel, tag, message)
    }

    /** 写入 Android Logcat，tag 由调用方按模块指定。 */
    private fun writeToLogcat(logLevel: LogLevel, tag: String, message: String) {
        when (logLevel) {
            LogLevel.VERBOSE -> Log.v(tag, message)
            LogLevel.DEBUG -> Log.d(tag, message)
            LogLevel.INFO -> Log.i(tag, message)
            LogLevel.WARN -> Log.w(tag, message)
            LogLevel.ERROR -> Log.e(tag, message)
        }
    }
}
