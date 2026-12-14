import CoreBluetooth
import Foundation

public struct Device: Identifiable {
    public let id: String
    public let name: String?
    public let rssi: Int
    public let serviceUuids: [String]
    public let isConnectable: Bool?
    public var address: String? { nil }
    let peripheral: CBPeripheral

    public init(
        id: String, name: String?, rssi: Int, peripheral: CBPeripheral,
        serviceUuids: [String] = [], isConnectable: Bool? = nil
    ) {
        self.id = id
        self.name = name
        self.rssi = rssi
        self.peripheral = peripheral
        self.serviceUuids = serviceUuids
        self.isConnectable = isConnectable
    }
}

public struct ScanFilter {
    public let serviceUuid: String?
    public let manufacturerId: UInt16?
    public let namePrefix: String?

    public init(serviceUuid: String? = nil, manufacturerId: UInt16? = nil, namePrefix: String? = nil) {
        self.serviceUuid = serviceUuid
        self.manufacturerId = manufacturerId
        self.namePrefix = namePrefix
    }
}

public enum DeviceUuids {
    public static let mainService = "A4D10000-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let capabilities = "A4D10001-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let command = "A4D10002-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let response = "A4D10003-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let event = "A4D10004-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let telemetry = "A4D10005-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let bulkRX = "A4D10006-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let bulkTX = "A4D10007-7B2C-4F6A-9D31-5E8C0B7A1000"
    public static let auth = "A4D10008-7B2C-4F6A-9D31-5E8C0B7A1000"
}

func parseBluetoothUUID(_ value: String) throws -> CBUUID {
    if let uuid = UUID(uuidString: value) {
        let canonical = uuid.uuidString
        if canonical.hasSuffix("-0000-1000-8000-00805F9B34FB") {
            let prefix = canonical.prefix(8)
            return CBUUID(string: prefix.hasPrefix("0000") ? String(prefix.suffix(4)) : String(prefix))
        }
        return CBUUID(string: canonical)
    }
    guard (value.count == 4 || value.count == 8),
          value.allSatisfy({ $0.isASCII && $0.isHexDigit }) else {
        throw DeviceSDKError.invalidData("Invalid Bluetooth UUID")
    }
    if value.count == 8 && value.hasPrefix("0000") {
        return CBUUID(string: String(value.suffix(4)))
    }
    return CBUUID(string: value)
}
