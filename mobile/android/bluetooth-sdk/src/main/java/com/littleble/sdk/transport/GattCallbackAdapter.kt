package com.littleble.sdk.transport

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import com.littleble.sdk.diagnostics.SdkLogger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * BluetoothGattCallback 适配器：把平台回调转换为 SDK 内部事件流。
 *
 * - 单次等待类事件（连接/服务发现/读写/MTU）用有界 [Channel] 缓冲，避免回调早于消费方丢失。
 * - 多消费者事件（Notify/Indicate 数据）用 [SharedFlow] 广播给遥测/事件/响应等多个订阅者。
 *
 * 原则：回调线程只快速转发，不做复杂计算/阻塞。
 * Android 13 / API 33 起优先使用带 value 参数的新写入/通知 API。
 * @author jokerLuo
 */
internal class GattCallbackAdapter : BluetoothGattCallback() {
    val disconnected = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile var lastDisconnect: ConnectionChange? = null
        private set

    data class ConnectionChange(val gatt: BluetoothGatt, val status: Int, val newState: Int)
    data class CharChanged(val gatt: BluetoothGatt, val characteristic: BluetoothGattCharacteristic, val value: ByteArray)
    data class CharRead(val gatt: BluetoothGatt, val characteristic: BluetoothGattCharacteristic, val value: ByteArray, val status: Int)
    data class CharWrite(val gatt: BluetoothGatt, val characteristic: BluetoothGattCharacteristic, val status: Int)
    data class DescWrite(val gatt: BluetoothGatt, val descriptor: BluetoothGattDescriptor, val status: Int)
    data class MtuChange(val gatt: BluetoothGatt, val mtu: Int, val status: Int)
    data class ServicesResult(val gatt: BluetoothGatt, val status: Int)

    val connectionState = Channel<ConnectionChange>(Channel.BUFFERED)
    val servicesDiscovered = Channel<ServicesResult>(Channel.BUFFERED)
    val characteristicRead = Channel<CharRead>(Channel.BUFFERED)
    val characteristicWrite = Channel<CharWrite>(Channel.BUFFERED)
    val descriptorWrite = Channel<DescWrite>(Channel.BUFFERED)
    val mtuChanged = Channel<MtuChange>(Channel.BUFFERED)

    private val notifications = Channel<CharChanged>(64)
    val characteristicChanged = notifications.receiveAsFlow()

    /** 转发通知，缓冲满时按断连处理。 */
    /** 向通知流投递数据，缓冲满时按断连处理。 */
    private fun notify(change: CharChanged) {
        SdkLogger.v(
            TAG,
            "notification: characteristic=${change.characteristic.uuid}, bytes=${change.value.size}",
        )
        if (!notifications.trySend(change.copy(value = change.value.copyOf())).isSuccess) {
            SdkLogger.w(TAG, "notification buffer full; forcing disconnect")
            lastDisconnect = ConnectionChange(change.gatt, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_DISCONNECTED)
            disconnected.complete(Unit)
            connectionState.trySend(ConnectionChange(change.gatt, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_DISCONNECTED))
            try { change.gatt.disconnect() } catch (_: SecurityException) { }
        }
    }

    /** 转发连接状态变化并记录断连。 */
    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        SdkLogger.d(TAG, "state: status=$status, newState=$newState")
        if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            lastDisconnect = ConnectionChange(gatt, status, newState)
            disconnected.complete(Unit)
        }
        connectionState.trySend(ConnectionChange(gatt, status, newState))
    }

    /** 转发服务发现结果。 */
    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        SdkLogger.d(TAG, "services discovered: status=$status, services=${gatt.services.size}")
        servicesDiscovered.trySend(ServicesResult(gatt, status))
    }

    /** 转发旧版接口的特征值通知。 */
    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        notify(
            CharChanged(gatt, characteristic, characteristic.value ?: ByteArray(0))
        )
    }

    /** 转发带 value 参数的特征值通知。 */
    override fun onCharacteristicChanged(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        notify(CharChanged(gatt, characteristic, value))
    }

    /** 转发带 value 参数的特征值读取结果。 */
    override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
    ) {
        SdkLogger.v(TAG, "read: characteristic=${characteristic.uuid}, status=$status, bytes=${value.size}")
        characteristicRead.trySend(CharRead(gatt, characteristic, value, status))
    }

    /** 转发旧版接口的特征值读取结果。 */
    override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        val value = characteristic.value ?: ByteArray(0)
        SdkLogger.v(TAG, "read: characteristic=${characteristic.uuid}, status=$status, bytes=${value.size}")
        characteristicRead.trySend(CharRead(gatt, characteristic, value, status))
    }

    /** 转发特征值写入结果。 */
    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        SdkLogger.v(TAG, "write: characteristic=${characteristic.uuid}, status=$status")
        characteristicWrite.trySend(CharWrite(gatt, characteristic, status))
    }

    /** 转发描述符写入结果。 */
    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        SdkLogger.v(TAG, "descriptor write: uuid=${descriptor.uuid}, status=$status")
        descriptorWrite.trySend(DescWrite(gatt, descriptor, status))
    }

    /** 转发 MTU 协商结果。 */
    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        SdkLogger.d(TAG, "mtu changed: mtu=$mtu, status=$status")
        mtuChanged.trySend(MtuChange(gatt, mtu, status))
    }

    private companion object {
        const val TAG = "LittleBle.Gatt"
    }
}

/** 连接状态 -> 名称。 */
fun Int.toConnectionStateName(): String = when (this) {
    BluetoothProfile.STATE_CONNECTED -> "CONNECTED"
    BluetoothProfile.STATE_CONNECTING -> "CONNECTING"
    BluetoothProfile.STATE_DISCONNECTING -> "DISCONNECTING"
    BluetoothProfile.STATE_DISCONNECTED -> "DISCONNECTED"
    else -> "UNKNOWN"
}
