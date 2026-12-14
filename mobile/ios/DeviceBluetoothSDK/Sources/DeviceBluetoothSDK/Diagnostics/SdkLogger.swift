import Foundation

/// SDK 日志：统一入口。
/// 隐私要求：不记录明文密码、会话密钥、认证证明；序列号脱敏；默认关闭原始包持久化。
/// @author jokerLuo
enum SdkLogger {

    static var level: LogLevel = .info
    static var sink: (LogLevel, String, String) -> Void = { _, _, _ in }

    /// 输出调试级别日志。
    static func debug(_ tag: String, _ message: String) { log(.debug, tag, message) }
    /// 输出信息级别日志。
    static func info(_ tag: String, _ message: String) { log(.info, tag, message) }
    /// 输出警告级别日志。
    static func warn(_ tag: String, _ message: String) { log(.warn, tag, message) }
    /// 输出错误级别日志。
    static func error(_ tag: String, _ message: String) { log(.error, tag, message) }

    /// 按当前级别过滤后输出日志。
    private static func log(_ l: LogLevel, _ tag: String, _ message: String) {
        if levelPriority(l) >= levelPriority(level) {
            sink(l, tag, message)
        }
    }

    /// 返回日志级别的优先级数值。
    private static func levelPriority(_ l: LogLevel) -> Int {
        switch l {
        case .verbose: return 0
        case .debug: return 1
        case .info: return 2
        case .warn: return 3
        case .error: return 4
        }
    }
}
