package com.littleble.sample

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleSdk
import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.ConfigEntry
import com.littleble.sdk.api.ConfigSnapshot
import com.littleble.sdk.api.ConnectionStage
import com.littleble.sdk.api.ConnectionState
import com.littleble.sdk.api.Device
import com.littleble.sdk.api.DeviceSession
import com.littleble.sdk.api.GattCharacteristicInfo
import com.littleble.sdk.api.GattPayloadCodec
import com.littleble.sdk.api.ScanFilter
import com.littleble.sdk.api.SetConfigCommand
import com.littleble.sdk.api.SubscribeCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通信页面的一条收发记录。
 * @author jokerLuo
 */
internal data class CommunicationMessage(
    val id: Long,
    val time: String,
    val direction: String,
    val characteristic: String,
    val hex: String,
    val text: String,
    val service: String = "",
)

/**
 * 示例应用的全部 UI 状态。
 * @author jokerLuo
 */
internal data class SampleState(
    val status: String = "点击扫描开始",
    val selected: String = "未选择设备",
    val capabilities: String = "",
    val devices: List<Device> = emptyList(),
    val scanning: Boolean = false,
    val busy: Boolean = false,
    val connected: Boolean = false,
    val hasSession: Boolean = false,
    val protocolReady: Boolean = false,
    val showCommunication: Boolean = false,
    val characteristics: List<GattCharacteristicInfo> = emptyList(),
    val gattServices: List<String> = emptyList(),
    val subscribed: Set<String> = emptySet(),
    val messages: List<CommunicationMessage> = emptyList(),
    val maxWriteBytes: Int = 20,
    val communicationStatus: String = "请选择特征值开启通知或发送数据",
    val logs: List<String> = emptyList(),
)

/**
 * 示例应用 ViewModel：扫描、连接、协议调试与原始 GATT 通信。
 *
 * 这里只做演示编排，不包含协议细节；协议行为由 SDK 负责。
 * @author jokerLuo
 */
internal class SampleViewModel(application: Application) : AndroidViewModel(application) {

    private val sdk = BleSdk.initialize(
        application,
        BleSdkConfig(),
    )
    private val mutableState = MutableStateFlow(SampleState())
    val state: StateFlow<SampleState> = mutableState

    private var session: DeviceSession? = null
    private var scanJob: Job? = null
    private var scanGeneration = 0
    private var operation: Job? = null
    private var connectionWatcher: Job? = null
    private var telemetryStream: Job? = null
    private var snapshot: ConfigSnapshot? = null
    private var notificationJob: Job? = null
    private var messageSequence = 0L

    // ---- 日志 ----

    /** 追加一条带时间戳的操作日志。 */
    fun log(message: String) {
        val timestamp = SimpleDateFormat(TIME_PATTERN, Locale.ROOT).format(Date())
        mutableState.update { state ->
            state.copy(logs = (state.logs + "$timestamp $message").takeLast(MAX_LOG_LINES))
        }
    }

    /** 清空全部操作日志。 */
    fun clearLogs() {
        mutableState.update { it.copy(logs = emptyList()) }
    }

    /** 查询设备是否支持 BLE。 */
    fun isBleSupported(): Boolean = sdk.isBleSupported()

    /** 检查指定操作的系统可用性。 */
    fun checkAvailability(operation: BleOperation): BleAvailability = sdk.checkAvailability(operation)

    // ---- 扫描 ----

