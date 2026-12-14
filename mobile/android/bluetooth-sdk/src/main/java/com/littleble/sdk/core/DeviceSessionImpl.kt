package com.littleble.sdk.core

import android.annotation.SuppressLint

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.os.Build
import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.CommandResult
import com.littleble.sdk.api.ConfigResult
import com.littleble.sdk.api.ConfigSnapshot
import com.littleble.sdk.api.ConnectionState
import com.littleble.sdk.api.DeviceCapabilities
import com.littleble.sdk.api.DeviceCommand
import com.littleble.sdk.api.DeviceEvent
import com.littleble.sdk.api.DeviceSession
import com.littleble.sdk.api.DeviceStatus
import com.littleble.sdk.api.DeviceTelemetry
import com.littleble.sdk.api.DeviceUuids
import com.littleble.sdk.api.DiagnosticRead
import com.littleble.sdk.api.ExecAction
import com.littleble.sdk.api.FirmwareManifest
import com.littleble.sdk.api.FirmwareValidator
import com.littleble.sdk.api.GattCharacteristicInfo
import com.littleble.sdk.api.GattNotification
import com.littleble.sdk.api.MessageTypes
import com.littleble.sdk.api.OtaProgress
import com.littleble.sdk.api.OtaResult
import com.littleble.sdk.api.SetConfigCommand
import com.littleble.sdk.api.SubscribeCommand
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.protocol.CommonProto
import com.littleble.sdk.protocol.DecodedEnvelope
import com.littleble.sdk.protocol.FrameDecoder
import com.littleble.sdk.protocol.FrameEncoder
import com.littleble.sdk.protocol.FragmentAssembler
import com.littleble.sdk.protocol.OtaProto
import com.littleble.sdk.protocol.ProtoMapper
import com.littleble.sdk.transport.GattCallbackAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * LittleBle 会话实现。
 *
 * 职责：
 * - 维护当前 GATT 连接（[ConnInfo]）与连接状态机；
 * - 接收协议通知，组装分片并分发到响应/遥测/事件流；
 * - 断连后按 [BleSdkConfig.reconnectPolicy] 自动重连并重新握手；
 * - 串行化协议命令与原始 GATT 操作。
 * @author jokerLuo
 */
