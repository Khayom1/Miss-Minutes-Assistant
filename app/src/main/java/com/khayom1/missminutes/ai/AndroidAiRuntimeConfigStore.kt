package com.khayom1.missminutes.ai

import android.content.Context
import java.net.URI

enum class AiRuntimeMode { API, LOCAL }
enum class AiLocalBackend { AUTO, CPU, GPU }

data class AiRuntimeConfig(
    val mode: AiRuntimeMode = AiRuntimeMode.API,
    val providerName: String = "DeepSeek",
    val baseUrl: String = "https://api.deepseek.com",
    val model: String = "deepseek-chat",
    val apiPath: String = "/chat/completions",
    val apiKeyHeader: String = "Authorization",
    val apiKeyPrefix: String = "Bearer ",
    val localBackend: AiLocalBackend = AiLocalBackend.CPU,
    val localMaxOutputTokens: Int = 256,
    val localTemperature: Double = 0.7,
    val localTopK: Int = 32,
    val localTopP: Double = 0.9
) {
    fun validate() {
        if (mode == AiRuntimeMode.API) {
            require(providerName.isNotBlank() && providerName.length <= 80)
            require(model.isNotBlank() && model.length <= 200)
            require(apiPath.startsWith("/") && apiPath.length in 1..256 && !apiPath.contains(".."))
            require(apiKeyHeader.matches(Regex("^[A-Za-z0-9-]{1,64}$")))
            require(apiKeyPrefix.length <= 128 && !apiKeyPrefix.contains("\\r") && !apiKeyPrefix.contains("\\n"))
            require(baseUrl.length in 8..512)
            val uri = try {
                URI(baseUrl.trim())
            } catch (error: Exception) {
                throw IllegalArgumentException("Provider URL is not a valid URI.", error)
            }
            require(uri.userInfo == null && uri.fragment == null && uri.query == null)
            val host = uri.host?.lowercase()
                ?: throw IllegalArgumentException("Provider URL must include a host.")
            val localHost = isLoopbackHost(host)
            require(uri.scheme == "https" || (uri.scheme == "http" && localHost)) {
                "Use HTTPS. HTTP is allowed only for a loopback AI server such as Ollama on this phone."
            }
            require(uri.port == -1 || uri.port in 1..65535)
        }
        require(localMaxOutputTokens in 64..768)
        require(localTemperature in 0.0..2.0)
        require(localTopK in 1..128)
        require(localTopP in 0.1..1.0)
    }

    val usesLocalHttp: Boolean
        get() = runCatching {
            URI(baseUrl).let { it.scheme == "http" && isLoopbackHost(it.host.orEmpty()) }
        }.getOrDefault(false)
}

private fun isLoopbackHost(hostValue: String): Boolean {
    val host = hostValue.lowercase().removePrefix("[").removeSuffix("]")
    return host == "localhost" || host == "127.0.0.1"
}

/** Non-secret routing preferences. API credentials are stored separately using Android Keystore. */
class AndroidAiRuntimeConfigStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun load(): AiRuntimeConfig {
        val mode = runCatching {
            AiRuntimeMode.valueOf(preferences.getString(KEY_MODE, AiRuntimeMode.API.name) ?: AiRuntimeMode.API.name)
        }.getOrDefault(AiRuntimeMode.API)
        val backend = runCatching {
            AiLocalBackend.valueOf(preferences.getString(KEY_LOCAL_BACKEND, AiLocalBackend.CPU.name) ?: AiLocalBackend.CPU.name)
        }.getOrDefault(AiLocalBackend.CPU)
        return AiRuntimeConfig(
            mode = mode,
            providerName = preferences.getString(KEY_PROVIDER, "DeepSeek") ?: "DeepSeek",
            baseUrl = preferences.getString(KEY_URL, "https://api.deepseek.com") ?: "https://api.deepseek.com",
            model = preferences.getString(KEY_MODEL, "deepseek-chat") ?: "deepseek-chat",
            apiPath = preferences.getString(KEY_API_PATH, "/chat/completions") ?: "/chat/completions",
            apiKeyHeader = preferences.getString(KEY_API_KEY_HEADER, "Authorization") ?: "Authorization",
            apiKeyPrefix = preferences.getString(KEY_API_KEY_PREFIX, "Bearer ") ?: "Bearer ",
            localBackend = backend,
            localMaxOutputTokens = preferences.getInt(KEY_LOCAL_MAX_OUTPUT, 256),
            localTemperature = preferences.getString(KEY_LOCAL_TEMPERATURE, "0.7")?.toDoubleOrNull() ?: 0.7,
            localTopK = preferences.getInt(KEY_LOCAL_TOP_K, 32),
            localTopP = preferences.getString(KEY_LOCAL_TOP_P, "0.9")?.toDoubleOrNull() ?: 0.9
        )
    }

    @Synchronized
    fun save(config: AiRuntimeConfig) {
        config.validate()
        check(preferences.edit()
            .putString(KEY_MODE, config.mode.name)
            .putString(KEY_PROVIDER, config.providerName.trim())
            .putString(KEY_URL, config.baseUrl.trim().trimEnd('/'))
            .putString(KEY_MODEL, config.model.trim())
            .putString(KEY_API_PATH, config.apiPath.trim())
            .putString(KEY_API_KEY_HEADER, config.apiKeyHeader.trim())
            .putString(KEY_API_KEY_PREFIX, config.apiKeyPrefix)
            .putString(KEY_LOCAL_BACKEND, config.localBackend.name)
            .putInt(KEY_LOCAL_MAX_OUTPUT, config.localMaxOutputTokens)
            .putString(KEY_LOCAL_TEMPERATURE, config.localTemperature.toString())
            .putInt(KEY_LOCAL_TOP_K, config.localTopK)
            .putString(KEY_LOCAL_TOP_P, config.localTopP.toString())
            .commit()) { "AI settings could not be saved." }
    }

    companion object {
        private const val PREFERENCES = "miss_minutes_ai_runtime"
        private const val KEY_MODE = "mode"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val KEY_API_PATH = "api_path"
        private const val KEY_API_KEY_HEADER = "api_key_header"
        private const val KEY_API_KEY_PREFIX = "api_key_prefix"
        private const val KEY_LOCAL_BACKEND = "local_backend"
        private const val KEY_LOCAL_MAX_OUTPUT = "local_max_output"
        private const val KEY_LOCAL_TEMPERATURE = "local_temperature"
        private const val KEY_LOCAL_TOP_K = "local_top_k"
        private const val KEY_LOCAL_TOP_P = "local_top_p"
    }
}
