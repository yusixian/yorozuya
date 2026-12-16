import Foundation
import Testing
@testable import YorozuyaCore

private struct E2eeFixtureFile: Decodable {
    struct Vector: Decodable {
        let scope: String
        let userId: String
        let entityType: String
        let entityId: String
        let keyVersion: Int
        let subKeyHex: String
        let ivHex: String
        let plaintextBase64: String
        let ciphertextBase64: String
        let ciphertextSha256: String
    }

    let smkHex: String
    let recoveryKey: String
    let vectors: [Vector]
}

struct E2eeSyncCryptoTests {
    private func locateVectorsURL() throws -> URL {
        // Resolve relative to this Swift source file path -> repo root/packages/spec/fixtures/e2ee-test-vectors.json
        var dir = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        for _ in 0..<8 {
            let candidate = dir.appendingPathComponent("packages/spec/fixtures/e2ee-test-vectors.json")
            if FileManager.default.fileExists(atPath: candidate.path) {
                return candidate
            }
            dir.deleteLastPathComponent()
        }
        throw NSError(domain: "E2eeSyncCryptoTests", code: 1, userInfo: [
            NSLocalizedDescriptionKey: "Cannot locate packages/spec/fixtures/e2ee-test-vectors.json",
        ])
    }

    @Test func matchesCanonicalCrossPlatformVectors() throws {
        let url = try locateVectorsURL()
        let data = try Data(contentsOf: url)
        let fixture = try JSONDecoder().decode(E2eeFixtureFile.self, from: data)
        let smk = E2eeSyncCrypto.dataFromHex(fixture.smkHex)

        let encoded = try E2eeSyncCrypto.encodeRecoveryKey(smk)
        #expect(encoded == fixture.recoveryKey)
        let decoded = try E2eeSyncCrypto.decodeRecoveryKey(encoded)
        #expect(E2eeSyncCrypto.hexString(decoded) == fixture.smkHex)

        for vec in fixture.vectors {
            let subKey = try E2eeSyncCrypto.deriveSubKey(smk: smk, scope: vec.scope)
            #expect(E2eeSyncCrypto.hexString(subKey) == vec.subKeyHex)

            let iv = E2eeSyncCrypto.dataFromHex(vec.ivHex)
            let plaintext = try #require(Data(base64Encoded: vec.plaintextBase64))
            let aad = E2eeSyncCrypto.buildSyncAad(
                userId: vec.userId,
                entityType: vec.entityType,
                entityId: vec.entityId,
                keyVersion: vec.keyVersion
            )

            let sealed = try E2eeSyncCrypto.encrypt(subKey: subKey, plaintext: plaintext, aad: aad, iv: iv)
            #expect(sealed.ciphertext.base64EncodedString() == vec.ciphertextBase64)
            #expect(sealed.ciphertextSha256 == vec.ciphertextSha256)

            let expectedCt = try #require(Data(base64Encoded: vec.ciphertextBase64))
            let opened = try E2eeSyncCrypto.decrypt(subKey: subKey, iv: iv, ciphertext: expectedCt, aad: aad)
            #expect(opened == plaintext)
        }
    }

    @Test func roundTripsEcdhP256KeyHandoff() throws {
        let smk = E2eeSyncCrypto.generateSyncMasterKey()
        let receiver = E2eeSyncCrypto.generateHandoffKeyPair()
        let code = "419283"

        let wrapped = try E2eeSyncCrypto.wrapSmkForHandoff(
            smk: smk,
            receiverPublicKeyX963Base64: receiver.publicKeyX963Base64,
            handoffCode: code
        )
        let recovered = try E2eeSyncCrypto.unwrapSmkFromHandoff(
            receiverPrivateKey: receiver.privateKey,
            senderPublicKeyX963Base64: wrapped.senderPublicKeyX963Base64,
            handoffCode: code,
            ivBase64: wrapped.ivBase64,
            ciphertextBase64: wrapped.ciphertextBase64
        )
        #expect(recovered == smk)
    }

    @Test func pocketCalculatorsAndPresetsWork() {
        let tax = PocketCalculators.calculateJapanTax(amount: 5000, rate: 0.10, isTaxIncluded: false)
        #expect(tax.totalWithTax == 5500)
        #expect(tax.taxFreeEligible == true)
        #expect(PocketCalculators.gregorianToEra(2026)?.displayJa == "令和8年")
        #expect(SpecPresetLoader.loadBuiltinPresets().count >= 5)
    }
}
