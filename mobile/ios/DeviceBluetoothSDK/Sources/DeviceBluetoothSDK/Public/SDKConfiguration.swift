import Foundation

public enum LogLevel: Int {
    case verbose, debug, info, warn, error
}

public struct SDKConfiguration {
    public let companyId: String
    public let logLevel: LogLevel
    public let scanTimeout: TimeInterval
    public let connectTimeout: TimeInterval
    public let commandTimeout: TimeInterval
    public let serviceDiscoveryTimeout: TimeInterval
    public let maxConnections: Int
    public let reconnectPolicy: ReconnectPolicy
    public let logSink: ((LogLevel, String) -> Void)?

    public init(
        companyId: String = "your-company",
        logLevel: LogLevel = .info,
        scanTimeout: TimeInterval = 10,
        connectTimeout: TimeInterval = 20,
        commandTimeout: TimeInterval = 5,
        serviceDiscoveryTimeout: TimeInterval = 10,
        maxConnections: Int = 4,
        reconnectPolicy: ReconnectPolicy = .default,
        logSink: ((LogLevel, String) -> Void)? = nil
    ) {
        self.companyId = companyId
        self.logLevel = logLevel
        self.scanTimeout = scanTimeout
        self.connectTimeout = connectTimeout
        self.commandTimeout = commandTimeout
        self.serviceDiscoveryTimeout = serviceDiscoveryTimeout
        self.maxConnections = max(1, maxConnections)
        self.reconnectPolicy = reconnectPolicy
        self.logSink = logSink
    }

    func log(_ level: LogLevel, _ message: String) {
        if level.rawValue >= logLevel.rawValue { logSink?(level, message) }
    }
}

public enum BleAvailability: Equatable {
    case available, unsupported, permissionRequired, permissionDenied, bluetoothDisabled, initializing, resetting
}

public enum ConnectionStage {
    case connect, discoverServices, discoverCharacteristics, discoverDescriptors, subscribe, capabilities
}

public struct ConnectionFailure: Error {
    public let stage: ConnectionStage
    public let attributeUuid: String?
    public let cause: Error
}

public enum DeviceSDKError: Error {
    case bluetoothUnavailable
    case permissionDenied
    case deviceNotFound
    case connectionTimeout
    case connectionLost
    case serviceNotFound
    case authenticationFailed
    case operationTimeout
    case protocolMismatch
    case deviceRejected(code: Int)
    case platformError(code: Int, message: String?)
    case unsupported(String)
    case invalidData(String)
    case busy
    case shutdown
}
