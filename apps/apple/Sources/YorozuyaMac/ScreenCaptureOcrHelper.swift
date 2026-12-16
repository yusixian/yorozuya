import AppKit
import Foundation
import YorozuyaCore

/// macOS 区域截屏 + Apple Vision 端侧零体积 OCR 助手。
enum MacScreenCaptureOcr {
    static func captureInteractiveRegionText() async throws -> String {
        let tmp = FileManager.default.temporaryDirectory
            .appendingPathComponent("yorozuya-cap-\(UUID().uuidString).png")
        defer { try? FileManager.default.removeItem(at: tmp) }

        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: "/usr/sbin/screencapture")
        proc.arguments = ["-i", "-x", tmp.path]
        try proc.run()
        proc.waitUntilExit()

        guard FileManager.default.fileExists(atPath: tmp.path),
              let nsImage = NSImage(contentsOf: tmp),
              let cgImage = nsImage.cgImage(forProposedRect: nil, context: nil, hints: nil)
        else {
            return ""
        }
        return try await VisionOcrEngine.recognizeText(from: cgImage)
    }
}
