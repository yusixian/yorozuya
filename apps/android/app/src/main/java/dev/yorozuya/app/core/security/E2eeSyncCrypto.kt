package dev.yorozuya.app.core.security

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 跨端统一 E2EE 加密实现（HKDF-SHA256 + AES-256-GCM + ECDH P-256），
 * 与 packages/core (TypeScript) 及 apps/apple (Swift CryptoKit) 共享
 * packages/spec/fixtures/e2ee-test-vectors.json 互验向量。
 */
object E2eeSyncCrypto {
    const val HKDF_SALT = "yorozuya-e2ee-v1"
    const val HANDOFF_SALT = "yorozuya-handoff-v1"
    const val KEY_VERSION = 1

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val secureRandom = SecureRandom()

    data class SealedPayload(
        val iv: ByteArray,
        val ciphertext: ByteArray,
        val ciphertextSha256: String,
    )

    data class HandoffKeyPair(
        val privateKey: PrivateKey,
        val publicKeyX963Base64: String,
    )

    data class WrappedHandoffSmk(
        val senderPublicKeyX963Base64: String,
        val ivBase64: String,
        val ciphertextBase64: String,
    )

    fun generateSyncMasterKey(): ByteArray = ByteArray(32).also { secureRandom.nextBytes(it) }

    fun scopeForEntityType(entityType: String): String = when (entityType) {
        "record" -> "record"
        "vault_item" -> "vault"
        "pocket_config" -> "pocket"
        "blob" -> "blob"
        else -> throw IllegalArgumentException("Unsupported entityType: $entityType")
    }

    fun buildSyncAad(
        userId: String,
        entityType: String,
        entityId: String,
        keyVersion: Int = KEY_VERSION,
    ): ByteArray = "$userId:$entityType:$entityId:$keyVersion".toByteArray(Charsets.UTF_8)

