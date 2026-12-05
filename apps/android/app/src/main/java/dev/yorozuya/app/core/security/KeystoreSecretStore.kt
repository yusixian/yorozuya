package dev.yorozuya.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretStore {
    fun putSecret(secretRef: String, plaintext: String)
    fun getSecret(secretRef: String): String?
    fun hasSecret(secretRef: String): Boolean
    fun deleteSecret(secretRef: String)
}

/**
 * 基于 Android Keystore (AES-256-GCM) 的 BYOK 密钥存储。
 * 密文与 IV 以 Base64 存储在应用私有 SharedPreferences 中，明文密钥不落盘。
 * 当系统恢复或密钥失效导致解密失败（如 AEADBadTagException / KeyStoreException）时优雅返回 null，不崩溃。
 */
class KeystoreSecretStore(
    context: Context,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun putSecret(secretRef: String, plaintext: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) +
            PAYLOAD_DELIMITER +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(secretRef, encoded).apply()
    }

    override fun getSecret(secretRef: String): String? {
        val stored = prefs.getString(secretRef, null) ?: return null
        val parts = stored.split(PAYLOAD_DELIMITER)
        if (parts.size != 2) return null

        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintextBytes = cipher.doFinal(ciphertext)
            String(plaintextBytes, StandardCharsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun hasSecret(secretRef: String): Boolean = !prefs.getString(secretRef, null).isNullOrBlank()

    override fun deleteSecret(secretRef: String) {
        prefs.edit().remove(secretRef).apply()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "yorozuya_byok_master_key"
        const val PREFS_NAME = "yorozuya_encrypted_secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PAYLOAD_DELIMITER = ":"
    }
}
