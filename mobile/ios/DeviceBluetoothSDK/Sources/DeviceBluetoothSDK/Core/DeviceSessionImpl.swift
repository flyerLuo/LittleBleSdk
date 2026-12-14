import CoreBluetooth
import Foundation
import SwiftProtobuf

@MainActor
final class DeviceSessionImpl: DeviceSession {
    private let peripheralID: UUID
    private weak var adapter: CoreBluetoothAdapter?
    private let configuration: SDKConfiguration
    private let queue = GattOperationQueue()
    private let stateStream = SessionStream<ConnectionState>(policy: .bufferingNewest(1), initial: .idle)
    private let telemetryStream = SessionStream<DeviceTelemetry>(policy: .bufferingNewest(64))
    private let eventStream = SessionStream<DeviceEvent>(policy: .bufferingOldest(64))
    private let notificationStream = SessionStream<GattNotification>(policy: .bufferingNewest(64))
    private var link: PeripheralLink?
    private var reconnectTask: Task<Void, Never>?
    private var initialized = false
    private var closed = false
    private var state: ConnectionState = .idle
    private let protocolChannel = ProtocolChannel()
    var onClose: (() -> Void)?

    private(set) var capabilities: DeviceCapabilities?
    private(set) var gattServices: [String] = []
    private(set) var gattCharacteristics: [GattCharacteristicInfo] = []

    init(peripheral: CBPeripheral, adapter: CoreBluetoothAdapter, configuration: SDKConfiguration) {
        peripheralID = peripheral.identifier
        self.adapter = adapter
        self.configuration = configuration
    }

    var connectionState: AsyncStream<ConnectionState> { stateStream.stream() }
    var telemetry: AsyncStream<DeviceTelemetry> { telemetryStream.stream() }
    var events: AsyncStream<DeviceEvent> { eventStream.stream() }
    var notifications: AsyncStream<GattNotification> { notificationStream.stream() }
    var maxWritePayloadSize: Int { maximumWritePayloadSize(withResponse: true) }

    func maximumWritePayloadSize(withResponse: Bool) -> Int {
        guard let link, state == .connected || state == .ready else { return 0 }
        let singlePacketLimit = link.maximumWriteLength(.withoutResponse)
        return withResponse ? min(singlePacketLimit, link.maximumWriteLength(.withResponse)) : singlePacketLimit
    }

