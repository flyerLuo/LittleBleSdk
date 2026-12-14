import CryptoKit
import Foundation

public struct FirmwareManifest {
    public let productId: String
    public let hardwareRevisionMin: String
    public let hardwareRevisionMax: String
    public let firmwareVersion: String
    public let imageSize: UInt32
    public let sha256: Data
    public let securityVersion: UInt32
    public let signatureAlgorithm: String
    public let signature: Data

    public init(
        productId: String, hardwareRevisionMin: String, hardwareRevisionMax: String,
        firmwareVersion: String, imageSize: UInt32, sha256: Data, securityVersion: UInt32,
        signatureAlgorithm: String, signature: Data
    ) {
        self.productId = productId
        self.hardwareRevisionMin = hardwareRevisionMin
        self.hardwareRevisionMax = hardwareRevisionMax
        self.firmwareVersion = firmwareVersion
        self.imageSize = imageSize
        self.sha256 = sha256
        self.securityVersion = securityVersion
        self.signatureAlgorithm = signatureAlgorithm
        self.signature = signature
    }
}

public struct OtaProgress {
    public let sessionId: Data
    public let receivedOffset: UInt32
    public let totalSize: UInt32
    public let state: String
    public let stateCode: Int
}

public enum OtaResult {
    case success(version: String)
    case failed(code: Int, message: String?)
}

public enum FirmwareValidator {
    public static func validate(manifest: FirmwareManifest, firmware: Data) throws {
        guard !firmware.isEmpty, firmware.count == Int(manifest.imageSize) else {
            throw DeviceSDKError.invalidData("Firmware length mismatch")
        }
        guard manifest.sha256 == Data(SHA256.hash(data: firmware)) else {
            throw DeviceSDKError.invalidData("Firmware SHA-256 mismatch")
        }
        guard !manifest.productId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              !manifest.firmwareVersion.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              manifest.signatureAlgorithm == "ECDSA_P256_SHA256", !manifest.signature.isEmpty else {
            throw DeviceSDKError.invalidData("Invalid firmware manifest")
        }
    }
}
