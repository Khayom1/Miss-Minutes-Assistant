package com.khayom1.missminutes.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** User-owned API credentials. Legacy methods keep the original DeepSeek key contract. */
interface DeepSeekApiKeyStore {
    fun load(): String?
    fun save(apiKey: String)
    fun clear()

    fun load(providerName: String): String? = load()
    fun save(providerName: String, apiKey: String) = save(apiKey)
    fun clear(providerName: String) = clear()
}

/**
 * Encrypts each provider's API credential independently with AES-256-GCM.
 * The original DeepSeek preference key, Keystore alias and AAD are preserved so
 * credentials saved by older app versions continue to decrypt.
 */
class AndroidDeepSeekApiKeyStore(context: Context) : DeepSeekApiKeyStore {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    override fun load(): String? = decrypt(KEY, AAD)

    @Synchronized
    override fun load(providerName: String): String? {
        val normalized = normalizeProvider(providerName)
        return if (normalized == LEGACY_PROVIDER) load() else decrypt(providerPreferenceKey(normalized), providerAad(normalized))
    }

    @Synchronized
    override fun save(apiKey: String) = encryptAndStore(KEY, AAD, apiKey)

    @Synchronized
    override fun save(providerName: String, apiKey: String) {
        val normalized = normalizeProvider(providerName)
        if (normalized == LEGACY_PROVIDER) {
            save(apiKey)
        } else {
            encryptAndStore(providerPreferenceKey(normalized), providerAad(normalized), apiKey)
        }
    }

    @Synchronized
    override fun clear() {
        check(preferences.edit().remove(KEY).commit()) { "Unable to clear the stored API key." }
    }

    @Synchronized
    override fun clear(providerName: String) {
        val normalized = normalizeProvider(providerName)
        if (normalized == LEGACY_PROVIDER) {
            clear()
        } else {
            check(preferences.edit().remove(providerPreferenceKey(normalized)).commit()) {
                "Unable to clear the stored provider API key."
            }
        }
    }

    private fun decrypt(preferenceKey: String, aad: ByteArray): String? {
        val encoded = preferences.getString(preferenceKey, null) ?: return null
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            if (payload.size <= IV_BYTES + TAG_BYTES) return clearPreference(preferenceKey)
            val iv = payload.copyOfRange(0, IV_BYTES)
            val ciphertext = payload.copyOfRange(IV_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: GeneralSecurityException) {
            clearPreference(preferenceKey)
        } catch (_: IllegalArgumentException) {
            clearPreference(preferenceKey)
        }
    }

    private fun encryptAndStore(preferenceKey: String, aad: ByteArray, apiKey: String) {
        val value = apiKey.trim()
        require(value.length in 8..2_048 && value.none(Char::isWhitespace)) { "Enter a valid API key." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad)
        val encoded = Base64.encodeToString(
            cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP
        )
        check(preferences.edit().putString(preferenceKey, encoded).commit()) {
            "Unable to securely save the API key."
        }
    }

    private fun clearPreference(preferenceKey: String): String? {
        preferences.edit().remove(preferenceKey).commit()
        return null
    }

    private fun normalizeProvider(providerName: String): String {
        val value = providerName.trim().lowercase(Locale.ROOT)
        require(value.isNotBlank() && value.length <= MAX_PROVIDER_NAME_LENGTH) {
            "A valid provider name is required."
        }
        return value
    }

    private fun providerPreferenceKey(normalizedProviderName: String): String {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(normalizedProviderName.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return PROVIDER_KEY_PREFIX + hash
    }

    private fun providerAad(normalizedProviderName: String): ByteArray =
        ("com.khayom1.missminutes.ai.provider." + normalizedProviderName).toByteArray(Charsets.UTF_8)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFERENCES = "miss_minutes_deepseek_credentials"
        const val KEY = "deepseek_api_key_v1"
        const val PROVIDER_KEY_PREFIX = "provider_api_key_v1_"
        const val ALIAS = "miss_minutes_deepseek_aes_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
        const val MAX_PROVIDER_NAME_LENGTH = 80
        const val LEGACY_PROVIDER = "deepseek"
        val AAD = "com.khayom1.missminutes.deepseek.v1".toByteArray(Charsets.UTF_8)
    }
}
