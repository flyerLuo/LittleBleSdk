import Foundation
import SwiftProtobuf

extension DeviceSessionImpl {
    func getStatus() async throws -> Data {
        try await getStatusSnapshot().state
    }

    func getStatusSnapshot() async throws -> DeviceStatus {
        let bytes = try await read(.getStatus)
        let status = try DBSDKDeviceStatus(serializedBytes: bytes)
        return DeviceStatus(timestampMs: status.timestampMs, state: status.state)
    }

    func getConfig() async throws -> ConfigSnapshot {
        let bytes = try await read(.getConfig)
        let snapshot = try DBSDKConfigSnapshot(serializedBytes: bytes)
        return ConfigSnapshot(
            revision: snapshot.revision, updatedAt: snapshot.updatedAt,
            entries: snapshot.entries.map { ConfigEntry(key: $0.key, value: $0.value, valueType: $0.valueType) }
        )
    }

    func setConfig(_ command: SetConfigCommand) async throws -> ConfigResult {
        throw DeviceSDKError.unsupported("Configuration writes require a verified security session")
    }

    func execute(_ command: DeviceCommand) async throws -> CommandResult {
        switch command {
        case .execAction:
            throw DeviceSDKError.unsupported("Device actions require a verified security session")
        case let .subscribe(topics, intervalMs):
            var request = DBSDKSubscribe()
            request.topics = topics
            request.intervalMs = intervalMs
            return try await sendCommand(type: DBSDKMessageType.subscribe.rawValue, payload: request.serializedData())
        case .diagnosticRead(let codes):
            var request = DBSDKDiagnosticRead()
            request.codes = codes
            return try await sendCommand(type: DBSDKMessageType.diagnosticRead.rawValue, payload: request.serializedData())
        }
    }

    func startOta(manifest: FirmwareManifest, firmware: Data) async throws -> OtaResult {
        try FirmwareValidator.validate(manifest: manifest, firmware: firmware)
        throw DeviceSDKError.unsupported("OTA transfer requires a verified security session and signing trust")
    }

    func queryOta() async throws -> OtaProgress {
        let bytes = try await read(.otaQuery)
        let progress = try DBSDKOtaProgress(serializedBytes: bytes)
        return OtaProgress(
            sessionId: progress.sessionID, receivedOffset: progress.receivedOffset, totalSize: progress.totalSize,
            state: String(describing: progress.state), stateCode: progress.state.rawValue
        )
    }

    private func read(_ type: DBSDKMessageType) async throws -> Data {
        let response = try await sendCommand(type: type.rawValue, payload: Data())
        return try response.requirePayload()
    }
}
