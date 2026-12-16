import Foundation
import Security

/// Apple Keychain 安全存储（支持可选 iCloud Keychain 同步，让同 Apple ID 的 iPhone 和 Mac 自动共享 E2EE 主密钥）。
public enum KeychainSecretStore {
    private static let service = "dev.yorozuya.secrets"

    public static func save(
        _ data: Data,
        account: String,
        synchronizable: Bool = false
    ) throws {
        delete(account: account, synchronizable: synchronizable)
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock,
        ]
        if synchronizable {
            query[kSecAttrSynchronizable as String] = kCFBooleanTrue
        }
        let status = SecItemAdd(query as CFDictionary, nil)
        guard status == errSecSuccess else {
            throw NSError(domain: NSOSStatusErrorDomain, code: Int(status))
        }
    }

    public static func load(account: String, synchronizable: Bool = false) -> Data? {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: kCFBooleanTrue as Any,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        if synchronizable {
            query[kSecAttrSynchronizable as String] = kSecAttrSynchronizableAny
        }
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else {
            return nil
        }
        return data
    }

    public static func delete(account: String, synchronizable: Bool = false) {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        if synchronizable {
            query[kSecAttrSynchronizable as String] = kSecAttrSynchronizableAny
        }
        SecItemDelete(query as CFDictionary)
    }

    public static func saveString(_ value: String, account: String, synchronizable: Bool = false) throws {
        try save(Data(value.utf8), account: account, synchronizable: synchronizable)
    }

    public static func loadString(account: String, synchronizable: Bool = false) -> String? {
        guard let data = load(account: account, synchronizable: synchronizable) else { return nil }
        return String(data: data, encoding: .utf8)
    }
}
