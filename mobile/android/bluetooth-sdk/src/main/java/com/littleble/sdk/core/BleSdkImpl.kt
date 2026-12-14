package com.littleble.sdk.core

import android.content.Context
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleSdk
import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.ConnectionStage
import com.littleble.sdk.api.ConnectionState
import com.littleble.sdk.api.Device
import com.littleble.sdk.api.DeviceSession
import com.littleble.sdk.api.ScanFilter
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.transport.AndroidBleClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * [BleSdk] 默认实现：持有扫描器、连接管理器与会话表。
 * @author jokerLuo
 */
internal class BleSdkImpl(
    context: Context,
    private val config: BleSdkConfig,
) : BleSdk {

    private val client = AndroidBleClient(context)
    private val scanner = ScanManager(client, config)
    private val connections = ConnectionManager(client, config)
    private val sessions = ConcurrentHashMap<String, DeviceSessionImpl>()
    private val runningJobs = ConcurrentHashMap.newKeySet<Job>()
    private val connectMutex = Mutex()

    @Volatile
    private var closed = false

    init {
        SdkLogger.configure(config.logEnabled, config.logLevel)
        SdkLogger.i(
            TAG,
            "SDK initialized: maxConnections=${config.maxConnections}, logLevel=${config.logLevel}",
        )
    }

    /** 返回是否支持 BLE。 */
    override fun isBleSupported(): Boolean {
        val supported = client.isBluetoothAvailable()
        SdkLogger.v(TAG, "isBleSupported=$supported")
        return supported
    }

    /** 返回指定操作的系统前置条件。 */
    override fun checkAvailability(operation: BleOperation): BleAvailability {
        val availability = client.checkAvailability(operation)
        SdkLogger.v(TAG, "availability: operation=${operation.name}, result=$availability")
        return availability
    }

    /** 扫描 BLE 设备并返回发现流。 */
    override fun scan(filter: ScanFilter): Flow<Device> = flow {
        SdkLogger.i(
            TAG,
            "scan requested: service=${filter.serviceUuid}, nameFilter=${filter.namePrefix != null}, manufacturer=${filter.manufacturerId}",
        )
        try {
            tracked {
                scanner.scan(filter).collect { device -> emit(device) }
            }
        } finally {
            SdkLogger.d(TAG, "scan collection ended")
        }
    }

    /** 连接指定设备并返回会话。 */
    override suspend fun connect(deviceId: String): Result<DeviceSession> =
        connect(deviceId) { }

    /** 连接设备并在各阶段回调进度。 */
    override suspend fun connect(
        deviceId: String,
        onProgress: (ConnectionStage) -> Unit,
    ): Result<DeviceSession> = tracked {
        SdkLogger.i(TAG, "connect requested")
        connectMutex.withLock {
            removeTerminatedSessions()
            sessions[deviceId]?.let {
                SdkLogger.d(TAG, "reuse session")
                return@withLock Result.success(it)
            }
            if (sessions.size >= config.maxConnections) {
                SdkLogger.w(
                    TAG,
                    "connect rejected: max connections (${config.maxConnections})",
                )
                return@withLock Result.failure(BleSdkError.Unsupported("连接数达到上限"))
            }

            val result = connections.connect(deviceId, onProgress)
            result.getOrNull()?.let { created ->
                if (closed) created.close() else sessions[deviceId] = created
            }
            result.onSuccess {
                SdkLogger.i(TAG, "connect success")
            }.onFailure {
                SdkLogger.e(
                    TAG,
                    "connect failed: ${it.javaClass.simpleName}",
                )
            }
            result
        }
    }

    /** 释放 SDK 全局资源并关闭所有会话。 */
    override fun shutdown() {
        SdkLogger.i(TAG, "shutdown: sessions=${sessions.size}, jobs=${runningJobs.size}")
        closed = true
        runningJobs.forEach { it.cancel() }
        sessions.values.forEach { it.close() }
        sessions.clear()
        SdkLogger.i(TAG, "shutdown complete")
    }

    /**
     * 跟踪对外 API 的协程，[shutdown] 时统一取消。
     */
    private suspend fun <T> tracked(block: suspend () -> T): T = coroutineScope {
        check(!closed) { "SDK already shut down" }
        val job = currentCoroutineContext().job
        runningJobs.add(job)
        try {
            check(!closed)
            block()
        } finally {
            runningJobs.remove(job)
        }
    }

    /** 清理已进入终态的会话记录。 */
    private fun removeTerminatedSessions() {
        sessions.entries.removeAll { it.value.connectionState.value in TERMINAL_STATES }
    }

    private companion object {
        const val TAG = "LittleBle.Sdk"
        val TERMINAL_STATES = setOf(ConnectionState.DISCONNECTED, ConnectionState.FAILED)
    }
}
