import Foundation

public struct SyncPullResponse: Codable, Sendable {
    public let nextCursor: String
    public let hasMore: Bool
    public let items: [EncryptedSyncEnvelope]
}

public struct SyncPushPayload: Codable, Sendable {
    public let items: [EncryptedSyncEnvelope]
}

public struct SyncPushResponse: Codable, Sendable {
    public let accepted: Int
    public let serverCursor: String
    public let conflicts: [String]
}

public struct PairExchangeResult: Codable, Sendable {
    public struct User: Codable, Sendable {
        public let id: String
        public let name: String
        public let email: String
    }
    public let token: String
    public let user: User
}

public final class YorozuyaSyncClient: Sendable {
    private let baseUrl: String
    private let bearerToken: String
    private let session: URLSession

    public init(baseUrl: String, bearerToken: String, session: URLSession = .shared) {
        self.baseUrl = baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.bearerToken = bearerToken
        self.session = session
    }

    public static func pairExchange(
        baseUrl: String,
        code: String,
        deviceName: String
    ) async throws -> PairExchangeResult {
        let clean = baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(clean)/api/v1/auth/pair-exchange") else {
            throw URLError(.badURL)
        }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: [
            "code": code.trimmingCharacters(in: .whitespacesAndNewlines),
            "deviceName": deviceName,
        ])
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.userAuthenticationRequired)
        }
        return try JSONDecoder().decode(PairExchangeResult.self, from: data)
    }

    public func pull(cursor: String = "0", limit: Int = 200) async throws -> SyncPullResponse {
        guard let url = URL(string: "\(baseUrl)/api/v1/sync/pull?cursor=\(cursor)&limit=\(limit)") else {
            throw URLError(.badURL)
        }
        var req = URLRequest(url: url)
        req.httpMethod = "GET"
        req.setValue("Bearer \(bearerToken)", forHTTPHeaderField: "Authorization")
        let (data, resp) = try await session.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return try JSONDecoder().decode(SyncPullResponse.self, from: data)
    }

    public func push(items: [EncryptedSyncEnvelope]) async throws -> SyncPushResponse {
        guard let url = URL(string: "\(baseUrl)/api/v1/sync/push") else {
            throw URLError(.badURL)
        }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(bearerToken)", forHTTPHeaderField: "Authorization")
        req.httpBody = try JSONEncoder().encode(SyncPushPayload(items: items))
        let (data, resp) = try await session.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return try JSONDecoder().decode(SyncPushResponse.self, from: data)
    }
}
