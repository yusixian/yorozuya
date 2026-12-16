import Foundation

public struct AiImageAttachment: Sendable {
    public let mimeType: String
    public let base64Data: String

    public init(mimeType: String, base64Data: String) {
        self.mimeType = mimeType
        self.base64Data = base64Data
    }
}

public struct AiChatMessage: Sendable {
    public let role: String
    public let text: String
    public let images: [AiImageAttachment]

    public init(role: String, text: String, images: [AiImageAttachment] = []) {
        self.role = role
        self.text = text
        self.images = images
    }
}

public enum AiClientError: Error, LocalizedError {
    case invalidUrl
    case httpError(Int, String)

    public var errorDescription: String? {
        switch self {
        case .invalidUrl: return "AI 接口地址格式无效"
        case .httpError(let code, let msg): return "AI 请求失败 (\(code)): \(msg)"
        }
    }
}

public final class YorozuyaAiClient: Sendable {
    private let session: URLSession

    public init(session: URLSession = .shared) {
        self.session = session
    }

    public func streamCompletion(
        provider: ProviderProfile,
        apiKey: String,
        systemPrompt: String?,
        messages: [AiChatMessage]
    ) -> AsyncThrowingStream<String, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    let req = try buildRequest(
                        provider: provider,
                        apiKey: apiKey,
                        systemPrompt: systemPrompt,
                        messages: messages
                    )
                    let (bytes, response) = try await session.bytes(for: req)
                    if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
                        var errBody = ""
                        for try await line in bytes.lines {
                            errBody += line
                            if errBody.count > 240 { break }
                        }
                        throw AiClientError.httpError(http.statusCode, errBody)
                    }

                    for try await line in bytes.lines {
                        let trimmed = line.trimmingCharacters(in: .whitespaces)
                        guard trimmed.hasPrefix("data:") else { continue }
                        let payload = String(trimmed.dropFirst(5)).trimmingCharacters(in: .whitespaces)
                        if payload == "[DONE]" { break }
                        let delta = Self.extractDelta(protocol: provider.protocol, jsonLine: payload)
                        if !delta.isEmpty {
                            continuation.yield(delta)
                        }
                    }
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    private func buildRequest(
        provider: ProviderProfile,
        apiKey: String,
        systemPrompt: String?,
        messages: [AiChatMessage]
    ) throws -> URLRequest {
        let base = provider.baseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let urlString: String
        var bodyObj: [String: Any] = [:]

        switch provider.protocol {
        case .geminiNative:
            let encodedModel = provider.defaultModel.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? provider.defaultModel
            urlString = "\(base)/v1beta/models/\(encodedModel):streamGenerateContent?alt=sse"
            let contents: [[String: Any]] = messages.map { msg in
                var parts: [[String: Any]] = []
                if !msg.text.isEmpty {
                    parts.append(["text": msg.text])
                }
                for img in msg.images {
                    parts.append([
                        "inline_data": [
                            "mime_type": img.mimeType,
                            "data": img.base64Data,
                        ],
                    ])
                }
                return [
                    "role": msg.role == "assistant" ? "model" : "user",
                    "parts": parts,
                ]
            }
            bodyObj["contents"] = contents
            if let sys = systemPrompt, !sys.isEmpty {
                bodyObj["system_instruction"] = ["parts": [["text": sys]]]
            }
        case .openaiCompatible:
            urlString = base.hasSuffix("/chat/completions") ? base : "\(base)/chat/completions"
            var oaMessages: [[String: Any]] = []
            if let sys = systemPrompt, !sys.isEmpty {
                oaMessages.append(["role": "system", "content": sys])
            }
            for msg in messages {
                if !msg.images.isEmpty && msg.role == "user" {
                    var content: [[String: Any]] = []
                    if !msg.text.isEmpty {
                        content.append(["type": "text", "text": msg.text])
                    }
                    for img in msg.images {
                        content.append([
                            "type": "image_url",
                            "image_url": ["url": "data:\(img.mimeType);base64,\(img.base64Data)"],
                        ])
                    }
                    oaMessages.append(["role": "user", "content": content])
                } else {
                    oaMessages.append(["role": msg.role, "content": msg.text])
                }
            }
            bodyObj = [
                "model": provider.defaultModel,
                "stream": true,
                "messages": oaMessages,
            ]
        }

        guard let url = URL(string: urlString) else { throw AiClientError.invalidUrl }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        switch provider.protocol {
        case .geminiNative:
            request.setValue(apiKey, forHTTPHeaderField: "x-goog-api-key")
        case .openaiCompatible:
            request.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
        }
        request.httpBody = try JSONSerialization.data(withJSONObject: bodyObj)
        return request
    }

    public static func extractDelta(protocol proto: ProviderProtocol, jsonLine: String) -> String {
        guard let data = jsonLine.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any]
        else {
            return ""
        }
        switch proto {
        case .openaiCompatible:
            if let choices = obj["choices"] as? [[String: Any]],
               let delta = choices.first?["delta"] as? [String: Any],
               let content = delta["content"] as? String {
                return content
            }
        case .geminiNative:
            if let candidates = obj["candidates"] as? [[String: Any]],
               let content = candidates.first?["content"] as? [String: Any],
               let parts = content["parts"] as? [[String: Any]] {
                return parts.compactMap { $0["text"] as? String }.joined()
            }
        }
        return ""
    }
}
