package com.littleble.sdk.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 设备会话连接状态机。
 * @author jokerLuo
 */
enum class ConnectionState {
    IDLE,
    SCANNING,
    CONNECTING,
    DISCOVERING,
    NEGOTIATING,   // MTU / CCCD
    AUTHENTICATING,
    CONNECTED,    // GATT 已连接并发现服务；不支持 LittleBle 协议
    READY,
    RECONNECTING,
    DISCONNECTING,
    DISCONNECTED,
    FAILED,
}

/**
 * 高频遥测（允许采样/合并）。
 * @author jokerLuo
 */
data class DeviceTelemetry(
    val timestampMs: Long,
    val sequence: Long,
    val topic: String,
    val sample: ByteArray,
)

/**
 * 关键事件（不可随意丢弃）。
 * @author jokerLuo
 */
data class DeviceEvent(
    val timestampMs: Long,
    val eventId: Long,
    val type: String,
    val payload: ByteArray,
)

/**
 * 设备状态快照。
 * @author jokerLuo
 */
data class DeviceStatus(val timestampMs: Long, val state: ByteArray)

/**
 * 配置快照与条目。
 * @author jokerLuo
 */
data class ConfigSnapshot(val revision: Long, val updatedAt: Long, val entries: List<ConfigEntry>)
/**
 * @author jokerLuo
 */
data class ConfigEntry(val key: String, val value: ByteArray, val valueType: Int)
/**
 * @author jokerLuo
 */
data class SetConfigCommand(val expectedRevision: Long, val changes: List<ConfigEntry>)
/**
 * @author jokerLuo
 */
data class ConfigResult(val newRevision: Long, val code: Int)

/**
 * 命令执行结果。
 * @author jokerLuo
 */
data class CommandResult(val code: Int, val message: String?, val result: ByteArray?)

/**
 * 与单个设备的会话。连接状态通过 [connectionState] 发布，数据通过 Flow 推送。
 * @author jokerLuo
 */
interface DeviceSession {
    val gattCharacteristics: List<GattCharacteristicInfo> get() = emptyList()
    /** 原始 GATT 通知，诊断用途；拥塞时丢弃旧样本。 */
    val notifications: Flow<GattNotification> get() = kotlinx.coroutines.flow.emptyFlow()
    val maxWritePayloadSize: Int get() = 20

    /** 开启或关闭指定特征值的通知订阅。 */
    suspend fun setNotifications(serviceUuid: String, characteristicUuid: String, enabled: Boolean) {
        throw BleSdkError.Unsupported("当前会话不支持原始 GATT 订阅")
    }
    /** 单次 ATT 写入，不自动拆分任意设备的业务协议；成功仅表示 GATT 写入完成。 */
    suspend fun writeCharacteristic(serviceUuid: String, characteristicUuid: String, value: ByteArray, withResponse: Boolean = true) {
        throw BleSdkError.Unsupported("当前会话不支持原始 GATT 写入")
    }
    /** 发现的 GATT 服务 UUID；普通 BLE 连接也可读取。 */
    val gattServices: List<String> get() = emptyList()

    /** 最新连接状态。 */
    val connectionState: StateFlow<ConnectionState>

    /** 高频遥测流。 */
    val telemetry: Flow<DeviceTelemetry>

    /** 关键事件流。 */
    val events: Flow<DeviceEvent>

    /** 设备能力（连接握手后可用，不代表已认证）。 */
    val capabilities: DeviceCapabilities?

    /** 读取设备当前状态快照。 */
    suspend fun getStatus(): DeviceStatus
    /** 读取设备当前配置快照。 */
    suspend fun getConfig(): ConfigSnapshot
    /** 写入设备配置；当前安全会话未接入，抛出 [BleSdkError.Unsupported]。 */
    suspend fun setConfig(command: SetConfigCommand): ConfigResult
    /** 执行业务命令；当前 [ExecAction] 因安全会话未接入而抛出 [BleSdkError.Unsupported]。 */
    suspend fun execute(command: DeviceCommand): CommandResult

    /**
     * 发送任意协议命令（通用入口，供业务插件扩展）。
     *
     * @param type 协议消息类型编号，见 [MessageTypes]。
     * @param payload 对应消息的 Protobuf 序列化字节。
     */
    suspend fun sendCommand(type: Int, payload: ByteArray): CommandResult

    /** 校验固件清单后发起升级；当前信任根未接入，校验后抛出 [BleSdkError.Unsupported]。 */
    suspend fun startOta(manifest: FirmwareManifest, firmware: ByteArray): OtaResult

    /** 查询 OTA 进度与可恢复 offset。 */
    suspend fun queryOta(): OtaProgress

    /** 断开连接并释放会话资源。 */
    suspend fun disconnect()
}

/**
 * 设备能力（GET_CAPABILITIES 结果）。
 * @author jokerLuo
 */
data class DeviceCapabilities(
    val productId: String,
    val model: String,
    val hardwareRevision: String,
    val protocolMajor: Int,
    val protocolMinor: Int,
    val features: List<String>,
    val maxMessageSize: Int,
    val maxConnections: Int,
    val supportsOta: Boolean,
    val supportsConfigRevision: Boolean,
)
