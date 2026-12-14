import Foundation
import CryptoKit

/// 会话加密：消息层 AEAD 加密认证 + 单调计数器防重放。
/// @author jokerLuo
final class SessionCrypto {

    private let keys: SessionKeys

    init(keys: SessionKeys) {
        self.keys = keys
    }

    /// 加密并认证一条消息。
    func encrypt(plaintext: Data, counter: UInt64) throws -> Data {
        // TODO: AES-GCM 加密，绑定单调计数器
        throw DeviceSDKError.authenticationFailed
    }

    /// 解密并校验认证标签与计数器。
    func decrypt(ciphertext: Data, counter: UInt64) throws -> Data {
        // TODO: AES-GCM 解密 + 防重放校验
        throw DeviceSDKError.authenticationFailed
    }
}
