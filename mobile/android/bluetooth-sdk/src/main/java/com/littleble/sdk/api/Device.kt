package com.littleble.sdk.api

/**
 * 扫描发现的设备。SDK 应持有底层平台对象（如 BluetoothDevice / CBPeripheral）
 * 并映射为稳定的 SDK Device ID。
 * @author jokerLuo
 */
data class Device(
    /** SDK 内稳定、跨扫描会话一致的设备 ID。 */
    val id: String,
    val name: String?,
    /** MAC 地址，可能为空（iOS 不保证可访问）。 */
    val address: String?,
    val rssi: Int,
    val serviceUuids: List<String> = emptyList(),
    /** 广播是否允许连接；API 24/25 无法确定时为 null。 */
    val isConnectable: Boolean? = null,
)

/**
 * 扫描过滤条件。
 * @author jokerLuo
 */
data class ScanFilter(
    val serviceUuid: String? = null,
    val manufacturerId: Int? = null,
    val namePrefix: String? = null,
)

/**
 * 协议使用的 Vendor UUID 常量（与 protocol/uuid/uuid_registry.h 保持一致）。
 * @author jokerLuo
 */
object DeviceUuids {
    const val MAIN_SERVICE = "A4D10000-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val CAPABILITIES = "A4D10001-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val COMMAND = "A4D10002-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val RESPONSE = "A4D10003-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val EVENT = "A4D10004-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val TELEMETRY = "A4D10005-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val BULK_RX = "A4D10006-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val BULK_TX = "A4D10007-7B2C-4F6A-9D31-5E8C0B7A1000"
    const val AUTH = "A4D10008-7B2C-4F6A-9D31-5E8C0B7A1000"
}
