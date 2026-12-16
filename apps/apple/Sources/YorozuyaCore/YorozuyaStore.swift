import Foundation
import Observation

@MainActor
@Observable
public final class YorozuyaStore {
    public var records: [RecordItem] = []
    public var vaultItems: [VaultItem] = []
    public var providers: [ProviderProfile] = []
    public var builtinPresets: [PromptPreset] = []

    public var portalBaseUrl: String = ""
    public var portalUserId: String = ""
    public var portalUserName: String = ""
    public var syncCursor: String = "0"
    public var syncStatusMessage: String = ""
    public var isSyncing: Bool = false
    public var iCloudKeychainEnabled: Bool = true

    private let storageDir: URL
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()

    public init() {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        self.storageDir = appSupport.appendingPathComponent("Yorozuya", isDirectory: true)
        try? FileManager.default.createDirectory(at: storageDir, withIntermediateDirectories: true)

        self.builtinPresets = SpecPresetLoader.loadBuiltinPresets()
        loadAll()
        seedDefaultAddressCardIfNeeded()
    }

    private func fileURL(_ name: String) -> URL {
        storageDir.appendingPathComponent(name)
    }

    private func loadAll() {
        if let data = try? Data(contentsOf: fileURL("records.json")),
           let loaded = try? decoder.decode([RecordItem].self, from: data) {
            records = loaded
        }
        if let data = try? Data(contentsOf: fileURL("vault.json")),
           let loaded = try? decoder.decode([VaultItem].self, from: data) {
            vaultItems = loaded
        }
        if let data = try? Data(contentsOf: fileURL("providers.json")),
           let loaded = try? decoder.decode([ProviderProfile].self, from: data) {
            providers = loaded
        }
        portalBaseUrl = UserDefaults.standard.string(forKey: "yorozuya.portalBaseUrl") ?? ""
        portalUserId = UserDefaults.standard.string(forKey: "yorozuya.portalUserId") ?? ""
        portalUserName = UserDefaults.standard.string(forKey: "yorozuya.portalUserName") ?? ""
        syncCursor = UserDefaults.standard.string(forKey: "yorozuya.syncCursor") ?? "0"
    }

    public func persist() {
        if let data = try? encoder.encode(records) {
            try? data.write(to: fileURL("records.json"), options: .atomic)
        }
        if let data = try? encoder.encode(vaultItems) {
            try? data.write(to: fileURL("vault.json"), options: .atomic)
        }
        if let data = try? encoder.encode(providers) {
            try? data.write(to: fileURL("providers.json"), options: .atomic)
        }
        UserDefaults.standard.set(portalBaseUrl, forKey: "yorozuya.portalBaseUrl")
        UserDefaults.standard.set(portalUserId, forKey: "yorozuya.portalUserId")
        UserDefaults.standard.set(portalUserName, forKey: "yorozuya.portalUserName")
        UserDefaults.standard.set(syncCursor, forKey: "yorozuya.syncCursor")
    }

    private func seedDefaultAddressCardIfNeeded() {
        guard vaultItems.isEmpty else { return }
        vaultItems.append(
            VaultItem(
                kind: "address_card",
                title: "自宅住所（示例模板）",
                subtitle: "支持 Face ID / Touch ID 保护与四端 E2EE 加密同步",
                fields: [
                    VaultField(key: "postal", label: "郵便番号", value: "154-0004"),
                    VaultField(key: "address", label: "住所（日文）", value: "東京都世田谷区太子堂1-2-3 メゾン桜201"),
                    VaultField(key: "kana", label: "フリガナ", value: "ヤマダ ハナコ"),
                    VaultField(key: "phone", label: "電話番号", value: "090-0000-0000", sensitive: true),
                ],
                notes: "开启 E2EE 后自动同步到 Android、Web、iPhone 与 Mac。"
            )
        )
        persist()
    }

    public var activeRecords: [RecordItem] {
        records
            .filter { $0.deletedAt == nil }
            .sorted { ($0.pinned ? 1 : 0, $0.updatedAt) > ($1.pinned ? 1 : 0, $1.updatedAt) }
    }

    public var activeVaultItems: [VaultItem] {
        vaultItems
            .filter { $0.deletedAt == nil }
            .sorted { $0.updatedAt > $1.updatedAt }
    }

    public var defaultProvider: ProviderProfile? {
        providers.first(where: { $0.isDefault }) ?? providers.first
    }

    public func addRecord(_ item: RecordItem) {
        records.insert(item, at: 0)
        persist()
    }

    public func softDeleteRecord(id: String) {
        guard let idx = records.firstIndex(where: { $0.id == id }) else { return }
        let now = ISO8601DateFormatter().string(from: Date())
        records[idx].deletedAt = now
        records[idx].updatedAt = now
        persist()
    }

    public func addVaultItem(_ item: VaultItem) {
        vaultItems.insert(item, at: 0)
        persist()
    }

    public func addProvider(_ profile: ProviderProfile, apiKey: String) {
        var copy = profile
        let secretRef = "provider_\(copy.id)"
        copy.secretRef = secretRef
        if providers.isEmpty { copy.isDefault = true }
        try? KeychainSecretStore.saveString(apiKey, account: secretRef, synchronizable: false)
        providers.append(copy)
        persist()
    }

    public func apiKey(for profile: ProviderProfile) -> String {
        KeychainSecretStore.loadString(account: profile.secretRef, synchronizable: false) ?? ""
    }

    // --- E2EE Master Key Management ---

