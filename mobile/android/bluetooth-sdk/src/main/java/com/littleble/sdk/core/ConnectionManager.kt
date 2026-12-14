package com.littleble.sdk.core

import android.annotation.SuppressLint

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.os.Build
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.ConnectionStage
import com.littleble.sdk.api.DeviceUuids
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.protocol.ProtoMapper
import com.littleble.sdk.transport.AndroidBleClient
import com.littleble.sdk.transport.GattCallbackAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.UUID

/**
 * 建立并初始化一条 GATT 连接。
 *
 * 连接流程：GATT connect -> 服务发现 -> 校验协议特征值 -> MTU 协商 -> 订阅通知；
 * 随后由 [DeviceSessionImpl.initialize] 完成 LittleBle 能力握手。
 * @author jokerLuo
 */
internal class ConnectionManager(
    private val bleClient: AndroidBleClient,
    private val config: BleSdkConfig,
) {

    /** MTU 协商超时：关闭当前 GATT，改用默认 MTU 重新建连。 */
    private class MtuTimeoutException : Exception()

    /** 建立连接并完成会话握手。 */
    suspend fun connect(
        deviceId: String,
        onProgress: (ConnectionStage) -> Unit = {},
    ): Result<DeviceSessionImpl> {
        var ownedConnection: ConnInfo? = null
        var session: DeviceSessionImpl? = null
        SdkLogger.d(LOG_TAG, "connect")
        return try {
            val info = establish(deviceId, onProgress = onProgress)
            ownedConnection = info
            val created = DeviceSessionImpl(
                initialInfo = info,
                protoMapper = ProtoMapper(),
                config = config,
            )
            // 会话创建后立即接管连接所有权：此后失败由 session.close() 释放 GATT。
            session = created
            created.attachReconnect { establish(deviceId) }

            try {
                if (info.supportsLittleBle) {
                    onProgress(ConnectionStage.CAPABILITIES)
                }
                created.initialize()
                SdkLogger.i(
                    LOG_TAG,
                    "session ready: mtu=${info.mtu}, littleBle=${info.supportsLittleBle}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: BleSdkError.PermissionDenied) {
                // 保留宿主用于申请权限的错误类型，不包装成能力协商失败。
                throw e
            } catch (e: Exception) {
                throw BleSdkError.ConnectionFailure(
                    stage = ConnectionStage.CAPABILITIES,
                    status = when (e) {
                        is BleSdkError.DeviceRejected -> e.code
                        is BleSdkError.PlatformError -> e.code
                        is BleSdkError.ConnectionFailure -> e.status
                        else -> null
                    },
                    cause = e,
                )
            }
            Result.success(created)
        } catch (e: CancellationException) {
            session?.close()
            throw e
        } catch (e: SecurityException) {
            session?.close()
            Result.failure(BleSdkError.PermissionDenied(operation = "connect"))
        } catch (e: Exception) {
            session?.close()
            Result.failure(e)
        } finally {
            if (session == null) {
                ownedConnection?.let { closeGatt(it.gatt) }
            }
        }
    }

    /** 依次完成 GATT 连接、服务发现与通知订阅。 */
    // 入口 requireAvailable 检查权限；撤回产生的 SecurityException 在 connect 中转换为 PermissionDenied。
    @SuppressLint("MissingPermission")
    private suspend fun establish(
        deviceId: String,
        negotiateMtu: Boolean = true,
        onProgress: (ConnectionStage) -> Unit = {},
    ): ConnInfo {
        bleClient.requireAvailable(BleOperation.CONNECT)
        SdkLogger.i(LOG_TAG, "establish: negotiateMtu=$negotiateMtu")

        val adapter = GattCallbackAdapter()
        var stage = ConnectionStage.CONNECT
        var currentCharacteristicUuid: String? = null

        /** 构造携带当前阶段的连接失败错误。 */
        fun failure(status: Int? = null, timeout: Boolean = false) = BleSdkError.ConnectionFailure(
            stage = stage,
            status = status,
            characteristicUuid = currentCharacteristicUuid,
            timedOut = timeout,
        )

        /** 等待 GATT 回调或断连，超时则抛错。 */
        suspend fun <T : Any> await(timeoutMs: Long, block: suspend () -> T): T =
            awaitGatt(timeoutMs, adapter.disconnected, { failure(adapter.lastDisconnect?.status) }, block)
                ?: throw failure(timeout = true)

        /** 切换连接阶段并上报进度。 */
        fun phase(next: ConnectionStage) {
            stage = next
            SdkLogger.d(LOG_TAG, "stage=$next")
            onProgress(next)
        }

        SdkLogger.d(LOG_TAG, "invoking connectGatt transport=LE")
        onProgress(ConnectionStage.CONNECT)
        val gatt = bleClient.connect(deviceId, false, adapter) ?: throw BleSdkError.DeviceNotFound

        try {
            // 1) 等待 GATT 连接建立
            phase(ConnectionStage.CONNECT)
            val connectionChange = await(config.connectTimeoutMs) {
                adapter.connectionState.receiveAsFlow()
                    .first {
                        it.gatt === gatt && (
                            it.status != BluetoothGatt.GATT_SUCCESS ||
                                it.newState == BluetoothProfile.STATE_CONNECTED ||
                                it.newState == BluetoothProfile.STATE_DISCONNECTED
                            )
                    }
            }
            if (connectionChange.status != BluetoothGatt.GATT_SUCCESS ||
                connectionChange.newState != BluetoothProfile.STATE_CONNECTED) {
                throw failure(connectionChange.status)
            }

            // 2) 服务发现
            phase(ConnectionStage.DISCOVER_SERVICES)
            if (!gatt.discoverServices()) {
                throw failure()
            }
            val servicesResult = await(config.serviceDiscoveryTimeoutMs) {
                adapter.servicesDiscovered.receiveAsFlow().first { it.gatt === gatt }
            }
            if (servicesResult.status != BluetoothGatt.GATT_SUCCESS) {
                throw failure(servicesResult.status)
            }

            // 3) 校验 LittleBle 协议特征值；没有主服务时按普通 BLE 设备处理。
            val service = gatt.getService(UUID.fromString(DeviceUuids.MAIN_SERVICE))
            if (service == null) {
                SdkLogger.i(LOG_TAG, "no LittleBle service; GATT only")
                return ConnInfo(gatt, adapter, null, null, null, null)
            }
            val command = service.getCharacteristic(UUID.fromString(DeviceUuids.COMMAND))
                ?: throw BleSdkError.ServiceNotFound
            val response = service.getCharacteristic(UUID.fromString(DeviceUuids.RESPONSE))
                ?: throw BleSdkError.ServiceNotFound
            if (command.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0) {
                throw BleSdkError.InvalidData("Command characteristic requires WRITE")
            }
            SdkLogger.d(
                LOG_TAG,
                "protocol characteristics: command=${command.uuid}, response=${response.uuid}",
            )

            // 4) MTU 协商；失败时由上层用默认 MTU 重建连接。
            phase(ConnectionStage.MTU)
            var mtu = MIN_MTU
            if (negotiateMtu && gatt.requestMtu(REQUESTED_MTU)) {
                SdkLogger.d(LOG_TAG, "requestMtu=$REQUESTED_MTU")
                val mtuResult = awaitGatt(
                    config.commandTimeoutMs,
                    adapter.disconnected,
                    { failure(adapter.lastDisconnect?.status) },
                ) { adapter.mtuChanged.receive() } ?: throw MtuTimeoutException()
                if (mtuResult.status == BluetoothGatt.GATT_SUCCESS) {
                    mtu = mtuResult.mtu.coerceAtLeast(MIN_MTU)
                }
            }
            SdkLogger.d(LOG_TAG, "mtu=$mtu")

            // 5) 订阅响应/事件/遥测通知
            phase(ConnectionStage.SUBSCRIBE)
            val event = service.getCharacteristic(UUID.fromString(DeviceUuids.EVENT))
            val telemetry = service.getCharacteristic(UUID.fromString(DeviceUuids.TELEMETRY))
            SdkLogger.d(
                LOG_TAG,
                "subscribe list: response=${response.uuid}, " +
                    "event=${event?.uuid}, telemetry=${telemetry?.uuid}",
            )

            /** 写入 CCCD 并等待其写回调。 */
            suspend fun subscribe(characteristic: BluetoothGattCharacteristic) {
                currentCharacteristicUuid = characteristic.uuid.toString()
                val descriptorValue = ConnectionPolicy.cccdValue(characteristic.properties)
                SdkLogger.d(
                    LOG_TAG,
                    "subscribe: characteristic=${characteristic.uuid}, " +
                        "properties=0x${characteristic.properties.toString(16)}, " +
                        "cccd=${descriptorValue.joinToString(" ")}",
                )
                if (!gatt.setCharacteristicNotification(characteristic, true)) {
                    throw failure()
                }
                val descriptor = characteristic.getDescriptor(UUID.fromString(CCCD_UUID))
                    ?: throw failure()
                val accepted = if (Build.VERSION.SDK_INT >= 33) {
                    ConnectionPolicy.isWriteAccepted(gatt.writeDescriptor(descriptor, descriptorValue))
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = descriptorValue
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(descriptor)
                }
                if (!accepted) {
                    throw failure()
                }
                val writeResult = await(config.commandTimeoutMs) {
                    adapter.descriptorWrite.receiveAsFlow().first {
                        it.gatt === gatt &&
                            it.descriptor.characteristic.uuid == characteristic.uuid &&
                            it.descriptor.uuid == descriptor.uuid
                    }
                }
                if (writeResult.status != BluetoothGatt.GATT_SUCCESS) {
                    throw failure(writeResult.status)
                }
                SdkLogger.d(
                    LOG_TAG,
                    "subscribed: characteristic=${characteristic.uuid}",
                )
            }

            for (characteristic in listOfNotNull(response, event, telemetry)) {
                subscribe(characteristic)
            }

            SdkLogger.i(LOG_TAG, "gatt ready: mtu=$mtu")
            return ConnInfo(gatt, adapter, command, response, event, telemetry, mtu)
        } catch (e: Exception) {
            closeGatt(gatt)
            if (e is MtuTimeoutException && negotiateMtu) {
                SdkLogger.w(LOG_TAG, "MTU timeout; rebuilding GATT with default MTU")
                return establish(deviceId, negotiateMtu = false, onProgress = onProgress)
            }
            if (e is CancellationException) {
                SdkLogger.d(LOG_TAG, "establish cancelled at stage=$stage")
                throw e
            }
            val status = (e as? BleSdkError.ConnectionFailure)?.status
            SdkLogger.e(LOG_TAG, "establish failed at stage=$stage: ${e.javaClass.simpleName}, status=$status")
            if (e is BleSdkError.ConnectionFailure || e is SecurityException) {
                throw e
            }
            throw BleSdkError.ConnectionFailure(
                stage = stage,
                characteristicUuid = currentCharacteristicUuid,
                cause = e,
            )
        }
    }

    private companion object {
        const val LOG_TAG = "LittleBle.Connect"
        const val MIN_MTU = 23
        const val REQUESTED_MTU = 517
    }
}
