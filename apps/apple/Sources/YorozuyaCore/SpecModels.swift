import Foundation

public struct PromptOutputContract: Codable, Sendable, Hashable {
    public let format: String
    public let firstHeading: String
}

public struct PromptPreset: Codable, Sendable, Identifiable, Hashable {
    public let id: String
    public let title: String
    public let subtitle: String
    public let category: String
    public let supportedTools: [String]
    public let iconKey: String
    public let systemPrompt: String
    public let userPromptTemplate: String
    public let outputContract: PromptOutputContract
    public let sortOrder: Int
    public let isBuiltin: Bool
    public let version: Int
}

private struct PromptPresetEnvelope: Codable {
    let schemaVersion: String
    let presets: [PromptPreset]
}

public enum SpecPresetLoader {
    public static func loadBuiltinPresets(tool: String? = nil) -> [PromptPreset] {
        let candidateBundles: [Bundle] = [
            YorozuyaCoreResources.bundle,
            Bundle(for: BundleFinder.self),
            Bundle.main,
        ]
        var foundUrl: URL?
        for bundle in candidateBundles {
            if let url = bundle.url(forResource: "prompts", withExtension: "json") {
                foundUrl = url
                break
            }
        }
        guard let url = foundUrl,
              let data = try? Data(contentsOf: url),
              let envelope = try? JSONDecoder().decode(PromptPresetEnvelope.self, from: data)
        else {
            return []
        }
        let sorted = envelope.presets.sorted { $0.sortOrder < $1.sortOrder }
        guard let tool else { return sorted }
        return sorted.filter { $0.supportedTools.contains(tool) }
    }
}

private final class BundleFinder {}

public enum ProviderProtocol: String, Codable, Sendable, CaseIterable {
    case geminiNative = "gemini_native"
    case openaiCompatible = "openai_compatible"
}

public struct ProviderProfile: Codable, Sendable, Identifiable, Hashable {
    public let id: String
    public var name: String
    public var `protocol`: ProviderProtocol
    public var baseUrl: String
    public var defaultModel: String
    public var secretRef: String
    public var isDefault: Bool
    public var updatedAt: String

    public init(
        id: String = UUIDv7.generate(),
        name: String,
        protocol: ProviderProtocol,
        baseUrl: String,
        defaultModel: String,
        secretRef: String = "",
        isDefault: Bool = false,
        updatedAt: String = ISO8601DateFormatter().string(from: Date())
    ) {
        self.id = id
        self.name = name
        self.protocol = `protocol`
        self.baseUrl = baseUrl
        self.defaultModel = defaultModel
        self.secretRef = secretRef
        self.isDefault = isDefault
        self.updatedAt = updatedAt
    }
}

public struct ChatTurn: Codable, Sendable, Identifiable, Hashable {
    public let id: String
    public let role: String
    public let content: String
    public let createdAt: String
    public let model: String?

    public init(
        id: String = UUIDv7.generate(),
        role: String,
        content: String,
        createdAt: String = ISO8601DateFormatter().string(from: Date()),
        model: String? = nil
    ) {
        self.id = id
        self.role = role
        self.content = content
        self.createdAt = createdAt
        self.model = model
    }
}

public struct RecordItem: Codable, Sendable, Identifiable, Hashable {
    public let id: String
    public var toolType: String
    public var title: String
    public var summary: String
    public var presetId: String?
    public var markdownResult: String
    public var turns: [ChatTurn]
    public var tags: [String]
    public var pinned: Bool
    public var createdAt: String
    public var updatedAt: String
    public var deletedAt: String?