    /** 开始扫描并收集设备列表。 */
    fun scan() {
        if (mutableState.value.busy || mutableState.value.hasSession || scanJob?.isActive == true) {
            return
        }
        val generation = ++scanGeneration
        mutableState.update {
            it.copy(scanning = true, devices = emptyList(), status = "扫描中（10 秒）")
        }
        scanJob = viewModelScope.launch {
            try {
                sdk.scan(ScanFilter()).collect { device -> addScannedDevice(device) }
                log(
                    if (mutableState.value.devices.isEmpty()) "未找到设备，请靠近后重试"
                    else "扫描完成，请选择设备"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("扫描失败: ${e.javaClass.simpleName}")
            } finally {
                if (generation == scanGeneration) {
                    mutableState.update {
                        it.copy(
                            scanning = false,
                            status = if (it.busy || it.hasSession) it.status else "扫描已停止",
                        )
                    }
                }
            }
        }
    }

    /** 停止扫描并复位扫描状态。 */
    fun stopScan() {
        scanGeneration++
        scanJob?.cancel()
        scanJob = null
        mutableState.update {
            it.copy(
                scanning = false,
                status = if (it.scanning && !it.busy && !it.hasSession) "扫描已停止" else it.status,
            )
        }
    }

    /** 将扫描到的设备按信号强度插入列表。 */
    private fun addScannedDevice(device: Device) {
        mutableState.update { state ->
            val otherDevices = state.devices.filterNot { it.id == device.id }
            state.copy(devices = (otherDevices + device).sortedByDescending { it.rssi })
        }
    }

    // ---- 连接 ----

    /** 连接指定设备并监听会话状态。 */
    fun connect(device: Device) {
        if (mutableState.value.busy || session != null) {
            log("请先取消或断开当前连接")
            return
        }
        if (device.isConnectable == false) {
            log("此设备广播为不可连接")
            return
        }
        log("开始连接所选设备")
        stopScan()
        mutableState.update { it.copy(busy = true, selected = device.id, status = "连接中") }

        operation = viewModelScope.launch {
            try {
                val connectedSession = sdk.connect(device.id) { stage -> reportConnectionStage(stage) }
                    .getOrThrow()
                session = connectedSession
                startNotificationRecording(connectedSession)
                applyConnectedSession(connectedSession)
                watchConnection(connectedSession)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportConnectionError(e)
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    /** 把连接阶段显示为状态并写入日志。 */
    private fun reportConnectionStage(stage: ConnectionStage) {
        val message = when (stage) {
            ConnectionStage.CONNECT -> "正在建立 GATT 连接（最多 20 秒）"
            ConnectionStage.DISCOVER_SERVICES -> "GATT 已连接，正在发现服务"
            ConnectionStage.MTU -> "正在协商 MTU"
            ConnectionStage.SUBSCRIBE -> "正在订阅设备通知"
            ConnectionStage.CAPABILITIES -> "正在查询 LittleBle 能力"
        }
        mutableState.update { it.copy(status = message) }
        log(message)
    }

    /** 记录连接失败原因并给出提示。 */
    private fun reportConnectionError(error: Exception) {
        val message = if (error is BleSdkError.ConnectionFailure &&
            error.stage == ConnectionStage.CONNECT && error.status == 133
        ) {
            "GATT 建连失败（status=133）。请确认设备允许连接、未被其他手机占用，靠近后重试。"
        } else {
            "连接失败: ${error.message ?: error.javaClass.simpleName}"
        }
        if (error is BleSdkError.ConnectionFailure) {
            log("连接失败: 阶段=${error.stage} status=${error.status} timeout=${error.timedOut}")
        } else {
            log("连接失败: ${error.javaClass.simpleName}")
        }
        mutableState.update { it.copy(status = message) }
    }

    /** 订阅设备通知并记录收到的数据。 */
    private fun startNotificationRecording(activeSession: DeviceSession) {
        notificationJob?.cancel()
        notificationJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            activeSession.notifications.collect { notification ->
                recordMessage(
                    direction = "RX",
                    service = notification.serviceUuid,
                    characteristic = notification.characteristicUuid,
                    bytes = notification.value,
                )
            }
        }
    }

    /** 用已建会话刷新界面状态与能力信息。 */
    private fun applyConnectedSession(activeSession: DeviceSession) {
        mutableState.update {
            it.copy(
                hasSession = true,
                showCommunication = true,
                messages = emptyList(),
                characteristics = activeSession.gattCharacteristics,
                gattServices = activeSession.gattServices,
                subscribed = managedSubscriptionKeys(activeSession),
                maxWriteBytes = activeSession.maxWritePayloadSize,
                communicationStatus = "连接成功，点击特征查看详情、写入指令或订阅通知",
            )
        }
        snapshot = null
        log(
            if (activeSession.capabilities == null) "GATT 连接成功（普通 BLE 设备）"
            else "LittleBle 会话就绪"
        )
        mutableState.update {
            it.copy(
                capabilities = activeSession.capabilities?.toString()
                    ?: "GATT 服务：\n${activeSession.gattServices.joinToString("\n")}"
            )
        }
    }

    /** 持续监听会话连接状态变化。 */
    private fun watchConnection(activeSession: DeviceSession) {
        connectionWatcher?.cancel()
        connectionWatcher = viewModelScope.launch {
            activeSession.connectionState.collect { connection ->
                onConnectionChanged(activeSession, connection)
            }
        }
    }

    /** 按连接状态更新界面并在断开时清理资源。 */
    private suspend fun onConnectionChanged(
        activeSession: DeviceSession,
        connection: ConnectionState,
    ) {
        if (connection != ConnectionState.READY) {
            snapshot = null
        }
        if (connection == ConnectionState.RECONNECTING) {
            mutableState.update {
                it.copy(
                    subscribed = emptySet(),
                    communicationStatus = "连接恢复中，恢复后请重新开启通知",
                )
            }
        }
        if (connection in CONNECTED_STATES) {
            mutableState.update {
                it.copy(
                    characteristics = activeSession.gattCharacteristics,
                    gattServices = activeSession.gattServices,
                    subscribed = it.subscribed + managedSubscriptionKeys(activeSession),
                    maxWriteBytes = activeSession.maxWritePayloadSize,
                )
            }
        }
        if (connection in DISCONNECTED_STATES) {
            if (session === activeSession) {
                session = null
            }
            telemetryStream?.cancel()
            telemetryStream = null
            notificationJob?.cancel()
            mutableState.update {
                it.copy(
                    subscribed = emptySet(),
                    communicationStatus = "设备已断开，可返回列表重新连接",
                )
            }
            activeSession.disconnect()
        }
        mutableState.update {
            it.copy(
                status = connection.name,
                connected = connection in CONNECTED_STATES,
                protocolReady = connection == ConnectionState.READY,
                hasSession = session != null,
            )
        }
    }

    // ---- 协议调试命令 ----

    /** 在会话上执行协议命令并记录结果。 */
    fun command(block: suspend DeviceSession.() -> String) {
        val activeSession = session ?: return
        if (mutableState.value.busy || !mutableState.value.connected) {
            return
        }
        mutableState.update { it.copy(busy = true) }
        operation = viewModelScope.launch {
            try {
                log(activeSession.block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("操作失败: ${e.javaClass.simpleName}")
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    /** 缓存配置快照，日志只显示修订号和条目数。 */
    fun readConfig() = command {
        val config = getConfig()
        snapshot = config
        "配置: 修订号=${config.revision}，共 ${config.entries.size} 项"
    }

    /** 基于最新配置修订号写入单个配置项。 */
    fun writeConfig(key: String, value: String) = command {
        val base = snapshot ?: error("请先成功读取配置")
        try {
            val result = setConfig(
                SetConfigCommand(base.revision, listOf(ConfigEntry(key, value.toByteArray(), 1)))
            )
            snapshot = null
            "配置结果: $result；请重新读取配置"
        } catch (e: BleSdkError.DeviceRejected) {
            snapshot = null
            throw e
        }
    }

    /** 订阅遥测主题并启动数据流。 */
    fun subscribe(topic: String) {
        if (topic.isBlank()) {
            log("请输入遥测主题")
            return
        }
        if (telemetryStream?.isActive == true) {
            log("已有订阅，请先停止")
            return
        }
        command {
            startTelemetryStreams()
            val result = try {
                execute(SubscribeCommand(listOf(topic), 1000))
            } catch (e: Exception) {
                telemetryStream?.cancel()
                telemetryStream = null
                throw e
            }
            if (result.code != 0) {
                telemetryStream?.cancel()
                throw BleSdkError.DeviceRejected(result.code)
            }
            "订阅成功"
        }
    }

    /** 并发收集遥测与事件数据流。 */
    private fun DeviceSession.startTelemetryStreams() {
        telemetryStream = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            supervisorScope {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    collectSafely { telemetry.collect { log("遥测: #${it.sequence}") } }
                }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    collectSafely { events.collect { log("事件: ${it.type} #${it.eventId}") } }
                }
            }
        }
    }

    /** 取消订阅并停止遥测数据流。 */
    fun unsubscribe() = command {
        try {
            "取消订阅: code=${execute(SubscribeCommand(emptyList(), 0)).code}"
        } finally {
            telemetryStream?.cancel()
            telemetryStream = null
        }
    }

    /** 执行数据流收集并忽略非取消异常。 */
    private suspend fun collectSafely(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("数据流错误: ${e.javaClass.simpleName}")
        }
    }

    // ---- 原始 GATT 通信 ----

    /** 开启或关闭指定特征的通知订阅。 */
    fun toggleNotifications(characteristic: GattCharacteristicInfo) =
        communicationOperation { activeSession ->
            val enable = characteristic.key !in mutableState.value.subscribed
            activeSession.setNotifications(
                characteristic.serviceUuid,
                characteristic.uuid,
                enable,
            )
            mutableState.update {
                it.copy(
                    subscribed = if (enable) it.subscribed + characteristic.key
                    else it.subscribed - characteristic.key,
                    communicationStatus = if (enable) "通知已开启：${characteristic.uuid}" else "通知已关闭",
                )
            }
        }

    /** 编码并写入数据到指定特征。 */
    fun sendMessage(
        characteristic: GattCharacteristicInfo,
        input: String,
        hex: Boolean,
        withResponse: Boolean,
    ) = communicationOperation { activeSession ->
        val bytes = GattPayloadCodec.encode(input, hex, activeSession.maxWritePayloadSize)
        activeSession.writeCharacteristic(
            characteristic.serviceUuid,
            characteristic.uuid,
            bytes,
            withResponse,
        )
        recordMessage(
            direction = "TX",
            service = characteristic.serviceUuid,
            characteristic = characteristic.uuid,
            bytes = bytes,
        )
        mutableState.update {
            it.copy(communicationStatus = "已完成 GATT 写入 ${bytes.size} 字节；设备业务结果请查看通知")
        }
    }

    /** 在忙于连接时串行执行通信操作。 */
    private fun communicationOperation(block: suspend (DeviceSession) -> Unit) {
        val activeSession = session ?: return
        if (mutableState.value.busy || !mutableState.value.connected) {
            return
        }
        mutableState.update { it.copy(busy = true) }
        operation = viewModelScope.launch {
            try {
                block(activeSession)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(communicationStatus = "操作失败：${e.message ?: e.javaClass.simpleName}")
                }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    /** 追加一条 HEX 与文本收发记录。 */
    private fun recordMessage(
        direction: String,
        service: String,
        characteristic: String,
        bytes: ByteArray,
    ) {
        val message = CommunicationMessage(
            id = ++messageSequence,
            time = SimpleDateFormat(TIME_PATTERN, Locale.ROOT).format(Date()),
            direction = direction,
            characteristic = characteristic,
            hex = GattPayloadCodec.toHex(bytes),
            text = bytes.toString(Charsets.UTF_8),
            service = service,
        )
        mutableState.update {
            it.copy(messages = (it.messages + message).takeLast(MAX_MESSAGE_LINES))
        }
    }

    /** 清空该特征对应的收发记录。 */
    fun clearMessages(characteristic: GattCharacteristicInfo) {
        mutableState.update { state ->
            state.copy(
                messages = state.messages.filterNot {
                    it.service.equals(characteristic.serviceUuid, ignoreCase = true) &&
                        it.characteristic.equals(characteristic.uuid, ignoreCase = true)
                }
            )
        }
    }

    /** 关闭通信页并断开当前连接。 */
    fun closeCommunication() {
        mutableState.update { it.copy(showCommunication = false) }
        disconnect()
    }

    // ---- 断开与清理 ----

    /** 取消任务、断开设备并复位状态。 */
    fun disconnect() {
        operation?.cancel()
        stopScan()
        connectionWatcher?.cancel()
        telemetryStream?.cancel()
        notificationJob?.cancel()

        val previousSession = session
        session = null
        snapshot = null

        viewModelScope.launch {
            try {
                previousSession?.disconnect()
            } finally {
                mutableState.update {
                    it.copy(
                        connected = false,
                        protocolReady = false,
                        hasSession = false,
                        busy = false,
                        status = "已断开",
                        capabilities = "",
                        subscribed = emptySet(),
                        communicationStatus = "设备已断开，可返回列表重新连接",
                    )
                }
            }
        }
    }

    // ---- 固件检查 ----

    /** 读取所选固件的大小与摘要信息。 */
    fun inspectFirmware(resolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            try {
                val description = withContext(Dispatchers.IO) { describeFirmware(resolver, uri) }
                log("固件检查: $description；未配置信任根，未发送固件")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("固件读取失败: ${e.javaClass.simpleName}")
            }
        }
    }

    /** 读取固件大小与 SHA-256；只读取不发送。 */
    private fun describeFirmware(resolver: ContentResolver, uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                totalBytes += read
                require(totalBytes <= MAX_FIRMWARE_BYTES) { "固件超过16MB" }
                digest.update(buffer, 0, read)
            }
        } ?: error("无法打开固件")

        require(totalBytes > 0) { "固件为空" }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        return "$totalBytes 字节，SHA-256: $sha256"
    }

    /** 释放 ViewModel 时关闭 SDK。 */
    override fun onCleared() {
        sdk.shutdown()
        super.onCleared()
    }

    /** 收集由 SDK 托管通知的特征键集合。 */
    private fun managedSubscriptionKeys(activeSession: DeviceSession): Set<String> =
        activeSession.gattCharacteristics
            .filter { it.notificationManagedBySdk }
            .map { it.key }
            .toSet()

    private companion object {
        const val TIME_PATTERN = "HH:mm:ss"
        const val MAX_LOG_LINES = 200
        const val MAX_MESSAGE_LINES = 200
        const val BUFFER_SIZE = 8192
        const val MAX_FIRMWARE_BYTES = 16L * 1024 * 1024

        val CONNECTED_STATES = setOf(ConnectionState.CONNECTED, ConnectionState.READY)
        val DISCONNECTED_STATES = setOf(ConnectionState.DISCONNECTED, ConnectionState.FAILED)
    }
}
