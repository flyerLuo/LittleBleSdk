import CoreBluetooth
import Foundation

/// Owns one connection generation and matches each delegate callback to its operation.
@MainActor
final class PeripheralLink: NSObject, @preconcurrency CBPeripheralDelegate {
    private enum Callback: Equatable {
        case connect, services, characteristics(ObjectIdentifier), descriptors(ObjectIdentifier)
        case notify(ObjectIdentifier), write(ObjectIdentifier), writable
    }

    private struct Pending {
        let token: UUID
        let callback: Callback
        let continuation: CheckedContinuation<Void, Error>
        let timeout: Task<Void, Never>
    }

    let peripheral: CBPeripheral
    private weak var adapter: CoreBluetoothAdapter?
    private var pending: Pending?
    private var requestedConnection = false
    private(set) var closed = false
    var onValue: ((CBCharacteristic, Data) -> Void)?
    var onEnd: ((Error, Bool) -> Void)?

    init(peripheral: CBPeripheral, adapter: CoreBluetoothAdapter) {
        self.peripheral = peripheral
        self.adapter = adapter
        super.init()
        peripheral.delegate = self
    }

    var services: [CBService] { peripheral.services ?? [] }

    func connect(timeout: TimeInterval) async throws {
        try await wait(for: .connect, timeout: timeout, timeoutError: .connectionTimeout) {
            requestedConnection = true
            adapter?.open(self)
        }
    }

    func discoverServices(timeout: TimeInterval) async throws {
        try await wait(for: .services, timeout: timeout) { peripheral.discoverServices(nil) }
    }

    func discoverCharacteristics(_ service: CBService, timeout: TimeInterval) async throws {
        try await wait(for: .characteristics(ObjectIdentifier(service)), timeout: timeout) {
            peripheral.discoverCharacteristics(nil, for: service)
        }
    }

    func discoverDescriptors(_ characteristic: CBCharacteristic, timeout: TimeInterval) async throws {
        try await wait(for: .descriptors(ObjectIdentifier(characteristic)), timeout: timeout) {
            peripheral.discoverDescriptors(for: characteristic)
        }
    }

    func setNotify(_ enabled: Bool, for characteristic: CBCharacteristic, timeout: TimeInterval) async throws {
        guard !characteristic.properties.intersection([.notify, .indicate]).isEmpty else {
            throw DeviceSDKError.invalidData("Characteristic does not support notifications")
        }
        if characteristic.isNotifying == enabled { return }
        try await wait(for: .notify(ObjectIdentifier(characteristic)), timeout: timeout) {
            peripheral.setNotifyValue(enabled, for: characteristic)
        }
        guard characteristic.isNotifying == enabled else {
            throw DeviceSDKError.invalidData("Unexpected notification subscription state")
        }
    }

    func maximumWriteLength(_ mode: CBCharacteristicWriteType) -> Int {
        guard !closed, peripheral.state == .connected else { return 0 }
        return peripheral.maximumWriteValueLength(for: mode)
    }

    func write(_ value: Data, to characteristic: CBCharacteristic, mode: CBCharacteristicWriteType,
               timeout: TimeInterval) async throws {
        guard !closed else { throw DeviceSDKError.connectionLost }
        if mode == .withResponse {
            try await wait(for: .write(ObjectIdentifier(characteristic)), timeout: timeout) {
                peripheral.writeValue(value, for: characteristic, type: mode)
            }
            return
        }
        if !peripheral.canSendWriteWithoutResponse {
            try await wait(for: .writable, timeout: timeout) {}
        }
        try Task.checkCancellation()
        guard !closed, peripheral.canSendWriteWithoutResponse else { throw DeviceSDKError.connectionLost }
        peripheral.writeValue(value, for: characteristic, type: mode)
    }

    private func wait(
        for callback: Callback, timeout: TimeInterval, timeoutError: DeviceSDKError = .operationTimeout,
        start: () -> Void
    ) async throws {
        let token = UUID()
        try await withTaskCancellationHandler {
            try Task.checkCancellation()
            guard !closed else { throw DeviceSDKError.connectionLost }
            guard pending == nil else { throw DeviceSDKError.busy }
            try await withCheckedThrowingContinuation { continuation in
                let timer = Task { [weak self] in
                    do { try await sleep(seconds: timeout) } catch { return }
                    guard let self, self.pending?.token == token else { return }
                    self.close(error: timeoutError)
                }
                pending = Pending(token: token, callback: callback, continuation: continuation, timeout: timer)
                start()
            }
        } onCancel: {
            Task { @MainActor in
                guard self.pending?.token == token else { return }
                self.close(error: CancellationError())
            }
        }
    }

    func close(error: Error) {
        guard !closed else { return }
        adapter?.cancel(self, requestedConnection: requestedConnection)
        end(error: error, reconnect: false)
    }

    func didEnd(error: Error) {
        end(error: error, reconnect: true)
    }

    private func end(error: Error, reconnect: Bool) {
        guard !closed else { return }
        closed = true
        if peripheral.delegate === self { peripheral.delegate = nil }
        complete(error: error)
        let handler = onEnd
        onEnd = nil
        onValue = nil
        handler?(error, reconnect)
    }

    private func complete(_ callback: Callback? = nil, error: Error?) {
        guard let operation = pending, callback == nil || callback == operation.callback else { return }
        pending = nil
        operation.timeout.cancel()
        if let error { operation.continuation.resume(throwing: error) }
        else { operation.continuation.resume() }
    }

    func didConnect() {
        complete(.connect, error: nil)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        complete(.services, error: error)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        complete(.characteristics(ObjectIdentifier(service)), error: error)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverDescriptorsFor characteristic: CBCharacteristic, error: Error?) {
        complete(.descriptors(ObjectIdentifier(characteristic)), error: error)
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        complete(.notify(ObjectIdentifier(characteristic)), error: error)
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        complete(.write(ObjectIdentifier(characteristic)), error: error)
    }

    func peripheralIsReady(toSendWriteWithoutResponse peripheral: CBPeripheral) {
        if peripheral.canSendWriteWithoutResponse { complete(.writable, error: nil) }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            close(error: error)
        } else if !closed, let value = characteristic.value {
            onValue?(characteristic, value)
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
        // The next link must discover fresh service and characteristic objects.
        guard !closed else { return }
        adapter?.cancel(self, requestedConnection: true)
        end(error: DeviceSDKError.connectionLost, reconnect: true)
    }
}
