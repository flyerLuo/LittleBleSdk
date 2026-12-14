import Foundation

/// Owns one CoreBluetooth central manager. Keep the SDK alive while using its sessions.
@MainActor
public final class DeviceSDK {
    private let coordinator: ConnectionCoordinator

    public init(configuration: SDKConfiguration = SDKConfiguration()) {
        coordinator = ConnectionCoordinator(configuration: configuration)
    }

    public var availability: BleAvailability { coordinator.adapter.availability }
    public var availabilityUpdates: AsyncStream<BleAvailability> { coordinator.adapter.availabilityUpdates }

    /// CoreBluetooth discovers support asynchronously. Nil means the system has yet to report it.
    public func isBleSupported() -> Bool? {
        switch availability {
        case .initializing, .resetting, .permissionRequired, .permissionDenied: return nil
        case .unsupported: return false
        case .available, .bluetoothDisabled: return true
        }
    }

    /// Legacy scan entry point. Use scan(filter:) to receive errors.
    public func scan() -> AsyncStream<Device> {
        let source = scan(filter: ScanFilter())
        return AsyncStream(bufferingPolicy: .bufferingNewest(64)) { continuation in
            let task = Task {
                do {
                    for try await device in source { continuation.yield(device) }
                } catch {
                    // This entry point predates throwing scan streams.
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    public func scan(filter: ScanFilter) -> AsyncThrowingStream<Device, Error> {
        coordinator.adapter.scan(filter: filter)
    }

    public func stopScan() {
        coordinator.adapter.stopScan()
    }

    public func connect(deviceId: String) async throws -> DeviceSession {
        try await connect(deviceId: deviceId, onProgress: { _ in })
    }

    public func connect(
        deviceId: String, onProgress: @escaping (ConnectionStage) -> Void
    ) async throws -> DeviceSession {
        try await coordinator.connect(deviceId: deviceId, onProgress: onProgress)
    }

    public func shutdown() {
        coordinator.shutdown()
    }
}
