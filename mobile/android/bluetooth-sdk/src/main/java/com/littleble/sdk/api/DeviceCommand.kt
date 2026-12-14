package com.littleble.sdk.api

/**
 * 面向业务的设备命令。业务插件（车辆/门锁/传感器）扩展更多动作类型。
 * @author jokerLuo
 */
sealed interface DeviceCommand

/**
 * 执行设备动作，如锁车、开锁、寻车等。
 * @author jokerLuo
 */
data class ExecAction(
    val actionId: String,
    val arguments: ByteArray,
    /** 幂等键（对应 protocol idempotency_key，bytes），避免重试导致重复动作。 */
    val idempotencyKey: ByteArray? = null,
) : DeviceCommand

/**
 * 订阅遥测/事件主题与频率。
 * @author jokerLuo
 */
data class SubscribeCommand(
    val topics: List<String>,
    val intervalMs: Int,
) : DeviceCommand

/**
 * 读取诊断数据。
 * @author jokerLuo
 */
data class DiagnosticRead(
    val codes: List<String>,
) : DeviceCommand
