package dev.yorozuya.app.core.security

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class E2eeSyncCryptoTest {

    private fun findVectorsFile(): File {
        val candidates = listOf(
            File("../../../packages/spec/fixtures/e2ee-test-vectors.json"),
            File("../../packages/spec/fixtures/e2ee-test-vectors.json"),
            File("../packages/spec/fixtures/e2ee-test-vectors.json"),
            File("packages/spec/fixtures/e2ee-test-vectors.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate packages/spec/fixtures/e2ee-test-vectors.json from ${File(".").absolutePath}")
    }

    @Test
    fun matchesCanonicalCrossPlatformTestVectors() {
        val rawJson = findVectorsFile().readText(Charsets.UTF_8)
        val root = Json.parseToJsonElement(rawJson).jsonObject
        val smkHex = root["smkHex"]!!.jsonPrimitive.content
        val expectedRecoveryKey = root["recoveryKey"]!!.jsonPrimitive.content
        val smk = E2eeSyncCrypto.fromHex(smkHex)

        val encoded = E2eeSyncCrypto.encodeRecoveryKey(smk)
        assertEquals(expectedRecoveryKey, encoded)
        assertEquals(smkHex, E2eeSyncCrypto.toHex(E2eeSyncCrypto.decodeRecoveryKey(encoded)))

        val vectors = root["vectors"]!!.jsonArray
        for (item in vectors) {
            val obj = item.jsonObject
            val scope = obj["scope"]!!.jsonPrimitive.content
            val userId = obj["userId"]!!.jsonPrimitive.content
            val entityType = obj["entityType"]!!.jsonPrimitive.content
            val entityId = obj["entityId"]!!.jsonPrimitive.content
            val keyVersion = obj["keyVersion"]!!.jsonPrimitive.int
            val expectedSubKeyHex = obj["subKeyHex"]!!.jsonPrimitive.content
            val iv = E2eeSyncCrypto.fromHex(obj["ivHex"]!!.jsonPrimitive.content)
            val plaintext = E2eeSyncCrypto.fromBase64(obj["plaintextBase64"]!!.jsonPrimitive.content)
            val expectedCiphertextB64 = obj["ciphertextBase64"]!!.jsonPrimitive.content
            val expectedSha = obj["ciphertextSha256"]!!.jsonPrimitive.content

            val subKey = E2eeSyncCrypto.deriveSubKey(smk, scope)
            assertEquals(expectedSubKeyHex, E2eeSyncCrypto.toHex(subKey))

            val aad = E2eeSyncCrypto.buildSyncAad(userId, entityType, entityId, keyVersion)
            val sealed = E2eeSyncCrypto.encrypt(subKey, plaintext, aad, iv)
            assertEquals(expectedCiphertextB64, E2eeSyncCrypto.toBase64(sealed.ciphertext))
            assertEquals(expectedSha, sealed.ciphertextSha256)

            val opened = E2eeSyncCrypto.decrypt(
                subKey = subKey,
                iv = iv,
                ciphertext = E2eeSyncCrypto.fromBase64(expectedCiphertextB64),
                aad = aad,
            )
            assertArrayEquals(plaintext, opened)
        }
    }

    @Test
    fun roundTripsEcdhP256KeyHandoff() {
        val smk = E2eeSyncCrypto.generateSyncMasterKey()
        val receiver = E2eeSyncCrypto.generateHandoffKeyPair()
        val code = "629401"

        val wrapped = E2eeSyncCrypto.wrapSmkForHandoff(
            smk = smk,
            receiverPublicKeyX963Base64 = receiver.publicKeyX963Base64,
            handoffCode = code,
        )
        val recovered = E2eeSyncCrypto.unwrapSmkFromHandoff(
            receiverPrivateKey = receiver.privateKey,
            senderPublicKeyX963Base64 = wrapped.senderPublicKeyX963Base64,
            handoffCode = code,
            ivBase64 = wrapped.ivBase64,
            ciphertextBase64 = wrapped.ciphertextBase64,
        )
        assertArrayEquals(smk, recovered)
    }
}