    func establish(onProgress: (ConnectionStage) -> Void = { _ in }) async throws {
        var stage = ConnectionStage.connect
        var attributeUuid: String?
        func report(_ next: ConnectionStage) {
            stage = next
            attributeUuid = nil
            configuration.log(.debug, "BLE connection stage: \(next)")
            onProgress(next)
        }
        do {
            try Task.checkCancellation()
            guard !closed, let adapter else { throw DeviceSDKError.connectionLost }
            let candidate = try adapter.makeLink(for: adapter.peripheral(for: peripheralID))
            link = candidate
            candidate.onValue = { [weak self] characteristic, value in
                self?.receive(characteristic, value: value)
            }
            candidate.onEnd = { [weak self, weak candidate] error, reconnect in
                guard let self, let candidate, self.link === candidate else { return }
                self.linkEnded(error: error, reconnect: reconnect)
            }

            transition(.connecting)
            report(.connect)
            try await candidate.connect(timeout: configuration.connectTimeout)

            transition(.discovering)
            let started = ProcessInfo.processInfo.systemUptime
            func remainingDiscoveryTime() -> TimeInterval {
                configuration.serviceDiscoveryTimeout - (ProcessInfo.processInfo.systemUptime - started)
            }
            report(.discoverServices)
            try await candidate.discoverServices(timeout: remainingDiscoveryTime())
            report(.discoverCharacteristics)
            for service in candidate.services {
                attributeUuid = service.uuid.uuidString
                try await candidate.discoverCharacteristics(service, timeout: remainingDiscoveryTime())
            }
            let services = candidate.services
            let characteristics = services.flatMap { $0.characteristics ?? [] }
            report(.discoverDescriptors)
            for characteristic in characteristics {
                attributeUuid = characteristic.uuid.uuidString
                do {
                    try await candidate.discoverDescriptors(characteristic, timeout: remainingDiscoveryTime())
                } catch {
                    if candidate.closed || error is CancellationError { throw error }
                    configuration.log(.debug, "BLE descriptor discovery failed: \(characteristic.uuid.uuidString)")
                }
            }
            try checkLink(candidate)

            if let service = services.first(where: { $0.uuid == ProtocolChannel.serviceUUID }) {
                transition(.negotiating)
                report(.subscribe)
                attributeUuid = service.uuid.uuidString
                try protocolChannel.configure(service: service)
                for characteristic in protocolChannel.notificationCharacteristics {
                    attributeUuid = characteristic.uuid.uuidString
                    try await candidate.setNotify(true, for: characteristic, timeout: configuration.commandTimeout)
                }
                report(.capabilities)
                let result = try await protocolChannel.exchange(
                    .getCapabilities, payload: Data(), link: candidate, maxMessageSize: nil,
                    timeout: configuration.commandTimeout
                )
                let caps = try DBSDKDeviceCapabilities(serializedBytes: result.requirePayload())
                guard caps.protocolMajor == 1, caps.maxMessageSize > 0 else { throw DeviceSDKError.protocolMismatch }
                try checkLink(candidate)
                capabilities = DeviceCapabilities(
                    productId: caps.productID, model: caps.model, hardwareRevision: caps.hardwareRevision,
                    protocolMajor: caps.protocolMajor, protocolMinor: caps.protocolMinor, features: caps.features,
                    maxMessageSize: caps.maxMessageSize, maxConnections: caps.maxConnections,
                    supportsOta: caps.supportsOta, supportsConfigRevision: caps.supportsConfigRevision
                )
            }

            gattServices = services.map { $0.uuid.uuidString }
            gattCharacteristics = characteristics.compactMap { characteristic in
                guard let service = characteristic.service else { return nil }
                return GattCharacteristicInfo(
                    serviceUuid: service.uuid.uuidString, uuid: characteristic.uuid.uuidString,
                    properties: characteristic.properties.rawValue,
                    notificationManagedBySDK: protocolChannel.manages(characteristic),
                    allowsRawWrite: service.uuid != ProtocolChannel.serviceUUID,
                    descriptorUuids: (characteristic.descriptors ?? []).map { $0.uuid.uuidString }
                )
            }
            initialized = true
            transition(capabilities == nil ? .connected : .ready)
        } catch {
            dropLink(error: error)
            if error is CancellationError { throw error }
            throw ConnectionFailure(stage: stage, attributeUuid: attributeUuid, cause: error)
        }
    }

    func setNotifications(serviceUuid: String, characteristicUuid: String, enabled: Bool) async throws {
        let current = try usableLink()
        try await queue.run {
            try self.checkLink(current)
            let characteristic = try self.resolve(current, serviceUuid, characteristicUuid)
            if self.protocolChannel.manages(characteristic) {
                guard enabled else { throw DeviceSDKError.unsupported("Protocol subscription is managed by SDK") }
                return
            }
            try await current.setNotify(enabled, for: characteristic, timeout: self.configuration.commandTimeout)
        }
    }

    func writeCharacteristic(
        serviceUuid: String, characteristicUuid: String, value: Data, withResponse: Bool
    ) async throws {
        let current = try usableLink()
        try await queue.run {
            try self.checkLink(current)
            let characteristic = try self.resolve(current, serviceUuid, characteristicUuid)
            guard characteristic.service?.uuid != ProtocolChannel.serviceUUID else {
                throw DeviceSDKError.unsupported("LittleBle service requires the protocol command API")
            }
            let property: CBCharacteristicProperties = withResponse ? .write : .writeWithoutResponse
            guard characteristic.properties.contains(property) else {
                throw DeviceSDKError.invalidData("Unsupported GATT write mode")
            }
            let limit = self.maximumWritePayloadSize(withResponse: withResponse)
            guard !value.isEmpty, value.count <= limit else {
                throw DeviceSDKError.invalidData("Payload must fit a single GATT write")
            }
            let mode: CBCharacteristicWriteType = withResponse ? .withResponse : .withoutResponse
            try await current.write(value, to: characteristic, mode: mode, timeout: self.configuration.commandTimeout)
        }
    }

