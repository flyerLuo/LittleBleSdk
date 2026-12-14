package com.littleble.sdk.device

import com.littleble.sdk.api.Device

/**
 * 设备仓储：维护已发现/已连接设备的统一信息与状态。
 * @author jokerLuo
 */
internal class DeviceRepository {

    private val devices = mutableMapOf<String, Device>()

    /** 写入或更新一条设备记录。 */
    fun upsert(device: Device) {
        devices[device.id] = device
    }

    /** 按 ID 读取设备记录。 */
    fun get(deviceId: String): Device? = devices[deviceId]

    /** 返回全部已知设备。 */
    fun all(): List<Device> = devices.values.toList()
}
