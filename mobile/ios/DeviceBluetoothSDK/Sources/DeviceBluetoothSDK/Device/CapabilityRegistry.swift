import Foundation

/// 能力注册表：缓存 GET_CAPABILITIES 结果，按 capability 决定可调用功能。
/// @author jokerLuo
final class CapabilityRegistry {

    private var capabilities: [String: DeviceCapabilities] = [:]

    /// 缓存指定设备的能力集合。
    func register(deviceId: String, caps: DeviceCapabilities) {
        capabilities[deviceId] = caps
    }

    /// 读取指定设备的能力集合。
    func get(deviceId: String) -> DeviceCapabilities? {
        capabilities[deviceId]
    }

    /// 判断设备是否支持指定功能。
    func supports(deviceId: String, feature: String) -> Bool {
        capabilities[deviceId]?.features.contains(feature) == true
    }
}
