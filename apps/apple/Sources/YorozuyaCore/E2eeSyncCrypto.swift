import CryptoKit
import Foundation

public enum E2eeCryptoError: Error, LocalizedError {
    case invalidKeyLength
    case invalidIvLength
    case invalidRecoveryKey
    case invalidCiphertext
    case checksumMismatch

    public var errorDescription: String? {
        switch self {
        case .invalidKeyLength: return "E2EE 密钥长度必须为 32 字节"
        case .invalidIvLength: return "AES-GCM IV 长度必须为 12 字节"
        case .invalidRecoveryKey: return "Recovery Key 格式无效"
        case .invalidCiphertext: return "密文格式无效"
        case .checksumMismatch: return "密文 SHA-256 校验失败"
        }
    }
}

public struct SealedE2eePayload: Sendable {
    public let iv: Data
    public let ciphertext: Data
    public let ciphertextSha256: String
}

public struct WrappedHandoffSmk: Sendable {
    public let senderPublicKeyX963Base64: String
    public let ivBase64: String
    public let ciphertextBase64: String
}

/// 跨端统一 E2EE 加密实现（CryptoKit HKDF-SHA256 + AES-256-GCM + ECDH P-256），
/// 与 TypeScript (@yorozuya/core) 及 Kotlin (apps/android) 共享同一组互验测试向量。
public enum E2eeSyncCrypto {
    public static let hkdfSalt = "yorozuya-e2ee-v1"
    public static let handoffSalt = "yorozuya-handoff-v1"
    public static let keyVersion = 1

    private static let base32Alphabet = Array("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567")

    public static func generateSyncMasterKey() -> Data {
        var bytes = [UInt8](repeating: 0, count: 32)
        for i in 0..<32 {
            bytes[i] = UInt8.random(in: 0...255)
        }
        return Data(bytes)
    }

    public static func scope(forEntityType entityType: String) -> String {
        switch entityType {
        case "record": return "record"
        case "vault_item": return "vault"
        case "pocket_config": return "pocket"
        case "blob": return "blob"
        default: return "record"
        }
    }

    public static func buildSyncAad(
        userId: String,
        entityType: String,
        entityId: String,
        keyVersion: Int = keyVersion
    ) -> Data {
        Data("\(userId):\(entityType):\(entityId):\(keyVersion)".utf8)
    }

    public static func encodeRecoveryKey(_ smk: Data) throws -> String {
        guard smk.count == 32 else { throw E2eeCryptoError.invalidKeyLength }
        var bits = 0
        var value = 0
        var raw = ""
        for byte in smk {
            value = (value << 8) | Int(byte)
            bits += 8
            while bits >= 5 {
                let idx = (value >> (bits - 5)) & 31
                raw.append(base32Alphabet[idx])
                bits -= 5
            }
        }
        if bits > 0 {
            let idx = (value << (5 - bits)) & 31
            raw.append(base32Alphabet[idx])
        }
        var groups: [String] = []
        var cursor = raw.startIndex
        while cursor < raw.endIndex {
            let next = raw.index(cursor, offsetBy: 4, limitedBy: raw.endIndex) ?? raw.endIndex
            groups.append(String(raw[cursor..<next]))
            cursor = next
        }
        return "YORO-\(groups.joined(separator: "-"))"
    }

    public static func decodeRecoveryKey(_ recoveryKey: String) throws -> Data {
        var cleaned = recoveryKey
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .uppercased()
        if cleaned.hasPrefix("YORO-") {
            cleaned.removeFirst(5)
        } else if cleaned.hasPrefix("YORO") {
            cleaned.removeFirst(4)
        }
        cleaned = cleaned.replacingOccurrences(of: "-", with: "")
            .replacingOccurrences(of: " ", with: "")
        guard cleaned.count == 52 else { throw E2eeCryptoError.invalidRecoveryKey }

        var bits = 0
        var value = 0
        var out: [UInt8] = []
        out.reserveCapacity(32)
        for ch in cleaned {
            guard let idx = base32Alphabet.firstIndex(of: ch) else {
                throw E2eeCryptoError.invalidRecoveryKey
            }
            value = (value << 5) | idx
            bits += 5
            if bits >= 8 {
                out.append(UInt8((value >> (bits - 8)) & 0xFF))
                bits -= 8
            }
        }
        guard out.count == 32 else { throw E2eeCryptoError.invalidRecoveryKey }
        return Data(out)
    }

    public static func deriveSubKey(smk: Data, scope: String) throws -> Data {
        guard smk.count == 32 else { throw E2eeCryptoError.invalidKeyLength }
        let derived = HKDF<SHA256>.deriveKey(
            inputKeyMaterial: SymmetricKey(data: smk),
            salt: Data(hkdfSalt.utf8),
            info: Data(scope.utf8),
            outputByteCount: 32
        )
        return derived.withUnsafeBytes { Data($0) }
    }