    fun encodeRecoveryKey(smk: ByteArray): String {
        require(smk.size == 32) { "Sync Master Key must be 32 bytes" }
        var bits = 0
        var value = 0
        val sb = StringBuilder(52)
        for (b in smk) {
            value = (value shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                sb.append(BASE32_ALPHABET[(value ushr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) {
            sb.append(BASE32_ALPHABET[(value shl (5 - bits)) and 31])
        }
        val grouped = sb.toString().chunked(4).joinToString("-")
        return "YORO-$grouped"
    }

    fun decodeRecoveryKey(recoveryKey: String): ByteArray {
        val cleaned = recoveryKey
            .trim()
            .uppercase()
            .removePrefix("YORO-")
            .removePrefix("YORO")
            .replace(Regex("[\\s-]+"), "")

        require(cleaned.length == 52) { "Recovery Key 格式无效" }

        var bits = 0
        var value = 0
        val out = ByteArray(32)
        var outIndex = 0
        for (ch in cleaned) {
            val idx = BASE32_ALPHABET.indexOf(ch)
            require(idx >= 0) { "Recovery Key 包含非法字符: $ch" }
            value = (value shl 5) or idx
            bits += 5
            if (bits >= 8) {
                out[outIndex++] = ((value ushr (bits - 8)) and 0xff).toByte()
                bits -= 8
            }
        }
        require(outIndex == 32) { "Recovery Key 字节长度异常" }
        return out
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, toCopy)
            offset += toCopy
            counter += 1
        }
        return result
    }

    fun deriveSubKey(smk: ByteArray, scope: String): ByteArray {
        require(smk.size == 32) { "Sync Master Key must be 32 bytes" }
        return hkdfSha256(
            ikm = smk,
            salt = HKDF_SALT.toByteArray(Charsets.UTF_8),
            info = scope.toByteArray(Charsets.UTF_8),
            length = 32,
        )
    }

    fun encrypt(
        subKey: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
        iv: ByteArray = ByteArray(12).also { secureRandom.nextBytes(it) },
    ): SealedPayload {
        require(subKey.size == 32) { "AES-256 subKey must be 32 bytes" }
        require(iv.size == 12) { "AES-GCM IV must be 12 bytes" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(subKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        return SealedPayload(
            iv = iv,
            ciphertext = ct,
            ciphertextSha256 = sha256Hex(ct),
        )
    }

    fun decrypt(
        subKey: ByteArray,
        iv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(subKey.size == 32) { "AES-256 subKey must be 32 bytes" }
        require(iv.size == 12) { "AES-GCM IV must be 12 bytes" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(subKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun toBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun fromBase64(b64: String): ByteArray = Base64.getDecoder().decode(b64)

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun fromHex(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    // --- ECDH P-256 Key Handoff ---

    fun generateHandoffKeyPair(): HandoffKeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val kp = kpg.generateKeyPair()
        val pub = kp.public as ECPublicKey
        return HandoffKeyPair(
            privateKey = kp.private,
            publicKeyX963Base64 = toBase64(encodeEcPublicKeyX963(pub)),
        )
    }

    fun wrapSmkForHandoff(
        smk: ByteArray,
        receiverPublicKeyX963Base64: String,
        handoffCode: String,
    ): WrappedHandoffSmk {
        val sender = generateHandoffKeyPair()
        val aesKey = deriveHandoffAesKey(sender.privateKey, receiverPublicKeyX963Base64, handoffCode)
        val aad = "handoff:${handoffCode.trim().uppercase()}".toByteArray(Charsets.UTF_8)
        val sealed = encrypt(aesKey, smk, aad)
        return WrappedHandoffSmk(
            senderPublicKeyX963Base64 = sender.publicKeyX963Base64,
            ivBase64 = toBase64(sealed.iv),
            ciphertextBase64 = toBase64(sealed.ciphertext),
        )
    }

    fun unwrapSmkFromHandoff(
        receiverPrivateKey: PrivateKey,
        senderPublicKeyX963Base64: String,
        handoffCode: String,
        ivBase64: String,
        ciphertextBase64: String,
    ): ByteArray {
        val aesKey = deriveHandoffAesKey(receiverPrivateKey, senderPublicKeyX963Base64, handoffCode)
        val aad = "handoff:${handoffCode.trim().uppercase()}".toByteArray(Charsets.UTF_8)
        return decrypt(aesKey, fromBase64(ivBase64), fromBase64(ciphertextBase64), aad)
    }

    private fun deriveHandoffAesKey(
        privateKey: PrivateKey,
        peerPublicKeyX963Base64: String,
        handoffCode: String,
    ): ByteArray {
        val peerPub = decodeEcPublicKeyX963(fromBase64(peerPublicKeyX963Base64))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privateKey)
        ka.doPhase(peerPub, true)
        val sharedSecret = ka.generateSecret()
        return hkdfSha256(
            ikm = sharedSecret,
            salt = HANDOFF_SALT.toByteArray(Charsets.UTF_8),
            info = handoffCode.trim().uppercase().toByteArray(Charsets.UTF_8),
            length = 32,
        )
    }

    private fun encodeEcPublicKeyX963(pub: ECPublicKey): ByteArray {
        val x = bigIntToUnsigned32(pub.w.affineX)
        val y = bigIntToUnsigned32(pub.w.affineY)
        return ByteArray(65).apply {
            this[0] = 0x04
            System.arraycopy(x, 0, this, 1, 32)
            System.arraycopy(y, 0, this, 33, 32)
        }
    }

    private fun decodeEcPublicKeyX963(raw: ByteArray): ECPublicKey {
        require(raw.size == 65 && raw[0] == 0x04.toByte()) { "Invalid X9.63 P-256 public key" }
        val x = BigInteger(1, raw.copyOfRange(1, 33))
        val y = BigInteger(1, raw.copyOfRange(33, 65))
        val params = AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec("secp256r1"))
        }.getParameterSpec(ECParameterSpec::class.java)
        val kf = KeyFactory.getInstance("EC")
        return kf.generatePublic(ECPublicKeySpec(ECPoint(x, y), params)) as ECPublicKey
    }

    private fun bigIntToUnsigned32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        if (raw.size >= 32) {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        }
        return out
    }
}
