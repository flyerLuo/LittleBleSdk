import Foundation

/// 应用层认证管理：HELLO -> AUTH_START(ECDH) -> AUTH_CHALLENGE -> AUTH_FINISH -> AUTH_OK。
/// 使用经过安全评审的标准密码库（P-256 ECDH、ECDSA、HKDF、AES-CCM/GCM）。
/// @author jokerLuo
final class AuthManager {

    /// 与设备完成认证并派生会话密钥。
    func authenticate(transport: AuthTransport) async throws -> SessionKeys {
        // TODO: HELLO -> 验证设备证书 -> ECDH 派生共享密钥 -> AUTH_FINISH proof
        throw DeviceSDKError.authenticationFailed
    }
}

/// @author jokerLuo
protocol AuthTransport {
    /// 发送一条认证消息。
    func send(type: Int, payload: Data) async
    /// 接收指定类型的认证消息。
    func receive(type: Int) async throws -> Data
}

/// @author jokerLuo
struct SessionKeys {
    let sessionId: Data
    let encKey: Data
    let macKey: Data
}
