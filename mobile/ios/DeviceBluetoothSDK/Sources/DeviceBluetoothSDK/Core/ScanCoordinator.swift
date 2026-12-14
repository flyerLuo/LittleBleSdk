import CoreBluetooth
import Foundation

@MainActor
final class ScanCoordinator {
    let filter: ScanFilter
    let service: CBUUID?
    let continuation: AsyncThrowingStream<Device, Error>.Continuation
    var timeout: Task<Void, Never>?
    private var smoothed: [UUID: Int] = [:]
    private var emitted: [UUID: Device] = [:]

    init(filter: ScanFilter, continuation: AsyncThrowingStream<Device, Error>.Continuation) throws {
        self.filter = filter
        self.service = try filter.serviceUuid.map(parseBluetoothUUID)
        self.continuation = continuation
    }

    func accept(_ peripheral: CBPeripheral, advertisement: [String: Any], rssi: Int) -> Device? {
        let id = peripheral.identifier
        let name = (advertisement[CBAdvertisementDataLocalNameKey] as? String) ?? peripheral.name
        if let prefix = filter.namePrefix, name?.hasPrefix(prefix) != true { return nil }
        if let manufacturer = filter.manufacturerId {
            guard let data = advertisement[CBAdvertisementDataManufacturerDataKey] as? Data,
                  data.count >= 2,
                  UInt16(data[data.startIndex]) | (UInt16(data[data.startIndex + 1]) << 8) == manufacturer else {
                return nil
            }
        }

        let services = advertisement[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] ?? []
        let overflow = advertisement[CBAdvertisementDataOverflowServiceUUIDsKey] as? [CBUUID] ?? []
        let serviceUuids = Set((services + overflow).map(\.uuidString)).sorted()
        let connectable = (advertisement[CBAdvertisementDataIsConnectable] as? NSNumber)?.boolValue
        // CoreBluetooth reports 127 when RSSI is unavailable.
        if rssi != 127 { smoothed[id] = smoothed[id].map { ($0 + rssi) / 2 } ?? rssi }
        let current = Device(
            id: id.uuidString, name: name, rssi: smoothed[id] ?? rssi, peripheral: peripheral,
            serviceUuids: serviceUuids, isConnectable: connectable
        )
        if let last = emitted[id], abs(last.rssi - current.rssi) < 5, last.name == current.name,
           last.serviceUuids == current.serviceUuids, last.isConnectable == current.isConnectable {
            return nil
        }
        emitted[id] = current
        return current
    }
}