    public func currentRecoveryKey() -> String? {
        guard let smk = KeychainSecretStore.load(account: "sync_master_key", synchronizable: iCloudKeychainEnabled) else {
            return nil
        }
        return try? E2eeSyncCrypto.encodeRecoveryKey(smk)
    }

    public func generateNewSyncKey() throws -> String {
        let smk = E2eeSyncCrypto.generateSyncMasterKey()
        try KeychainSecretStore.save(smk, account: "sync_master_key", synchronizable: iCloudKeychainEnabled)
        return try E2eeSyncCrypto.encodeRecoveryKey(smk)
    }

    public func importRecoveryKey(_ key: String) throws {
        let smk = try E2eeSyncCrypto.decodeRecoveryKey(key)
        try KeychainSecretStore.save(smk, account: "sync_master_key", synchronizable: iCloudKeychainEnabled)
    }

    public func runE2eeSync() async {
        guard !isSyncing else { return }
        guard !portalBaseUrl.isEmpty,
              !portalUserId.isEmpty,
              let token = KeychainSecretStore.loadString(account: "portal_bearer_token"),
              let smk = KeychainSecretStore.load(account: "sync_master_key", synchronizable: iCloudKeychainEnabled)
        else {
            syncStatusMessage = "请先配对登录 Portal 并配置 E2EE 主密钥"
            return
        }

        isSyncing = true
        defer { isSyncing = false }

        do {
            let client = YorozuyaSyncClient(baseUrl: portalBaseUrl, bearerToken: token)
            var pulledCount = 0
            var hasMore = true

            while hasMore {
                let res = try await client.pull(cursor: syncCursor, limit: 200)
                syncCursor = res.nextCursor
                hasMore = res.hasMore
                for env in res.items {
                    let subKey = try E2eeSyncCrypto.deriveSubKey(smk: smk, scope: E2eeSyncCrypto.scope(forEntityType: env.entityType))
                    guard let iv = Data(base64Encoded: env.ivBase64),
                          let ct = Data(base64Encoded: env.ciphertextBase64) else { continue }
                    let aad = E2eeSyncCrypto.buildSyncAad(userId: portalUserId, entityType: env.entityType, entityId: env.id, keyVersion: env.keyVersion)
                    let plain = try E2eeSyncCrypto.decrypt(subKey: subKey, iv: iv, ciphertext: ct, aad: aad)
                    if env.entityType == "record", let decoded = try? decoder.decode(RecordItem.self, from: plain) {
                        if let idx = records.firstIndex(where: { $0.id == decoded.id }) {
                            if records[idx].updatedAt <= decoded.updatedAt { records[idx] = decoded }
                        } else {
                            records.append(decoded)
                        }
                        pulledCount += 1
                    } else if env.entityType == "vault_item", let decoded = try? decoder.decode(VaultItem.self, from: plain) {
                        if let idx = vaultItems.firstIndex(where: { $0.id == decoded.id }) {
                            if vaultItems[idx].updatedAt <= decoded.updatedAt { vaultItems[idx] = decoded }
                        } else {
                            vaultItems.append(decoded)
                        }
                        pulledCount += 1
                    }
                }
            }

            var envelopes: [EncryptedSyncEnvelope] = []
            for rec in records {
                let subKey = try E2eeSyncCrypto.deriveSubKey(smk: smk, scope: "record")
                let plain = try encoder.encode(rec)
                let aad = E2eeSyncCrypto.buildSyncAad(userId: portalUserId, entityType: "record", entityId: rec.id)
                let sealed = try E2eeSyncCrypto.encrypt(subKey: subKey, plaintext: plain, aad: aad)
                envelopes.append(
                    EncryptedSyncEnvelope(
                        id: rec.id,
                        entityType: "record",
                        ivBase64: sealed.iv.base64EncodedString(),
                        ciphertextBase64: sealed.ciphertext.base64EncodedString(),
                        ciphertextSha256: sealed.ciphertextSha256,
                        updatedAt: rec.updatedAt,
                        deletedAt: rec.deletedAt
                    )
                )
            }
            for item in vaultItems {
                let subKey = try E2eeSyncCrypto.deriveSubKey(smk: smk, scope: "vault")
                let plain = try encoder.encode(item)
                let aad = E2eeSyncCrypto.buildSyncAad(userId: portalUserId, entityType: "vault_item", entityId: item.id)
                let sealed = try E2eeSyncCrypto.encrypt(subKey: subKey, plaintext: plain, aad: aad)
                envelopes.append(
                    EncryptedSyncEnvelope(
                        id: item.id,
                        entityType: "vault_item",
                        ivBase64: sealed.iv.base64EncodedString(),
                        ciphertextBase64: sealed.ciphertext.base64EncodedString(),
                        ciphertextSha256: sealed.ciphertextSha256,
                        updatedAt: item.updatedAt,
                        deletedAt: item.deletedAt
                    )
                )
            }

            var pushedCount = 0
            if !envelopes.isEmpty {
                let pushRes = try await client.push(items: envelopes)
                pushedCount = pushRes.accepted
                if (Int64(pushRes.serverCursor) ?? 0) > (Int64(syncCursor) ?? 0) {
                    syncCursor = pushRes.serverCursor
                }
            }
            persist()
            syncStatusMessage = "E2EE 同步完成：拉取 \(pulledCount) 条，推送 \(pushedCount) 条"
        } catch {
            syncStatusMessage = "同步失败：\(error.localizedDescription)"
        }
    }
}