    func sendCommand(type: Int, payload: Data) async throws -> CommandResult {
        guard Int32(exactly: type) != nil, let messageType = DBSDKMessageType(rawValue: type) else {
            throw DeviceSDKError.protocolMismatch
        }
        try ProtocolChannel.requireAllowed(messageType)
        let current = try usableLink()
        guard state == .ready else { throw DeviceSDKError.unsupported("Peripheral supports raw GATT only") }
        return try await queue.run {
            try self.checkLink(current)
            return try await self.protocolChannel.exchange(
                messageType, payload: payload, link: current, maxMessageSize: self.capabilities?.maxMessageSize,
                timeout: self.configuration.commandTimeout
            )
        }
    }

    func disconnect() async {
        guard !closed else { return }
        transition(.disconnecting)
        finish(.disconnected, error: DeviceSDKError.connectionLost)
    }

    func finish(_ terminalState: ConnectionState, error: Error) {
        guard !closed else { return }
        closed = true
        reconnectTask?.cancel()
        reconnectTask = nil
        queue.close(error: error)
        dropLink(error: error)
        transition(terminalState)
        stateStream.finish()
        telemetryStream.finish()
        eventStream.finish()
        notificationStream.finish()
        onClose?()
        onClose = nil
    }

    private func linkEnded(error: Error, reconnect: Bool) {
        dropLink(error: error)
        guard initialized, reconnectTask == nil else { return }
        guard reconnect else {
            finish(.failed, error: error)
            return
        }
        guard configuration.reconnectPolicy.nextDelay(attempt: 0) >= 0, adapter?.availability != .permissionDenied else {
            finish(.disconnected, error: error)
            return
        }
        transition(.reconnecting)
        reconnectTask = Task { [weak self] in
            await self?.reconnect()
        }
    }

    private func reconnect() async {
        defer { reconnectTask = nil }
        var attempt = 0
        while !closed, adapter != nil, !Task.isCancelled {
            let delay = configuration.reconnectPolicy.nextDelay(attempt: attempt)
            guard delay >= 0, let adapter, adapter.availability != .permissionDenied else { break }
            attempt += 1
            do {
                try await sleep(seconds: delay)
                try await establish()
                // A disconnect may have arrived between establish() returning and this task resuming.
                guard link != nil else { continue }
                return
            } catch is CancellationError {
                return
            } catch {
                if closed { return }
                configuration.log(.warn, "BLE reconnect attempt \(attempt) failed")
                transition(.reconnecting)
            }
        }
        finish(.failed, error: DeviceSDKError.connectionLost)
    }

    private func dropLink(error: Error) {
        let previous = link
        link = nil
        previous?.onEnd = nil
        previous?.close(error: error)
        protocolChannel.reset(error: error)
        capabilities = nil
        gattServices = []
        gattCharacteristics = []
    }

    private func receive(_ characteristic: CBCharacteristic, value: Data) {
        guard !closed, let service = characteristic.service else { return }
        notificationStream.emit(GattNotification(
            serviceUuid: service.uuid.uuidString, characteristicUuid: characteristic.uuid.uuidString, value: value
        ))
        do {
            switch try protocolChannel.receive(characteristic, value: value) {
            case .telemetry(let telemetry): telemetryStream.emit(telemetry)
            case .event(let event):
                if !eventStream.emit(event) {
                    finish(.failed, error: DeviceSDKError.invalidData("Event buffer overflow"))
                }
            case nil: break
            }
        } catch {
            finish(.failed, error: error)
        }
    }

    private func usableLink() throws -> PeripheralLink {
        guard let link, state == .connected || state == .ready else { throw DeviceSDKError.connectionLost }
        return link
    }

    private func checkLink(_ candidate: PeripheralLink) throws {
        try Task.checkCancellation()
        guard link === candidate, !candidate.closed else { throw DeviceSDKError.connectionLost }
    }

    private func resolve(_ link: PeripheralLink, _ serviceUuid: String, _ characteristicUuid: String) throws -> CBCharacteristic {
        let serviceID = try parseBluetoothUUID(serviceUuid)
        let characteristicID = try parseBluetoothUUID(characteristicUuid)
        let matches = link.services.filter { $0.uuid == serviceID }
            .flatMap { $0.characteristics ?? [] }.filter { $0.uuid == characteristicID }
        guard let characteristic = matches.first else { throw DeviceSDKError.serviceNotFound }
        guard matches.count == 1 else { throw DeviceSDKError.invalidData("Ambiguous GATT characteristic UUID") }
        return characteristic
    }

    private func transition(_ next: ConnectionState) {
        state = next
        stateStream.emit(next, retain: true)
    }
}
