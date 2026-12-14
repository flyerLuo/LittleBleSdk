package com.littleble.sdk.api

/**
 * SDK 对外统一错误模型。不要把 Android status code 原样暴露给业务层。
 *
 * 说明：以密封类继承 [Exception] 实现（而非文档草案中的 sealed interface），
 * 使其可直接用于 Kotlin `Result.failure()`、`runCatching` 与 `try/catch`。
 * @author jokerLuo
 */
sealed class BleSdkError(message: String? = null, cause: Throwable? = null) :
    Exception(message, cause) {

    object BluetoothUnavailable : BleSdkError()
    object LocationServicesDisabled : BleSdkError("扫描需要开启系统定位服务")
    class PermissionDenied(val permissions: List<String> = emptyList(), val operation: String = "BLE") :
        BleSdkError("$operation 缺少权限: ${permissions.joinToString()}")
    class InvalidData(message: String) : BleSdkError(message)
    class Unsupported(message: String) : BleSdkError(message)
    object DeviceNotFound : BleSdkError()
    object ConnectionTimeout : BleSdkError()
    object ConnectionLost : BleSdkError()
    object ServiceNotFound : BleSdkError()
    object AuthenticationFailed : BleSdkError()
    object OperationTimeout : BleSdkError()
    object ProtocolMismatch : BleSdkError()

    class DeviceRejected(val code: Int) : BleSdkError("device rejected code=$code")

    class PlatformError(val code: Int, message: String?) : BleSdkError(message)
    class ConnectionFailure(
        val stage: ConnectionStage, val status: Int? = null,
        val characteristicUuid: String? = null, val timedOut: Boolean = false,
        cause: Throwable? = null,
    ) : BleSdkError("连接阶段=$stage status=${status ?: "无"} characteristic=${characteristicUuid ?: "无"} timeout=$timedOut", cause)
}

/**
 * @author jokerLuo
 */
enum class ConnectionStage { CONNECT, DISCOVER_SERVICES, MTU, SUBSCRIBE, CAPABILITIES }
