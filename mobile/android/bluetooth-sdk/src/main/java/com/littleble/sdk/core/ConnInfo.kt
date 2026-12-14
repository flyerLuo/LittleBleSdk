package com.littleble.sdk.core

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import com.littleble.sdk.transport.GattCallbackAdapter

/**
 * 一条 GATT 连接的信息。断连重连时会整体替换（新的 gatt / adapter / 特征值）。
 * @author jokerLuo
 */
internal data class ConnInfo(
    val gatt: BluetoothGatt,
    val adapter: GattCallbackAdapter,
    val commandChar: BluetoothGattCharacteristic?,
    val responseChar: BluetoothGattCharacteristic?,
    val eventChar: BluetoothGattCharacteristic?,
    val telemetryChar: BluetoothGattCharacteristic?,
    val mtu: Int = 23,
    val lost: kotlinx.coroutines.CompletableDeferred<Unit> = adapter.disconnected,
    val rawSubscriptions: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet(),
) {
    val supportsLittleBle: Boolean get() = commandChar != null && responseChar != null
}

/** 断开并释放 GATT 连接。 */
internal fun closeGatt(gatt: BluetoothGatt) {
    try {
        gatt.disconnect()
    } catch (_: SecurityException) {
        // 权限可能已撤回，仍需尝试释放 GATT。
    } catch (_: Exception) {
        // 断开失败不能阻止后续资源释放。
    }
    try {
        gatt.close()
    } catch (_: SecurityException) {
        // 资源释放是尽力操作，不能让权限撤回导致宿主崩溃。
    } catch (_: Exception) {
        // 保持清理操作不向宿主传播平台异常。
    }
}
