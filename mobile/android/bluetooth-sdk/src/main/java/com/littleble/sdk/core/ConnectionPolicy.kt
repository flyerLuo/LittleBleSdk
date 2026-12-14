package com.littleble.sdk.core

import android.annotation.TargetApi
import android.bluetooth.BluetoothStatusCodes

/** Client Characteristic Configuration Descriptor（CCCD）UUID。 */
internal const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

/**
 * @author jokerLuo
 */
internal object ConnectionPolicy {
    /** 将返回码形式的权限撤回送入调用方已有的 SecurityException 清理路径。 */
    @TargetApi(33)
    fun isWriteAccepted(status: Int): Boolean {
        if (status == BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION) {
            throw SecurityException("GATT write requires BLUETOOTH_CONNECT permission")
        }
        return status == BluetoothStatusCodes.SUCCESS
    }

    /** 依据特征属性生成 CCCD 写入值：Notify -> 0x0001，Indicate -> 0x0002。 */
    fun cccdValue(properties: Int): ByteArray = when {
        properties and 0x10 != 0 -> byteArrayOf(1, 0) // PROPERTY_NOTIFY
        properties and 0x20 != 0 -> byteArrayOf(2, 0) // PROPERTY_INDICATE
        else -> throw IllegalArgumentException("characteristic supports neither notify nor indicate")
    }
}
