package com.khayom1.missminutes.ai

import android.content.Context
import java.net.URI

enum class AiRuntimeMode { API, LOCAL }

data class AiRuntimeConfig(
    val mode: AiRuntimeMode = AiRuntimeMode.API,
    val providerName: String = "DeepSeek",
    val baseUrl: String = "https://api.deepseek.com",
    val model: String = "deepseek-chat"
) {
    fun validate() {
        require(providerName.isNotBlank() && providerName.length <= 80)
        require(model.isNotBlank() && model.length <= 200)
        require(baseUrl.length in 8..512)
        val uri = URI(baseUrl.trim())
        require(uri.userInfo == null && uri.fragment == null && uri.query == null)
        val host = uri.host?.lowercase() ?: throw IllegalArgumentException("Provider URL must include a host.")
        val localHost = host == "localhost" || host == "::1" || host == "127.0.0.1" ||
            host.startsWith("10.") || host.startsWith("192.168.") ||
            host.matches(Regex("""^172\.(1[6-9]|2[0-9]|3[01])\..+""")) || host.endsWith(".local")
        require(uri.scheme == "https" || (uri.scheme == "http" && localHost)) {
            "Use HTTPS. HTTP is allowed only for a local/private network AI server."
        }
        require(uri.port == -1 || uri.port in 1..65535)
    }

    val usesLocalHttp: Boolean
        get() = runCatching { URI(baseUrl).host?.let { it == "localhost" || it == "127.0.0.1" || it == "::1" || it.startsWith("192.168.") || it.startsWith("10.") } == true }.getOrDefault(false)
}

/** Non-secret routing preferences. API credentials are stored separately using Android Keystore. */
class AndroidAiRuntimeConfigStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun load(): AiRuntimeConfig {
        val mode = runCatching {
            AiRuntimeMode.valueOf(preferences.getString(KEY_MODE, AiRuntimeMode.API.name) ?: AiRuntimeMode.API.name)
        }.getOrDefault(AiRuntimeMode.API)
        return AiRuntimeConfig(
            mode = mode,
            providerName = preferences.getString(KEY_PROVIDER, "DeepSeek") ?: "DeepSeek",
            baseUrl = preferences.getString(KEY_URL, "https://api.deepseek.com") ?: "https://api.deepseek.com",
            model = preferences.getString(KEY_MODEL, "deepseek-chat") ?: "deepseek-chat"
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
            .commit()) { "AI settings could not be saved." }
    }

    companion object {
        private const val PREFERENCES = "miss_minutes_ai_runtime"
        private const val KEY_MODE = "mode"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_URL = "base_url"
        private const val KEY_MODEL = "model"
    }
}
