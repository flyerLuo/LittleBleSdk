import Foundation

public struct GattCharacteristicInfo {
    public let serviceUuid: String
    public let uuid: String
    public let properties: UInt
    public let notificationManagedBySDK: Bool
    public let allowsRawWrite: Bool
    public let descriptorUuids: [String]

    public var canRead: Bool { properties & 0x02 != 0 }
    public var canWrite: Bool { properties & 0x08 != 0 }
    public var canWriteWithoutResponse: Bool { properties & 0x04 != 0 }
    public var canNotify: Bool { properties & 0x10 != 0 }
    public var canIndicate: Bool { properties & 0x20 != 0 }
    public var key: String { "\(serviceUuid)/\(uuid)" }
}

public struct GattNotification {
    public let serviceUuid: String
    public let characteristicUuid: String
    public let value: Data
}

public enum GattPayloadCodec {
    public static func encode(_ text: String, hex: Bool, maxBytes: Int) throws -> Data {
        let value = try hex ? parseHex(text) : Data(text.utf8)
        guard !value.isEmpty, value.count <= maxBytes else {
            throw DeviceSDKError.invalidData("Payload must fit a single write")
        }
        return value
    }

    public static func parseHex(_ text: String) throws -> Data {
        let digits = text.replacingOccurrences(of: "0x", with: "", options: .caseInsensitive)
            .filter { !$0.isWhitespace }
        guard !digits.isEmpty, digits.count.isMultiple(of: 2) else {
            throw DeviceSDKError.invalidData("Expected complete hexadecimal bytes")
        }
        var data = Data()
        var start = digits.startIndex
        while start < digits.endIndex {
            let end = digits.index(start, offsetBy: 2)
            let pair = digits[start..<end]
            guard pair.allSatisfy({ $0.isASCII && $0.isHexDigit }), let byte = UInt8(pair, radix: 16) else {
                throw DeviceSDKError.invalidData("Expected hexadecimal digits")
            }
            data.append(byte)
            start = end
        }
        return data
    }

    public static func toHex(_ data: Data) -> String {
        data.map { String(format: "%02X", $0) }.joined(separator: " ")
    }
}
