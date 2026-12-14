import CoreBluetooth
import Foundation

@MainActor
final class ConnectionCoordinator {
    let adapter: CoreBluetoothAdapter
    private let configuration: SDKConfiguration
    private var sessions: [UUID: DeviceSessionImpl] = [:]

    init(configuration: SDKConfiguration) {
        self.configuration = configuration
        adapter = CoreBluetoothAdapter(configuration: configuration)
    }

    func connect(deviceId: String, onProgress: @escaping (ConnectionStage) -> Void) async throws -> DeviceSession {
        try Task.checkCancellation()
        guard let id = UUID(uuidString: deviceId) else { throw DeviceSDKError.deviceNotFound }
        guard sessions[id] == nil, sessions.count < configuration.maxConnections else {
            throw DeviceSDKError.busy
        }
        let peripheral = try adapter.peripheral(for: id)
        let session = DeviceSessionImpl(peripheral: peripheral, adapter: adapter, configuration: configuration)
        sessions[id] = session
        session.onClose = { [weak self, weak session] in
            guard let self, let session, self.sessions[id] === session else { return }
            self.sessions.removeValue(forKey: id)
        }

        do {
            try await session.establish(onProgress: onProgress)
            try Task.checkCancellation()
            return session
        } catch {
            session.finish(.failed, error: error)
            throw error
        }
    }

    func shutdown() {
        for session in Array(sessions.values) {
            session.finish(.disconnected, error: DeviceSDKError.shutdown)
        }
        adapter.shutdown()
    }
}
