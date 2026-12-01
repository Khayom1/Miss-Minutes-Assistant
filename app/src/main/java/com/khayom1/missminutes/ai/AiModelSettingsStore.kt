package com.khayom1.missminutes.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AiModelSettings(
    val providerId: String,
    val endpoint: String,
    val model: String,
    val maxOutputTokens: Int
)

/** Persists model routing separately from API credentials; credentials are AES-GCM encrypted by Android Keystore. */
class AiModelSettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun load(): AiModelSettings = AiModelSettings(
        providerId = preferences.getString(KEY_PROVIDER, "deepseek")
            ?.takeIf { AiProviderCatalog.find(it) != null } ?: "deepseek",
        endpoint = preferences.getString(KEY_ENDPOINT, DEFAULT_ENDPOINT).orEmpty(),
        model = preferences.getString(KEY_MODEL, DEFAULT_MODEL).orEmpty(),
        maxOutputTokens = preferences.getInt(KEY_MAX_OUTPUT_TOKENS, DEFAULT_MAX_OUTPUT_TOKENS).coerceIn(64, 768)
    )

    @Synchronized
    fun save(providerId: String, endpoint: String, model: String) {
        require(AiProviderCatalog.find(providerId) != null) { "Choose a supported provider." }
        if (providerId == "local") {
            require(endpoint.isBlank()) { "Local inference does not use a network endpoint." }
        } else {
            require(endpoint.length <= 512 && isAllowedAiEndpoint(endpoint)) {
                "Endpoint must use HTTPS, or HTTP on localhost for a local gateway."
            }
            require(model.isNotBlank() && model.length <= 160) { "Enter a valid model ID." }
        }
        check(preferences.edit()
            .putString(KEY_PROVIDER, providerId)
            .putString(KEY_ENDPOINT, endpoint.trim())
            .putString(KEY_MODEL, model.trim())
            .commit()) { "AI model settings could not be saved." }
    }

    @Synchronized
    fun saveMaxOutputTokens(value: Int) {
        require(value in 64..768) { "Output token limit must be between 64 and 768." }
        check(preferences.edit().putInt(KEY_MAX_OUTPUT_TOKENS, value).commit()) {
            "AI output limit could not be saved."
        }
    }

    @Synchronized
    fun saveApiKey(providerId: String, apiKey: String) {
        require(AiProviderCatalog.find(providerId) != null)
        val value = apiKey.trim()
        require(value.length in 8..512) { "Enter a valid API key." }
        val alias = aliasFor(providerId)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(alias))
        cipher.updateAAD(providerId.toByteArray(Charsets.UTF_8))
        val payload = Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(preferences.edit().putString(secretKey(providerId), payload).commit()) {
            "API key could not be securely saved."
        }
    }

    @Synchronized
    fun loadApiKey(providerId: String): String? {
        require(AiProviderCatalog.find(providerId) != null)
        val payloadText = preferences.getString(secretKey(providerId), null) ?: return null
        return runCatching {
            val payload = Base64.decode(payloadText, Base64.NO_WRAP)
            require(payload.size > IV_BYTES + TAG_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(aliasFor(providerId)), GCMParameterSpec(TAG_BITS, payload.copyOfRange(0, IV_BYTES)))
            cipher.updateAAD(providerId.toByteArray(Charsets.UTF_8))
            cipher.doFinal(payload.copyOfRange(IV_BYTES, payload.size)).toString(Charsets.UTF_8)
                .takeIf { it.isNotBlank() }
        }.getOrElse {
            clearApiKey(providerId)
            null
        }
    }

    @Synchronized
    fun clearApiKey(providerId: String) {
        require(AiProviderCatalog.find(providerId) != null)
        val removed = preferences.edit().remove(secretKey(providerId)).commit()
        val invalidated = runCatching {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE)
            store.load(null)
            if (store.containsAlias(aliasFor(providerId))) store.deleteEntry(aliasFor(providerId))
            true
        }.getOrDefault(false)
        check(removed || invalidated) { "API key could not be removed." }
    }

    fun hasApiKey(providerId: String): Boolean =
        !preferences.getString(secretKey(providerId), null).isNullOrBlank()

    private fun getOrCreateKey(alias: String): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE)
        store.load(null)
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun aliasFor(providerId: String) = "mm_ai_" + providerId.replace(Regex("[^a-zA-Z0-9_]"), "_")
    private fun secretKey(providerId: String) = "secret_" + providerId

    companion object {
        private const val PREFERENCES = "ai_model_center"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_MODEL = "model"
        private const val KEY_MAX_OUTPUT_TOKENS = "max_output_tokens"
        private const val DEFAULT_MAX_OUTPUT_TOKENS = 384
        private const val DEFAULT_ENDPOINT = "https://api.deepseek.com/chat/completions"
        private const val DEFAULT_MODEL = "deepseek-chat"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BYTES = 16
        private const val TAG_BITS = 128
    }
}

/** Resolves the selected backend for every request, so Settings changes take effect without restarting the app. */
class AiModelCenterProvider(
    private val settings: AiModelSettingsStore,
    private val credentials: AiModelSettingsStore,
    private val transport: AiHttpTransport,
    private val deepSeekKeySource: DeepSeekApiKeySource,
    private val localProvider: AiProvider
) : AiProvider {
    override suspend fun complete(request: AiRequest): AiCompletion {
        val selected = withContext(Dispatchers.IO) { settings.load() }
        val routedRequest = request.copy(maxOutputTokens = minOf(request.maxOutputTokens, selected.maxOutputTokens))
        return when (selected.providerId) {
            "deepseek" -> DirectDeepSeekProvider(
                keySource = deepSeekKeySource,
                transport = transport,
                model = selected.model,
                endpoint = selected.endpoint
            ).complete(routedRequest)
            "local" -> localProvider.complete(routedRequest)
            else -> {
                val descriptor = AiProviderCatalog.find(selected.providerId)
                    ?: throw AiProviderException.Unavailable()
                if (descriptor.protocol != AiProviderProtocol.OPENAI_CHAT_COMPLETIONS) {
                    throw AiProviderException.Unavailable()
                }
                OpenAiCompatibleProvider(
                    config = OpenAiCompatibleConfig(
                        endpoint = selected.endpoint,
                        model = selected.model,
                        apiKey = credentials.loadApiKey(selected.providerId)
                    ),
                    keySource = AiApiKeySource { credentials.loadApiKey(selected.providerId) },
                    transport = transport
                ).complete(routedRequest)
            }
        }
    }
}
