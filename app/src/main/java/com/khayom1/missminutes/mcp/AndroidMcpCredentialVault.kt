package com.khayom1.missminutes.mcp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal fun mcpCredentialAssociatedData(serverId: String): ByteArray =
    "com.khayom1.missminutes:mcp:$serverId".toByteArray(Charsets.UTF_8)

/**
 * Keeps remote MCP bearer credentials encrypted with an Android Keystore AES-GCM key.
 * The key is non-exportable; plaintext tokens are never written to preferences or logs.
 */
internal class AndroidMcpCredentialVault(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "mcp_credentials_v1",
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun save(serverId: String, token: String): Boolean {
        if (!serverId.matches(ID_PATTERN) || token.length !in 1..MAX_TOKEN_CHARS) return false
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.updateAAD(mcpCredentialAssociatedData(serverId))
            val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val packed = cipher.iv + encrypted
            preferences.edit()
                .putString(serverId, Base64.encodeToString(packed, Base64.NO_WRAP))
                .commit()
        }.getOrDefault(false)
    }

    @Synchronized
    fun load(serverId: String): String? {
        if (!serverId.matches(ID_PATTERN)) return null
        val encoded = preferences.getString(serverId, null) ?: return null
        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > IV_BYTES + TAG_BYTES)
            val iv = packed.copyOfRange(0, IV_BYTES)
            val ciphertext = packed.copyOfRange(IV_BYTES, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            cipher.updateAAD(mcpCredentialAssociatedData(serverId))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
                .takeIf { it.isNotBlank() && it.length <= MAX_TOKEN_CHARS }
        }.getOrNull()
    }

    @Synchronized
    fun remove(serverId: String): Boolean {
        if (!serverId.matches(ID_PATTERN)) return false
        return preferences.edit().remove(serverId).commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "miss_minutes_mcp_credentials_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val MAX_TOKEN_CHARS = 2_048
        val ID_PATTERN = Regex("^[a-f0-9]{12}$")
    }
}