    public init(
        id: String = UUIDv7.generate(),
        toolType: String,
        title: String,
        summary: String,
        presetId: String? = nil,
        markdownResult: String,
        turns: [ChatTurn] = [],
        tags: [String] = [],
        pinned: Bool = false,
        createdAt: String = ISO8601DateFormatter().string(from: Date()),
        updatedAt: String = ISO8601DateFormatter().string(from: Date()),
        deletedAt: String? = nil
    ) {
        self.id = id
        self.toolType = toolType
        self.title = title
        self.summary = summary
        self.presetId = presetId
        self.markdownResult = markdownResult
        self.turns = turns
        self.tags = tags
        self.pinned = pinned
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.deletedAt = deletedAt
    }
}

public struct VaultField: Codable, Sendable, Identifiable, Hashable {
    public var id: String { key }
    public let key: String
    public var label: String
    public var value: String
    public var sensitive: Bool

    public init(key: String, label: String, value: String, sensitive: Bool = false) {
        self.key = key
        self.label = label
        self.value = value
        self.sensitive = sensitive
    }
}

public struct VaultItem: Codable, Sendable, Identifiable, Hashable {
    public let id: String
    public var kind: String
    public var title: String
    public var subtitle: String
    public var fields: [VaultField]
    public var notes: String
    public var createdAt: String
    public var updatedAt: String
    public var deletedAt: String?

    public init(
        id: String = UUIDv7.generate(),
        kind: String,
        title: String,
        subtitle: String,
        fields: [VaultField],
        notes: String = "",
        createdAt: String = ISO8601DateFormatter().string(from: Date()),
        updatedAt: String = ISO8601DateFormatter().string(from: Date()),
        deletedAt: String? = nil
    ) {
        self.id = id
        self.kind = kind
        self.title = title
        self.subtitle = subtitle
        self.fields = fields
        self.notes = notes
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.deletedAt = deletedAt
    }
}

public struct EncryptedSyncEnvelope: Codable, Sendable, Hashable {
    public let id: String
    public let entityType: String
    public let keyVersion: Int
    public let ivBase64: String
    public let ciphertextBase64: String
    public let ciphertextSha256: String
    public let updatedAt: String
    public let deletedAt: String?
    public let serverSeq: String?

    public init(
        id: String,
        entityType: String,
        keyVersion: Int = 1,
        ivBase64: String,
        ciphertextBase64: String,
        ciphertextSha256: String,
        updatedAt: String,
        deletedAt: String?,
        serverSeq: String? = nil
    ) {
        self.id = id
        self.entityType = entityType
        self.keyVersion = keyVersion
        self.ivBase64 = ivBase64
        self.ciphertextBase64 = ciphertextBase64
        self.ciphertextSha256 = ciphertextSha256
        self.updatedAt = updatedAt
        self.deletedAt = deletedAt
        self.serverSeq = serverSeq
    }
}

public enum UUIDv7 {
    public static func generate(nowMs: UInt64 = UInt64(Date().timeIntervalSince1970 * 1000)) -> String {
        var bytes = [UInt8](repeating: 0, count: 16)
        for i in 0..<16 {
            bytes[i] = UInt8.random(in: 0...255)
        }
        bytes[0] = UInt8((nowMs >> 40) & 0xFF)
        bytes[1] = UInt8((nowMs >> 32) & 0xFF)
        bytes[2] = UInt8((nowMs >> 24) & 0xFF)
        bytes[3] = UInt8((nowMs >> 16) & 0xFF)
        bytes[4] = UInt8((nowMs >> 8) & 0xFF)
        bytes[5] = UInt8(nowMs & 0xFF)
        bytes[6] = (bytes[6] & 0x0F) | 0x70
        bytes[8] = (bytes[8] & 0x3F) | 0x80
        let hex = bytes.map { String(format: "%02x", $0) }.joined()
        let i1 = hex.index(hex.startIndex, offsetBy: 8)
        let i2 = hex.index(i1, offsetBy: 4)
        let i3 = hex.index(i2, offsetBy: 4)
        let i4 = hex.index(i3, offsetBy: 4)
        return "\(hex[..<i1])-\(hex[i1..<i2])-\(hex[i2..<i3])-\(hex[i3..<i4])-\(hex[i4...])"
    }
}