internal class DeviceSessionImpl(
    initialInfo: ConnInfo,
    private val protoMapper: ProtoMapper,
    private val config: BleSdkConfig,
) : DeviceSession {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val state = MutableStateFlow(ConnectionState.NEGOTIATING)
    private val telemetryFlow = MutableSharedFlow<DeviceTelemetry>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val eventFlow = MutableSharedFlow<DeviceEvent>(extraBufferCapacity = 64)
    private val rawNotifications = MutableSharedFlow<GattNotification>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private var receiver: Job? = null
    private var monitor: Job? = null
    private var reconnect: (suspend () -> ConnInfo)? = null

    @Volatile
    private var current: ConnInfo? = initialInfo

    @Volatile
    private var closed = false

    @Volatile
    private var initialized = false

    private var negotiatedCapabilities: DeviceCapabilities? = null

    private val commandMutex = Mutex()
    private val requests = ConcurrentHashMap<Int, CompletableDeferred<CommandResult>>()
    private val requestIds = AtomicInteger()

    // ---- DeviceSession：状态与数据流 ----

    override val connectionState: StateFlow<ConnectionState> = state

    override val telemetry: Flow<DeviceTelemetry> = telemetryFlow

    override val events: Flow<DeviceEvent> = eventFlow

    override val notifications: Flow<GattNotification> = rawNotifications

    override val capabilities: DeviceCapabilities?
        get() = negotiatedCapabilities

    override val maxWritePayloadSize: Int
        get() = minOf(MAX_WRITE_PAYLOAD, (current?.mtu ?: DEFAULT_MTU) - ATT_HEADER_SIZE)

    override val gattServices: List<String>
        get() = current?.gatt?.services?.map { it.uuid.toString() } ?: emptyList()

    override val gattCharacteristics: List<GattCharacteristicInfo>
        get() {
            val info = current ?: return emptyList()
            val managedUuids = protocolCharacteristicUuids(info)
            return info.gatt.services.flatMap { service ->
                val isProtocolService = info.supportsLittleBle && service.uuid == MAIN_SERVICE_UUID
                service.characteristics.map { characteristic ->
                    GattCharacteristicInfo(
                        serviceUuid = service.uuid.toString(),
                        uuid = characteristic.uuid.toString(),
                        properties = characteristic.properties,
                        notificationManagedBySdk = isProtocolService && characteristic.uuid in managedUuids,
                        allowsRawWrite = !isProtocolService,
                        descriptorUuids = characteristic.descriptors.map { it.uuid.toString() },
                    )
                }
            }
        }

    init {
        // 所有属性初始化完成后再启动通知接收，避免构造函数期间使用未初始化字段。
        bindConnection(initialInfo)
    }

    // ---- 连接与重连 ----

    /** 注册断连后使用的重连实现。 */
    internal fun attachReconnect(block: suspend () -> ConnInfo) {
        reconnect = block
    }

    /**
     * 绑定一条 GATT 连接：先订阅通知，再按需监听断连。
     *
     * [monitorConnection] 为 false 时只安装通知接收（重连握手阶段使用），
     * 旧连接的监听器会继续工作到新连接就绪。
     */
    private fun bindConnection(info: ConnInfo, monitorConnection: Boolean = true) {
        SdkLogger.d(
            TAG,
            "bind connection: littleBle=${info.supportsLittleBle}, monitor=$monitorConnection",
        )
        receiver?.cancel()
        receiver = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val assemblers = mutableMapOf<UUID, FragmentAssembler>()
            info.adapter.characteristicChanged.collect { changed ->
                handleNotification(info, changed, assemblers)
            }
        }
        if (!monitorConnection) {
            return
        }
        monitor?.cancel()
        monitor = scope.launch { monitorConnection(info) }
    }

    /** 处理一条 GATT 通知并分发到对应数据流。 */
    private fun handleNotification(
        info: ConnInfo,
        changed: GattCallbackAdapter.CharChanged,
        assemblers: MutableMap<UUID, FragmentAssembler>,
    ) {
        val managed = isManagedBySdk(info, changed.characteristic)
        SdkLogger.v(
            TAG,
            "notification handled: characteristic=${changed.characteristic.uuid}, " +
                "bytes=${changed.value.size}, managed=$managed",
        )
        rawNotifications.tryEmit(
            GattNotification(
                serviceUuid = changed.characteristic.service.uuid.toString(),
                characteristicUuid = changed.characteristic.uuid.toString(),
                value = changed.value.copyOf(),
            )
        )
        // 普通外设通知不是 LittleBle 协议帧，只做原始转发。
        if (!managed) {
            return
        }

        try {
            val assembler = assemblers.getOrPut(changed.characteristic.uuid) {
                FragmentAssembler(MAX_ASSEMBLED_MESSAGE)
            }
            val message = assembler.accept(FrameDecoder().decodeFragment(changed.value)) ?: return
            val envelope = protoMapper.fromEnvelope(message)
            if (envelope.protocolMajor != PROTOCOL_MAJOR) {
                throw BleSdkError.ProtocolMismatch
            }
            when (envelope.type) {
                CommonProto.MessageType.RESPONSE -> handleResponse(envelope)
                CommonProto.MessageType.TELEMETRY -> {
                    val telemetry = protoMapper.toTelemetry(envelope.payload)
                    SdkLogger.v(
                        TAG,
                        "telemetry: seq=${telemetry.sequence}, " +
                            "bytes=${telemetry.sample.size}",
                    )
                    telemetryFlow.tryEmit(telemetry)
                }
                CommonProto.MessageType.EVENT -> {
                    val event = protoMapper.toEvent(envelope.payload)
                    SdkLogger.v(
                        TAG,
                        "event: type=${event.type}, id=${event.eventId}, " +
                            "bytes=${event.payload.size}",
                    )
                    if (!eventFlow.tryEmit(event)) {
                        SdkLogger.w(TAG, "event buffer full; closing session")
                        failSession()
                    }
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SdkLogger.e(TAG, "notification decode failed: ${e.javaClass.simpleName}")
            failPendingRequests { BleSdkError.InvalidData(e.message ?: "invalid notification") }
            failSession()
        }
    }

    /** 将响应分片匹配到等待中的请求。 */
    private fun handleResponse(envelope: DecodedEnvelope) {
        val response = CommonProto.Response.parseFrom(envelope.payload)
        if (response.requestId != envelope.requestId) {
            throw BleSdkError.ProtocolMismatch
        }
        SdkLogger.v(TAG, "response: id=${response.requestId}, code=${response.code.number}")
        requests[envelope.requestId]?.complete(protoMapper.toCommandResult(envelope.payload))
    }

    /** 监听当前连接的断连事件，并按配置执行重连。 */
    private suspend fun monitorConnection(info: ConnInfo) {
        info.adapter.connectionState.receiveAsFlow()
            .first { it.newState == BluetoothProfile.STATE_DISCONNECTED }

        SdkLogger.d(TAG, "disconnect observed")
        info.lost.complete(Unit)
        SdkLogger.w(TAG, "connection lost")
        failPendingRequests { BleSdkError.ConnectionLost }
        releaseConnection(info)
        current = null
        negotiatedCapabilities = null

        if (closed || !initialized || config.reconnectPolicy is ReconnectPolicy.Disabled) {
            SdkLogger.d(TAG, "reconnect disabled; marking disconnected")
            transitionTo(ConnectionState.DISCONNECTED)
            return
        }

        SdkLogger.i(TAG, "reconnecting")
        transitionTo(ConnectionState.RECONNECTING)
        var attempt = 0
        while (currentCoroutineContext().isActive && !closed) {
            val policy = config.reconnectPolicy
            if (policy is ReconnectPolicy.Custom && attempt >= policy.maxAttempts) {
                break
            }
            val delayMs = policy.nextDelayMs(attempt)
            attempt += 1
            SdkLogger.d(TAG, "reconnect attempt $attempt in ${delayMs}ms")
            delay(delayMs)

            var candidate: ConnInfo? = null
            try {
                candidate = reconnect?.invoke() ?: break
                current = candidate
                // 握手完成前保留旧监听器，新连接就绪后再整体切换。
                receiver?.cancel()
                bindConnection(candidate, monitorConnection = false)
                initialize()
                SdkLogger.i(TAG, "reconnected")
                bindConnection(candidate)
                return
            } catch (e: CancellationException) {
                candidate?.let(::releaseConnection)
                throw e
            } catch (e: Exception) {
                SdkLogger.w(
                    TAG,
                    "reconnect attempt $attempt failed: ${e.javaClass.simpleName}",
                )
                candidate?.let(::releaseConnection)
                current = null
                if (e is BleSdkError.PermissionDenied || e is SecurityException) {
                    // 需要宿主重新授权，持续重连无法自行恢复。
                    failSession()
                    return
                }
            }
        }
        SdkLogger.e(TAG, "reconnect failed: attempts=$attempt")
        transitionTo(ConnectionState.FAILED)
    }

    /** 完成与设备的会话握手：GET_CAPABILITIES -> READY；普通 BLE 设备直接 CONNECTED。 */
    suspend fun initialize() {
        val info = current ?: throw BleSdkError.ConnectionLost
        if (closed || info.lost.isCompleted) {
            throw BleSdkError.ConnectionLost
        }
        SdkLogger.d(TAG, "initialize: littleBle=${info.supportsLittleBle}")
        if (!info.supportsLittleBle) {
            initialized = true
            transitionTo(ConnectionState.CONNECTED)
            SdkLogger.i(TAG, "ready: GATT only")
            return
        }

        val response = sendCommand(CommonProto.MessageType.GET_CAPABILITIES, byteArrayOf())
        SdkLogger.d(
            TAG,
            "capabilities: code=${response.code}, bytes=${response.result?.size ?: 0}",
        )
        if (response.code != 0) {
            throw BleSdkError.DeviceRejected(response.code)
        }
        val negotiated = protoMapper.toCapabilities(
            response.result ?: throw BleSdkError.ProtocolMismatch
        )
        if (negotiated.protocolMajor != PROTOCOL_MAJOR || negotiated.maxMessageSize <= 0) {
            throw BleSdkError.ProtocolMismatch
        }
        // 握手期间连接可能已被替换或断开。
        if (closed || current !== info || info.lost.isCompleted) {
            throw BleSdkError.ConnectionLost
        }

        negotiatedCapabilities = negotiated
        initialized = true
        transitionTo(ConnectionState.READY)
        SdkLogger.i(
            TAG,
            "ready: protocol=${negotiated.protocolMajor}.${negotiated.protocolMinor}, " +
                "maxMessage=${negotiated.maxMessageSize}",
        )
    }

    // ---- 协议命令 ----

    /** 读取并映射设备状态。 */
    override suspend fun getStatus(): DeviceStatus {
        SdkLogger.d(TAG, "getStatus requested")
        return protoMapper.toDeviceStatus(read(MessageTypes.GET_STATUS))
    }

    /** 读取并映射设备配置快照。 */
    override suspend fun getConfig(): ConfigSnapshot {
        SdkLogger.d(TAG, "getConfig requested")
        return protoMapper.toConfigSnapshot(read(MessageTypes.GET_CONFIG))
    }

    /** 发送读取类命令并返回其响应负载。 */
    private suspend fun read(type: Int): ByteArray {
        SdkLogger.d(TAG, "read requested: type=$type")
        val result = sendCommand(type, byteArrayOf())
        if (result.code != 0) {
            throw BleSdkError.DeviceRejected(result.code)
        }
        SdkLogger.v(
            TAG,
            "read done: type=$type, bytes=${result.result?.size ?: 0}",
        )
        return result.result ?: throw BleSdkError.InvalidData("missing response payload")
    }

    /** 写入设备配置，当前安全会话未配置时直接拒绝。 */
    override suspend fun setConfig(command: SetConfigCommand): ConfigResult {
        SdkLogger.w(TAG, "setConfig blocked: authentication/session not configured")
        throw BleSdkError.Unsupported("身份验证与安全会话尚未配置，禁止写配置")
    }

    /** 按命令类型分发到对应协议消息。 */
    override suspend fun execute(command: DeviceCommand): CommandResult {
        SdkLogger.d(TAG, "execute: command=${command.javaClass.simpleName}")
        return when (command) {
            is ExecAction -> throw BleSdkError.Unsupported("身份验证与安全会话尚未配置，禁止执行动作")
            is SubscribeCommand -> sendCommand(MessageTypes.SUBSCRIBE, protoMapper.toCommandPayload(command))
            is DiagnosticRead -> sendCommand(MessageTypes.DIAGNOSTIC_READ, protoMapper.toCommandPayload(command))
        }
    }

    /** 校验固件后发起升级，当前未配置信任根时拒绝。 */
    override suspend fun startOta(manifest: FirmwareManifest, firmware: ByteArray): OtaResult {
        SdkLogger.d(
            TAG,
            "startOta: bytes=${firmware.size}",
        )
        FirmwareValidator.validate(manifest, firmware)
        SdkLogger.w(TAG, "startOta blocked: trust root/session not configured")
        throw BleSdkError.Unsupported("签名信任根与安全会话尚未配置，禁止升级")
    }

    /** 查询设备端升级进度。 */
    override suspend fun queryOta(): OtaProgress {
        SdkLogger.d(TAG, "queryOta requested")
        val progress = OtaProto.OtaProgress.parseFrom(read(MessageTypes.OTA_QUERY))
        SdkLogger.d(
            TAG,
            "queryOta result: state=${progress.state.name}, " +
                "offset=${progress.receivedOffset}, total=${progress.totalSize}",
        )
        return OtaProgress(
            sessionId = progress.sessionId.toByteArray(),
            receivedOffset = progress.receivedOffset,
            totalSize = progress.totalSize,
            state = progress.state.name,
        )
    }

    /** 按协议编号发送命令并返回结果。 */
    override suspend fun sendCommand(type: Int, payload: ByteArray): CommandResult {
        SdkLogger.d(TAG, "sendCommand: type=$type, payloadBytes=${payload.size}")
        val messageType = CommonProto.MessageType.forNumber(type)
            ?: throw BleSdkError.ProtocolMismatch
        return sendCommand(messageType, payload)
    }

    /** 编码分片发送命令并等待对应响应。 */
    internal suspend fun sendCommand(
        type: CommonProto.MessageType,
        payload: ByteArray,
    ): CommandResult = commandMutex.withLock {
        if (type !in COMMANDS_ALLOWED_WITHOUT_AUTH) {
            throw BleSdkError.Unsupported("此命令需要经过验证的安全会话")
        }
        val info = current ?: throw BleSdkError.ConnectionLost
        if (closed) {
            throw BleSdkError.ConnectionLost
        }
        val commandCharacteristic = info.commandChar
            ?: throw BleSdkError.Unsupported("此设备仅建立 GATT 连接，不支持 LittleBle 命令")

        val requestId = requestIds.incrementAndGet()
        val pending = CompletableDeferred<CommandResult>()
        // 先登记再写入：响应可能在第一次 write 后立刻到达。
        requests[requestId] = pending
        SdkLogger.d(TAG, "command: type=$type, id=$requestId, payloadBytes=${payload.size}")
        try {
            val response = withTimeoutOrNull(config.commandTimeoutMs) {
                val envelope = protoMapper.toEnvelope(type, requestId, payload)
                negotiatedCapabilities?.let {
                    if (envelope.size > it.maxMessageSize) {
                        throw BleSdkError.InvalidData("message exceeds device limit")
                    }
                }
                for (fragment in FrameEncoder().encode(envelope, info.mtu, requestId)) {
                    writeCommandFragment(info, commandCharacteristic, fragment)
                }
                select {
                    pending.onAwait { it }
                    info.lost.onAwait { throw BleSdkError.ConnectionLost }
                }
            }
            if (response != null) {
                SdkLogger.d(TAG, "command done: type=$type, id=$requestId, code=${response.code}")
                return@withLock response
            }
            SdkLogger.w(
                TAG,
                "command timeout: type=$type, id=$requestId, after ${config.commandTimeoutMs}ms",
            )
            if (current === info && state.value != ConnectionState.RECONNECTING) {
                close()
            }
            throw BleSdkError.OperationTimeout
        } catch (e: SecurityException) {
            SdkLogger.e(TAG, "command permission denied: type=$type, id=$requestId")
            close()
            throw BleSdkError.PermissionDenied(operation = "command")
        } catch (e: CancellationException) {
            SdkLogger.d(TAG, "command cancelled: type=$type, id=$requestId")
            close()
            throw e
        } finally {
            requests.remove(requestId)
        }
    }

    /** 写入一个命令分片，并等待该特征值的写回调。 */
    // sendCommand 统一捕获权限撤回、关闭连接并返回 PermissionDenied。
    @SuppressLint("MissingPermission")
    private suspend fun writeCommandFragment(
        info: ConnInfo,
        characteristic: BluetoothGattCharacteristic,
        fragment: ByteArray,
    ) {
        SdkLogger.v(
            TAG,
            "write fragment: characteristic=${characteristic.uuid}, bytes=${fragment.size}",
        )
        val accepted = if (Build.VERSION.SDK_INT >= 33) {
            ConnectionPolicy.isWriteAccepted(
                info.gatt.writeCharacteristic(characteristic, fragment, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            )
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            characteristic.value = fragment
            info.gatt.writeCharacteristic(characteristic)
        }
        if (!accepted) {
            throw BleSdkError.PlatformError(-1, "write rejected")
        }

        val writeResult = coroutineScope {
            val callback = async {
                info.adapter.characteristicWrite.receiveAsFlow()
                    .first { it.characteristic.uuid == characteristic.uuid }
            }
            try {
                select {
                    callback.onAwait { it }
                    info.lost.onAwait { throw BleSdkError.ConnectionLost }
                }
            } finally {
                callback.cancel()
            }
        }
        SdkLogger.v(TAG, "write fragment done: status=${writeResult.status}")
        if (writeResult.status != BluetoothGatt.GATT_SUCCESS) {
            throw BleSdkError.PlatformError(writeResult.status, "write failed")
        }
    }

    // ---- 原始 GATT 操作（非 LittleBle 协议） ----

    /** 在可用连接上串行执行 GATT 操作。 */
    private suspend fun withGattAccess(block: suspend (ConnInfo) -> Unit) = commandMutex.withLock {
        val info = current ?: throw BleSdkError.ConnectionLost
        val usableState = state.value == ConnectionState.CONNECTED || state.value == ConnectionState.READY
        if (closed || info.lost.isCompleted || !usableState) {
            throw BleSdkError.ConnectionLost
        }
        try {
            block(info)
        } catch (e: SecurityException) {
            close()
            throw BleSdkError.PermissionDenied(operation = "GATT")
        } catch (e: CancellationException) {
            close()
            throw e
        }
    }

    /** 开关指定特征值的通知并等待 CCCD 回调。 */
    // withGattAccess 统一捕获权限撤回、关闭连接并返回 PermissionDenied。
    @SuppressLint("MissingPermission")
    override suspend fun setNotifications(
        serviceUuid: String,
        characteristicUuid: String,
        enabled: Boolean,
    ) = withGattAccess { info ->
        val characteristic = resolveCharacteristic(info, serviceUuid, characteristicUuid)
        SdkLogger.d(TAG, "notifications: $serviceUuid/$characteristicUuid enabled=$enabled")

        if (isManagedBySdk(info, characteristic)) {
            if (!enabled) {
                throw BleSdkError.Unsupported("协议通知由 SDK 管理，不能关闭")
            }
            return@withGattAccess
        }

        val subscriptionKey = characteristicKey(characteristic)
        val wasEnabled = subscriptionKey in info.rawSubscriptions
        val descriptorValue = if (enabled) {
            ConnectionPolicy.cccdValue(characteristic.properties)
        } else {
            BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
        }
        val descriptor = characteristic.getDescriptor(UUID.fromString(CCCD_UUID))
            ?: throw BleSdkError.InvalidData("缺少 CCCD")

        if (!info.gatt.setCharacteristicNotification(characteristic, enabled)) {
            throw BleSdkError.PlatformError(-1, "setCharacteristicNotification failed")
        }
        val accepted = if (Build.VERSION.SDK_INT >= 33) {
            ConnectionPolicy.isWriteAccepted(info.gatt.writeDescriptor(descriptor, descriptorValue))
        } else {
            descriptor.value = descriptorValue
            info.gatt.writeDescriptor(descriptor)
        }
        if (!accepted) {
            info.gatt.setCharacteristicNotification(characteristic, wasEnabled)
            throw BleSdkError.PlatformError(-1, "CCCD write rejected")
        }
        SdkLogger.v(
            TAG,
            "cccd write requested: characteristic=${characteristic.uuid}, enabled=$enabled",
        )

        val result = awaitGatt(
            config.commandTimeoutMs,
            info.lost,
            { BleSdkError.ConnectionLost },
        ) {
            info.adapter.descriptorWrite.receiveAsFlow().first {
                it.gatt === info.gatt &&
                    it.descriptor.characteristic.uuid == characteristic.uuid &&
                    it.descriptor.characteristic.service.uuid == characteristic.service.uuid
            }
        } ?: run {
            close()
            throw BleSdkError.OperationTimeout
        }

        if (result.status != BluetoothGatt.GATT_SUCCESS) {
            info.gatt.setCharacteristicNotification(characteristic, wasEnabled)
            throw BleSdkError.PlatformError(result.status, "CCCD write failed")
        }
        SdkLogger.v(
            TAG,
            "cccd write done: characteristic=${characteristic.uuid}, status=${result.status}",
        )
        if (enabled) {
            info.rawSubscriptions.add(subscriptionKey)
        } else {
            info.rawSubscriptions.remove(subscriptionKey)
        }
        SdkLogger.d(TAG, "subscription: key=$subscriptionKey, enabled=$enabled")
    }

    /** 执行一次原始 GATT 写入。 */
    // withGattAccess 统一捕获权限撤回、关闭连接并返回 PermissionDenied。
    @SuppressLint("MissingPermission")
    override suspend fun writeCharacteristic(
        serviceUuid: String,
        characteristicUuid: String,
        value: ByteArray,
        withResponse: Boolean,
    ) = withGattAccess { info ->
        val characteristic = resolveCharacteristic(info, serviceUuid, characteristicUuid)
        SdkLogger.d(
            TAG,
            "raw write: $serviceUuid/$characteristicUuid bytes=${value.size}, withResponse=$withResponse",
        )
        val maxBytes = maxRawWriteSize(info)
        require(value.isNotEmpty() && value.size <= maxBytes) {
            "单次写入需为 1..$maxBytes 字节，不自动拆分设备业务协议"
        }
        if (info.supportsLittleBle && characteristic.service.uuid == MAIN_SERVICE_UUID) {
            throw BleSdkError.Unsupported("LittleBle 专用服务请通过协议命令发送，不能使用原始写入绕过协议")
        }

        val requiredProperty = if (withResponse) {
            BluetoothGattCharacteristic.PROPERTY_WRITE
        } else {
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        }
        require(characteristic.properties and requiredProperty != 0) { "所选特征不支持该写入模式" }

        val writeType = if (withResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val accepted = if (Build.VERSION.SDK_INT >= 33) {
            ConnectionPolicy.isWriteAccepted(info.gatt.writeCharacteristic(characteristic, value.copyOf(), writeType))
        } else {
            characteristic.writeType = writeType
            characteristic.value = value.copyOf()
            info.gatt.writeCharacteristic(characteristic)
        }
        if (!accepted) {
            throw BleSdkError.PlatformError(-1, "GATT write rejected")
        }

        val result = awaitGatt(
            config.commandTimeoutMs,
            info.lost,
            { BleSdkError.ConnectionLost },
        ) {
            info.adapter.characteristicWrite.receiveAsFlow().first {
                it.gatt === info.gatt &&
                    it.characteristic.uuid == characteristic.uuid &&
                    it.characteristic.service.uuid == characteristic.service.uuid
            }
        } ?: run {
            close()
            throw BleSdkError.OperationTimeout
        }
        if (result.status != BluetoothGatt.GATT_SUCCESS) {
            throw BleSdkError.PlatformError(result.status, "GATT write failed")
        }
        SdkLogger.v(
            TAG,
            "write done: characteristic=$characteristicUuid, status=${result.status}",
        )
    }

    // ---- 关闭 ----

    /** 主动断开连接。 */
    override suspend fun disconnect() {
        close()
    }

    /** 关闭会话并释放所有资源。 */
    internal fun close() {
        if (closed) {
            return
        }
        closed = true
        SdkLogger.i(TAG, "close: state=${connectionState.value}")
        transitionTo(ConnectionState.DISCONNECTING)
        failPendingRequests { BleSdkError.ConnectionLost }
        current?.lost?.complete(Unit)
        current?.let(::releaseConnection)
        current = null
        scope.cancel()
        transitionTo(ConnectionState.DISCONNECTED)
        SdkLogger.d(TAG, "closed")
    }

    // ---- 内部辅助 ----

    /** 列出由 SDK 托管的协议特征值。 */
    private fun protocolCharacteristicUuids(info: ConnInfo): List<UUID> =
        listOfNotNull(info.responseChar, info.eventChar, info.telemetryChar).map { it.uuid }

    /** 判断特征值的通知是否由 SDK 管理。 */
    private fun isManagedBySdk(info: ConnInfo, characteristic: BluetoothGattCharacteristic): Boolean =
        info.supportsLittleBle &&
            characteristic.service.uuid == MAIN_SERVICE_UUID &&
            characteristic.uuid in protocolCharacteristicUuids(info)

    /** 按 UUID 查找特征值，找不到时报错。 */
    private fun resolveCharacteristic(
        info: ConnInfo,
        serviceUuid: String,
        characteristicUuid: String,
    ): BluetoothGattCharacteristic =
        info.gatt.getService(UUID.fromString(serviceUuid))
            ?.getCharacteristic(UUID.fromString(characteristicUuid))
            ?: throw BleSdkError.ServiceNotFound

    /** 生成特征值的“服务/特征”唯一键。 */
    private fun characteristicKey(characteristic: BluetoothGattCharacteristic): String =
        "${characteristic.service.uuid}/${characteristic.uuid}"

    /** 计算单次原始写入的最大字节数。 */
    private fun maxRawWriteSize(info: ConnInfo): Int =
        minOf(MAX_WRITE_PAYLOAD, info.mtu - ATT_HEADER_SIZE)

    /** 让所有等待中的请求以指定错误结束。 */
    private fun failPendingRequests(error: () -> Throwable) {
        if (requests.isNotEmpty()) {
            SdkLogger.v(TAG, "fail pending requests: count=${requests.size}")
        }
        requests.values.forEach { it.completeExceptionally(error()) }
    }

    /** 关闭会话并标记为失败。 */
    private fun failSession() {
        close()
        transitionTo(ConnectionState.FAILED)
    }

    /** 更新连接状态并记录状态迁移。 */
    private fun transitionTo(next: ConnectionState) {
        val previous = state.value
        if (previous == next) {
            return
        }
        state.value = next
        SdkLogger.d(TAG, "state: $previous -> $next")
    }

    /** 断开并关闭底层 GATT 连接。 */
    private fun releaseConnection(info: ConnInfo) {
        closeGatt(info.gatt)
    }

    private companion object {
        const val TAG = "LittleBle.Session"
        const val PROTOCOL_MAJOR = 1
        const val DEFAULT_MTU = 23
        const val ATT_HEADER_SIZE = 3
        const val MAX_WRITE_PAYLOAD = 512
        const val MAX_ASSEMBLED_MESSAGE = 65536

        val MAIN_SERVICE_UUID: UUID = UUID.fromString(DeviceUuids.MAIN_SERVICE)

        /** 未建立安全会话前允许发送的命令；其余命令必须认证后使用。 */
        val COMMANDS_ALLOWED_WITHOUT_AUTH: Set<CommonProto.MessageType> = setOf(
            CommonProto.MessageType.GET_CAPABILITIES,
            CommonProto.MessageType.GET_DEVICE_INFO,
            CommonProto.MessageType.GET_STATUS,
            CommonProto.MessageType.GET_CONFIG,
            CommonProto.MessageType.SUBSCRIBE,
            CommonProto.MessageType.DIAGNOSTIC_READ,
            CommonProto.MessageType.OTA_QUERY,
        )
    }
}
