import CoreBluetooth
import Foundation
import SwiftProtobuf

/// LittleBle framing and request matching for the current peripheral connection.
@MainActor
final class ProtocolChannel {
    static let serviceUUID = CBUUID(string: DeviceUuids.mainService)
    private static let responseUUID = CBUUID(string: DeviceUuids.response)
    private static let eventUUID = CBUUID(string: DeviceUuids.event)
    private static let telemetryUUID = CBUUID(string: DeviceUuids.telemetry)
    private static let allowedCommands: Set<DBSDKMessageType> = [
        .getCapabilities, .getDeviceInfo, .getStatus, .getConfig, .subscribe, .diagnosticRead, .otaQuery
    ]

    enum Update {
        case telemetry(DeviceTelemetry)
        case event(DeviceEvent)
    }

    private final class Request {
        let id: UInt32
        let continuation: CheckedContinuation<CommandResult, Error>
        var writer: Task<Void, Never>?
        var deadline: Task<Void, Never>?
        var written = false
        var response: CommandResult?

        init(id: UInt32, continuation: CheckedContinuation<CommandResult, Error>) {
            self.id = id
            self.continuation = continuation
        }
    }

    private let codec = FrameCodec()
    private var assemblers: [ObjectIdentifier: FragmentAssembler] = [:]
    private var command: CBCharacteristic?
    private var request: Request?
    private var nextID: UInt32 = 0
    private(set) var notificationCharacteristics: [CBCharacteristic] = []

    static func requireAllowed(_ type: DBSDKMessageType) throws {
        guard allowedCommands.contains(type) else {
            throw DeviceSDKError.unsupported("Command requires a verified security session")
        }
    }

    func configure(service: CBService) throws {
        let characteristics = service.characteristics ?? []
        guard let command = characteristics.first(where: { $0.uuid.uuidString == DeviceUuids.command }),
              let response = characteristics.first(where: { $0.uuid == Self.responseUUID }) else {
            throw DeviceSDKError.serviceNotFound
        }
        guard command.properties.contains(.write) else {
            throw DeviceSDKError.invalidData("LittleBle command characteristic requires write with response")
        }
        self.command = command
        notificationCharacteristics = [response]
        for uuid in [Self.eventUUID, Self.telemetryUUID] {
            if let characteristic = characteristics.first(where: { $0.uuid == uuid }) {
                notificationCharacteristics.append(characteristic)
            }
        }
        for characteristic in notificationCharacteristics {
            assemblers[ObjectIdentifier(characteristic)] = FragmentAssembler()
        }
    }

    func manages(_ characteristic: CBCharacteristic) -> Bool {
        assemblers[ObjectIdentifier(characteristic)] != nil
    }

    func exchange(
        _ type: DBSDKMessageType, payload: Data, link: PeripheralLink, maxMessageSize: UInt32?,
        timeout: TimeInterval
    ) async throws -> CommandResult {
        try Self.requireAllowed(type)
        guard let command, !link.closed else { throw DeviceSDKError.connectionLost }
        guard request == nil else { throw DeviceSDKError.busy }

        nextID &+= 1
        if nextID == 0 { nextID = 1 }
        let id = nextID
        var envelope = DBSDKEnvelope()
        envelope.protocolMajor = 1
        envelope.requestID = id
        envelope.type = type
        envelope.payload = payload
        guard payload.count <= FragmentAssembler.maxMessageSize else {
            throw DeviceSDKError.invalidData("Protocol payload exceeds SDK message limit")
        }
        let bytes = try envelope.serializedData()
        if let maxMessageSize, bytes.count > Int(maxMessageSize) {
            throw DeviceSDKError.invalidData("Message exceeds the negotiated limit")
        }

        // With-response writes may have a larger long-write limit. Keep each frame in one ATT packet.
        let mtuPayload = min(link.maximumWriteLength(.withoutResponse), link.maximumWriteLength(.withResponse))
        let frames = try codec.encode(message: bytes, maxWriteLength: mtuPayload, transactionId: UInt16(truncatingIfNeeded: id))
        return try await withTaskCancellationHandler {
            try Task.checkCancellation()
            return try await withCheckedThrowingContinuation { continuation in
                let current = Request(id: id, continuation: continuation)
                request = current
                current.deadline = Task { [weak self, weak link] in
                    do { try await sleep(seconds: timeout) } catch { return }
                    guard self?.request?.id == id else { return }
                    link?.close(error: DeviceSDKError.operationTimeout)
                }
                current.writer = Task { [weak self, weak link] in
                    guard let link else { return }
                    do {
                        for frame in frames {
                            try await link.write(frame, to: command, mode: .withResponse, timeout: timeout)
                        }
                        guard let self, let current = self.request, current.id == id else { return }
                        current.written = true
                        self.completeIfReady(current)
                    } catch {
                        guard self?.request?.id == id else { return }
                        // A partial write cannot safely be resumed on the same link.
                        link.close(error: error)
                    }
                }
            }
        } onCancel: {
            Task { @MainActor in
                guard self.request?.id == id else { return }
                link.close(error: CancellationError())
            }
        }
    }

    func receive(_ characteristic: CBCharacteristic, value: Data) throws -> Update? {
        guard let assembler = assemblers[ObjectIdentifier(characteristic)] else { return nil }
        let fragment = try codec.decodeFragment(value)
        guard let bytes = assembler.accept(fragment) else { return nil }
        let envelope = try DBSDKEnvelope(serializedBytes: bytes)
        guard envelope.protocolMajor == 1 else { throw DeviceSDKError.protocolMismatch }

        switch envelope.type {
        case .response where characteristic.uuid == Self.responseUUID:
            let response = try DBSDKResponse(serializedBytes: envelope.payload)
            guard response.requestID == envelope.requestID else { throw DeviceSDKError.protocolMismatch }
            if let request, request.id == response.requestID {
                request.response = CommandResult(
                    code: response.code.rawValue, message: response.message,
                    result: response.result.isEmpty ? nil : response.result
                )
                completeIfReady(request)
            }
        case .telemetry where characteristic.uuid == Self.telemetryUUID:
            let telemetry = try DBSDKTelemetry(serializedBytes: envelope.payload)
            return .telemetry(DeviceTelemetry(
                timestampMs: telemetry.timestampMs, sequence: telemetry.sequence,
                topic: telemetry.topic, sample: telemetry.sample
            ))
        case .event where characteristic.uuid == Self.eventUUID:
            let event = try DBSDKEvent(serializedBytes: envelope.payload)
            return .event(DeviceEvent(
                timestampMs: event.timestampMs, eventId: event.eventID, type: event.type, payload: event.payload
            ))
        default:
            break
        }
        return nil
    }

    func reset(error: Error) {
        command = nil
        notificationCharacteristics.removeAll()
        assemblers.removeAll()
        guard let current = request else { return }
        request = nil
        current.deadline?.cancel()
        current.writer?.cancel()
        current.continuation.resume(throwing: error)
    }

    private func completeIfReady(_ current: Request) {
        guard current.written, let response = current.response else { return }
        request = nil
        current.deadline?.cancel()
        current.continuation.resume(returning: response)
    }
}

extension CommandResult {
    func requirePayload() throws -> Data {
        guard code == 0 else { throw DeviceSDKError.deviceRejected(code: code) }
        guard let result else { throw DeviceSDKError.invalidData("Missing response payload") }
        return result
    }
}
