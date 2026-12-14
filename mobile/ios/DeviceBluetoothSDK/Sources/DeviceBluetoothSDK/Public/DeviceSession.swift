import Foundation

public enum ConnectionState: Equatable {
    case idle, scanning, connecting, discovering, negotiating, authenticating
    case connected, ready, reconnecting, disconnecting, disconnected, failed
}

public struct DeviceTelemetry {
    public let timestampMs: UInt64
    public let sequence: UInt32
    public let topic: String
    public let sample: Data
}

public struct DeviceEvent {
    public let timestampMs: UInt64
    public let eventId: UInt32
    public let type: String
    public let payload: Data
}

public struct DeviceStatus {
    public let timestampMs: UInt64
    public let state: Data
}

public struct DeviceCapabilities {
    public let productId: String
    public let model: String
    public let hardwareRevision: String
    public let protocolMajor: UInt32
    public let protocolMinor: UInt32
    public let features: [String]
    public let maxMessageSize: UInt32
    public let maxConnections: UInt32
    public let supportsOta: Bool
    public let supportsConfigRevision: Bool
}

@MainActor
public protocol DeviceSession {
    var connectionState: AsyncStream<ConnectionState> { get }
    var telemetry: AsyncStream<DeviceTelemetry> { get }
    var events: AsyncStream<DeviceEvent> { get }
    var notifications: AsyncStream<GattNotification> { get }
    var capabilities: DeviceCapabilities? { get }
    var gattServices: [String] { get }
    var gattCharacteristics: [GattCharacteristicInfo] { get }
    var maxWritePayloadSize: Int { get }

    func maximumWritePayloadSize(withResponse: Bool) -> Int
    func setNotifications(serviceUuid: String, characteristicUuid: String, enabled: Bool) async throws
    func writeCharacteristic(
        serviceUuid: String, characteristicUuid: String, value: Data, withResponse: Bool
    ) async throws
    func getStatus() async throws -> Data
    func getStatusSnapshot() async throws -> DeviceStatus
    func getConfig() async throws -> ConfigSnapshot
    func setConfig(_ command: SetConfigCommand) async throws -> ConfigResult
    func execute(_ command: DeviceCommand) async throws -> CommandResult
    func sendCommand(type: Int, payload: Data) async throws -> CommandResult
    func startOta(manifest: FirmwareManifest, firmware: Data) async throws -> OtaResult
    func queryOta() async throws -> OtaProgress
    func disconnect() async
}

public extension DeviceSession {
    var capabilities: DeviceCapabilities? { nil }
    var gattServices: [String] { [] }
    var gattCharacteristics: [GattCharacteristicInfo] { [] }
    var maxWritePayloadSize: Int { maximumWritePayloadSize(withResponse: true) }
    var notifications: AsyncStream<GattNotification> { AsyncStream { $0.finish() } }

    func maximumWritePayloadSize(withResponse: Bool) -> Int { 0 }

    func setNotifications(serviceUuid: String, characteristicUuid: String, enabled: Bool) async throws {
        throw DeviceSDKError.unsupported("Session does not support raw notifications")
    }

    func writeCharacteristic(
        serviceUuid: String, characteristicUuid: String, value: Data, withResponse: Bool
    ) async throws {
        throw DeviceSDKError.unsupported("Session does not support raw writes")
    }

    func writeCharacteristic(serviceUuid: String, characteristicUuid: String, value: Data) async throws {
        try await writeCharacteristic(
            serviceUuid: serviceUuid, characteristicUuid: characteristicUuid, value: value, withResponse: true
        )
    }

    func getStatusSnapshot() async throws -> DeviceStatus {
        throw DeviceSDKError.unsupported("Session does not provide typed status")
    }

    func sendCommand(type: Int, payload: Data) async throws -> CommandResult {
        throw DeviceSDKError.unsupported("Session does not support generic protocol commands")
    }

    func startOta(manifest: FirmwareManifest, firmware: Data) async throws -> OtaResult {
        throw DeviceSDKError.unsupported("Session does not support OTA transfer")
    }

    func queryOta() async throws -> OtaProgress {
        throw DeviceSDKError.unsupported("Session does not provide OTA progress")
    }
}

public struct ConfigSnapshot {
    public let revision: UInt64
    public let updatedAt: UInt64
    public let entries: [ConfigEntry]
}

public struct ConfigEntry {
    public let key: String
    public let value: Data
    public let valueType: UInt32

    public init(key: String, value: Data, valueType: UInt32) {
        self.key = key
        self.value = value
        self.valueType = valueType
    }
}

public struct SetConfigCommand {
    public let expectedRevision: UInt64
    public let changes: [ConfigEntry]

    public init(values: [String: ConfigValue]) {
        self.init(expectedRevision: 0, changes: values.sorted(by: { $0.key < $1.key }).map { key, value in
            switch value {
            case .string(let text): return ConfigEntry(key: key, value: Data(text.utf8), valueType: 1)
            case .int(let number): return ConfigEntry(key: key, value: Data(String(number).utf8), valueType: 2)
            case .data(let bytes): return ConfigEntry(key: key, value: bytes, valueType: 3)
            }
        })
    }

    public init(expectedRevision: UInt64, changes: [ConfigEntry]) {
        self.expectedRevision = expectedRevision
        self.changes = changes
    }
}

public enum ConfigValue {
    case int(Int)
    case string(String)
    case data(Data)
}

public struct ConfigResult {
    public let newRevision: UInt64
    public let code: Int
}

public struct CommandResult {
    public let code: Int
    public let message: String?
    public let result: Data?
}

public enum DeviceCommand {
    case execAction(actionId: String, arguments: Data, idempotencyKey: String?)
    case subscribe(topics: [String], intervalMs: UInt32)
    case diagnosticRead(codes: [String])
}
