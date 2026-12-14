package com.littleble.sdk.device

import com.littleble.sdk.api.DeviceCapabilities

/**
 * 能力注册表：缓存 GET_CAPABILITIES 结果，按 capability 决定可调用功能。
 * 设备不支持的能力必须返回 UNSUPPORTED_COMMAND，不能静默忽略。
 * @author jokerLuo
 */
internal class CapabilityRegistry {

    private val capabilities = mutableMapOf<String, DeviceCapabilities>()

    /** 缓存指定设备的能力信息。 */
    fun register(deviceId: String, caps: DeviceCapabilities) {
        capabilities[deviceId] = caps
    }

    /** 读取指定设备的能力信息。 */
    fun get(deviceId: String): DeviceCapabilities? = capabilities[deviceId]

    /** 判断设备是否声明了指定能力。 */
    fun supports(deviceId: String, feature: String): Boolean =
        capabilities[deviceId]?.features?.contains(feature) == true
}
