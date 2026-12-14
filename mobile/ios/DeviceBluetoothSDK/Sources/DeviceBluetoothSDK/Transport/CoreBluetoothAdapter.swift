import CoreBluetooth
import Foundation

@MainActor
final class CoreBluetoothAdapter: NSObject, @preconcurrency CBCentralManagerDelegate {
    private let configuration: SDKConfiguration
    private var central: CBCentralManager!
    private let availabilityStream = SessionStream<BleAvailability>(
        policy: .bufferingNewest(1), initial: .initializing
    )
    private var discovered: [UUID: CBPeripheral] = [:]
    private var links: [UUID: PeripheralLink] = [:]
    private var activeScan: ScanCoordinator?
    private(set) var closed = false

    init(configuration: SDKConfiguration) {
        self.configuration = configuration
        super.init()
        central = CBCentralManager(delegate: self, queue: nil, options: [
            CBCentralManagerOptionShowPowerAlertKey: false
        ])
    }

    var availabilityUpdates: AsyncStream<BleAvailability> { availabilityStream.stream() }

    var availability: BleAvailability {
        if central.state == .unsupported { return .unsupported }
        switch CBCentralManager.authorization {
        case .notDetermined: return .permissionRequired
        case .denied, .restricted: return .permissionDenied
        case .allowedAlways: break
        @unknown default: return .permissionDenied
        }
        switch central.state {
        case .poweredOn: return .available
        case .poweredOff: return .bluetoothDisabled
        case .unauthorized: return .permissionDenied
        case .unsupported: return .unsupported
        case .resetting: return .resetting
        case .unknown: return .initializing
        @unknown default: return .initializing
        }
    }

    func requireAvailable() throws {
        guard !closed else { throw DeviceSDKError.shutdown }
        switch availability {
        case .available: return
        case .permissionRequired, .permissionDenied: throw DeviceSDKError.permissionDenied
        default: throw DeviceSDKError.bluetoothUnavailable
        }
    }

    func scan(filter: ScanFilter) -> AsyncThrowingStream<Device, Error> {
        let timeout = configuration.scanTimeout
        return AsyncThrowingStream(bufferingPolicy: .bufferingNewest(64)) { continuation in
            do {
                guard !closed else { throw DeviceSDKError.shutdown }
                guard activeScan == nil else { throw DeviceSDKError.busy }
                let scan = try ScanCoordinator(filter: filter, continuation: continuation)
                activeScan = scan
                continuation.onTermination = { [weak self, weak scan] _ in
                    Task { @MainActor in
                        guard let self, let scan, self.activeScan === scan else { return }
                        self.stopScan()
                    }
                }
                scan.timeout = Task { [weak self, weak scan] in
                    do { try await sleep(seconds: timeout) }
                    catch { return }
                    guard let self, let scan, self.activeScan === scan else { return }
                    if self.central.isScanning {
                        self.stopScan()
                    } else {
                        do {
                            try self.requireAvailable()
                            self.stopScan()
                        } catch {
                            self.stopScan(error: error)
                        }
                    }
                }
                startScanWhenAvailable()
            } catch {
                continuation.finish(throwing: error)
            }
        }
    }

    private func startScanWhenAvailable() {
        guard let scan = activeScan, !central.isScanning else { return }
        switch availability {
        case .available:
            central.scanForPeripherals(withServices: scan.service.map { [$0] }, options: [
                CBCentralManagerScanOptionAllowDuplicatesKey: true
            ])
        case .initializing, .resetting, .permissionRequired:
            return
        default:
            do { try requireAvailable() }
            catch { stopScan(error: error) }
        }
    }

    func stopScan(error: Error? = nil) {
        guard let scan = activeScan else { return }
        activeScan = nil
        scan.timeout?.cancel()
        if central.isScanning { central.stopScan() }
        scan.continuation.finish(throwing: error)
    }

    func peripheral(for id: UUID) throws -> CBPeripheral {
        try requireAvailable()
        if let peripheral = discovered[id] { return peripheral }
        guard let peripheral = central.retrievePeripherals(withIdentifiers: [id]).first else {
            throw DeviceSDKError.deviceNotFound
        }
        return peripheral
    }

    func makeLink(for peripheral: CBPeripheral) throws -> PeripheralLink {
        try requireAvailable()
        // Keep a closed link registered until its terminal callback arrives.
        guard links[peripheral.identifier] == nil else { throw DeviceSDKError.busy }
        let link = PeripheralLink(peripheral: peripheral, adapter: self)
        links[peripheral.identifier] = link
        return link
    }

    func open(_ link: PeripheralLink) {
        central.connect(link.peripheral, options: nil)
    }

    func cancel(_ link: PeripheralLink, requestedConnection: Bool = true) {
        guard links[link.peripheral.identifier] === link else { return }
        if requestedConnection {
            central.cancelPeripheralConnection(link.peripheral)
        } else {
            links.removeValue(forKey: link.peripheral.identifier)
        }
    }

    func shutdown() {
        guard !closed else { return }
        closed = true
        stopScan(error: DeviceSDKError.shutdown)
        availabilityStream.finish()
        for link in Array(links.values) { link.close(error: DeviceSDKError.shutdown) }
        links.removeAll()
        discovered.removeAll()
        central.delegate = nil
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard !closed else { return }
        availabilityStream.emit(availability, retain: true)
        if central.state != .poweredOn {
            let error: DeviceSDKError = availability == .permissionDenied ? .permissionDenied : .bluetoothUnavailable
            if central.state != .unknown && central.state != .resetting && central.state != .poweredOff {
                stopScan(error: error)
            } else if central.state == .poweredOff && availability != .permissionRequired {
                stopScan(error: error)
            }
            if central.state != .unknown {
                // CoreBluetooth invalidates pending links on controller state loss.
                let previous = Array(links.values)
                links.removeAll()
                if central.state != .poweredOff { discovered.removeAll() }
                for link in previous { link.didEnd(error: error) }
            }
        }
        startScanWhenAvailable()
    }

    func centralManager(
        _ central: CBCentralManager, didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any], rssi RSSI: NSNumber
    ) {
        guard let scan = activeScan,
              let device = scan.accept(peripheral, advertisement: advertisementData, rssi: RSSI.intValue) else { return }
        discovered[peripheral.identifier] = peripheral
        scan.continuation.yield(device)
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        guard let link = link(for: peripheral) else { return }
        if link.closed { cancel(link) } else { link.didConnect() }
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        guard peripheral.state == .disconnected else { return }
        end(peripheral, error: error ?? DeviceSDKError.connectionLost)
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        guard peripheral.state == .disconnected else { return }
        end(peripheral, error: error ?? DeviceSDKError.connectionLost)
    }

    private func link(for peripheral: CBPeripheral) -> PeripheralLink? {
        guard let link = links[peripheral.identifier], link.peripheral === peripheral else { return nil }
        return link
    }

    private func end(_ peripheral: CBPeripheral, error: Error) {
        guard let link = link(for: peripheral) else { return }
        links.removeValue(forKey: peripheral.identifier)
        link.didEnd(error: error)
    }
}
