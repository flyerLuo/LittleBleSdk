/// Protocol message numbers from the shared Protobuf schema.
public enum MessageTypes {
    public static let getCapabilities = DBSDKMessageType.getCapabilities.rawValue
    public static let getDeviceInfo = DBSDKMessageType.getDeviceInfo.rawValue
    public static let getStatus = DBSDKMessageType.getStatus.rawValue
    public static let getConfig = DBSDKMessageType.getConfig.rawValue
    public static let subscribe = DBSDKMessageType.subscribe.rawValue
    public static let diagnosticRead = DBSDKMessageType.diagnosticRead.rawValue
    public static let otaQuery = DBSDKMessageType.otaQuery.rawValue
}