    public static func encrypt(
        subKey: Data,
        plaintext: Data,
        aad: Data,
        iv: Data? = nil
    ) throws -> SealedE2eePayload {
        guard subKey.count == 32 else { throw E2eeCryptoError.invalidKeyLength }
        let ivData: Data
        if let iv {
            guard iv.count == 12 else { throw E2eeCryptoError.invalidIvLength }
            ivData = iv
        } else {
            var randomIv = [UInt8](repeating: 0, count: 12)
            for i in 0..<12 { randomIv[i] = UInt8.random(in: 0...255) }
            ivData = Data(randomIv)
        }

        let nonce = try AES.GCM.Nonce(data: ivData)
        let sealed = try AES.GCM.seal(
            plaintext,
            using: SymmetricKey(data: subKey),
            nonce: nonce,
            authenticating: aad
        )
        var combined = Data(capacity: sealed.ciphertext.count + sealed.tag.count)
        combined.append(sealed.ciphertext)
        combined.append(sealed.tag)

        return SealedE2eePayload(
            iv: ivData,
            ciphertext: combined,
            ciphertextSha256: sha256Hex(combined)
        )
    }

    public static func decrypt(
        subKey: Data,
        iv: Data,
        ciphertext: Data,
        aad: Data
    ) throws -> Data {
        guard subKey.count == 32 else { throw E2eeCryptoError.invalidKeyLength }
        guard iv.count == 12 else { throw E2eeCryptoError.invalidIvLength }
        guard ciphertext.count >= 16 else { throw E2eeCryptoError.invalidCiphertext }

        let ct = ciphertext.prefix(ciphertext.count - 16)
        let tag = ciphertext.suffix(16)
        let nonce = try AES.GCM.Nonce(data: iv)
        let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ct, tag: tag)
        return try AES.GCM.open(box, using: SymmetricKey(data: subKey), authenticating: aad)
    }

    public static func sha256Hex(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    public static func hexString(_ data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }

    public static func dataFromHex(_ hex: String) -> Data {
        let clean = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        var out = Data(capacity: clean.count / 2)
        var idx = clean.startIndex
        while idx < clean.endIndex {
            let next = clean.index(idx, offsetBy: 2)
            if let byte = UInt8(clean[idx..<next], radix: 16) {
                out.append(byte)
            }
            idx = next
        }
        return out
    }

    // --- ECDH P-256 Key Handoff ---

    public static func generateHandoffKeyPair() -> (privateKey: P256.KeyAgreement.PrivateKey, publicKeyX963Base64: String) {
        let priv = P256.KeyAgreement.PrivateKey()
        let x963 = priv.publicKey.x963Representation
        return (priv, x963.base64EncodedString())
    }

    public static func wrapSmkForHandoff(
        smk: Data,
        receiverPublicKeyX963Base64: String,
        handoffCode: String
    ) throws -> WrappedHandoffSmk {
        guard let peerData = Data(base64Encoded: receiverPublicKeyX963Base64) else {
            throw E2eeCryptoError.invalidKeyLength
        }
        let sender = P256.KeyAgreement.PrivateKey()
        let peerPub = try P256.KeyAgreement.PublicKey(x963Representation: peerData)
        let shared = try sender.sharedSecretFromKeyAgreement(with: peerPub)
        let normalizedCode = handoffCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let aesKey = shared.hkdfDerivedSymmetricKey(
            using: SHA256.self,
            salt: Data(handoffSalt.utf8),
            sharedInfo: Data(normalizedCode.utf8),
            outputByteCount: 32
        )
        let subKey = aesKey.withUnsafeBytes { Data($0) }
        let aad = Data("handoff:\(normalizedCode)".utf8)
        let sealed = try encrypt(subKey: subKey, plaintext: smk, aad: aad)
        return WrappedHandoffSmk(
            senderPublicKeyX963Base64: sender.publicKey.x963Representation.base64EncodedString(),
            ivBase64: sealed.iv.base64EncodedString(),
            ciphertextBase64: sealed.ciphertext.base64EncodedString()
        )
    }

    public static func unwrapSmkFromHandoff(
        receiverPrivateKey: P256.KeyAgreement.PrivateKey,
        senderPublicKeyX963Base64: String,
        handoffCode: String,
        ivBase64: String,
        ciphertextBase64: String
    ) throws -> Data {
        guard let senderData = Data(base64Encoded: senderPublicKeyX963Base64),
              let iv = Data(base64Encoded: ivBase64),
              let ct = Data(base64Encoded: ciphertextBase64)
        else {
            throw E2eeCryptoError.invalidCiphertext
        }
        let senderPub = try P256.KeyAgreement.PublicKey(x963Representation: senderData)
        let shared = try receiverPrivateKey.sharedSecretFromKeyAgreement(with: senderPub)
        let normalizedCode = handoffCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let aesKey = shared.hkdfDerivedSymmetricKey(
            using: SHA256.self,
            salt: Data(handoffSalt.utf8),
            sharedInfo: Data(normalizedCode.utf8),
            outputByteCount: 32
        )
        let subKey = aesKey.withUnsafeBytes { Data($0) }
        let aad = Data("handoff:\(normalizedCode)".utf8)
        return try decrypt(subKey: subKey, iv: iv, ciphertext: ct, aad: aad)
    }
}
