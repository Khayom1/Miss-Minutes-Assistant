package com.khayom1.missminutes.ai

import android.content.Context
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

enum class AiRuntimeMode { API, LOCAL }
enum class AiApiProtocol { OPENAI_CHAT, CUSTOM_JSON }
enum class AiCustomToolCallFormat { OPENAI, ANTHROPIC, GEMINI }
enum class AiLocalBackend { AUTO, CPU, GPU }

data class AiRuntimeConfig(
    val mode: AiRuntimeMode = AiRuntimeMode.API,
    val providerName: String = "DeepSeek",
    val baseUrl: String = "https://api.deepseek.com",
    val model: String = "deepseek-chat",
    val apiPath: String = "/chat/completions",
    val apiKeyHeader: String = "Authorization",
    val apiKeyPrefix: String = "Bearer ",
    val apiExtraHeadersJson: String = "{}",
    val apiKeyQueryParameter: String = "",
    val customRequestTemplate: String = """{"model":{{model}},"messages":{{messages_json}},"max_tokens":{{max_tokens}}}""",
    val customResponsePath: String = "choices.0.message.content",
    val customToolCallsPath: String = "choices.0.message.tool_calls",
    val customToolCallFormat: AiCustomToolCallFormat = AiCustomToolCallFormat.OPENAI,
    val apiProtocol: AiApiProtocol = AiApiProtocol.OPENAI_CHAT,
    val localBackend: AiLocalBackend = AiLocalBackend.CPU,
    val allowRiskyLocalModels: Boolean = false,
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
            require(apiPath.none { it == '\r' || it == '\n' || it == '#' })
            require(apiKeyHeader.isNotBlank() || apiProtocol == AiApiProtocol.CUSTOM_JSON || apiKeyQueryParameter.isNotBlank())
            require(apiKeyHeader.isBlank() || apiKeyHeader.matches(Regex("^[A-Za-z0-9-]{1,64}$")))
            require(apiKeyQueryParameter.isBlank() || apiKeyQueryParameter.matches(Regex("^[A-Za-z0-9_.-]{1,64}$")))
            require(apiExtraHeadersJson.length <= 4_096)
            require(customRequestTemplate.length in 2..12_000)
            require(customResponsePath.matches(Regex("^[A-Za-z0-9_.-]{1,256}$")))
            require(customToolCallsPath.isBlank() || customToolCallsPath.matches(Regex("^[A-Za-z0-9_.-]{1,256}$")))
            require(apiKeyPrefix.length <= 128 && !apiKeyPrefix.contains("\r") && !apiKeyPrefix.contains("\n"))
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
            val headers = try {
                Json.parseToJsonElement(apiExtraHeadersJson).jsonObject
            } catch (error: Exception) {
                throw IllegalArgumentException("Additional HTTP headers must be a valid JSON object.", error)
            }
            require(headers.all { (name, value) ->
                name.matches(Regex("^[A-Za-z0-9-]{1,64}$")) &&
                    value is JsonPrimitive && value.isString &&
                    value.content.length <= 2_048 &&
                    !value.content.contains("\r") &&
                    !value.content.contains("\n")
            }) { "Additional HTTP headers must contain safe string values." }

            if (apiProtocol == AiApiProtocol.CUSTOM_JSON) {
                val sampleTokens = mapOf(
                    "{{model}}" to JsonPrimitive("sample-model").toString(),
                    "{{api_key}}" to JsonPrimitive("sample-api-key").toString(),
                    "{{system_prompt}}" to JsonPrimitive("system").toString(),
                    "{{user_prompt}}" to JsonPrimitive("user").toString(),
                    "{{messages_json}}" to "[]",
                    "{{anthropic_messages_json}}" to "[]",
                    "{{gemini_contents_json}}" to "[]",
                    "{{tools_json}}" to "[]",
                    "{{anthropic_tools_json}}" to "[]",
                    "{{gemini_tools_json}}" to "[]",
                    "{{max_tokens}}" to "256"
                )
                var sampleBody = customRequestTemplate
                sampleTokens.forEach { (token, value) -> sampleBody = sampleBody.replace(token, value) }
                require(!Regex("\\{\\{[a-zA-Z0-9_]+\\}\\}").containsMatchIn(sampleBody)) {
                    "The custom request template contains an unknown token."
                }
                try {
                    Json.parseToJsonElement(sampleBody).jsonObject
                } catch (error: Exception) {
                    throw IllegalArgumentException("The custom request template must produce a valid JSON object. Template tokens must not be wrapped in extra quotes.", error)
                }
            }
        }
        require(localMaxOutputTokens in 1..16_384)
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

    /** Saved provider profiles contain routing settings only; API secrets stay in Android Keystore. */
    @Synchronized
    fun savedProviderProfiles(): List<String> =
        preferences.getStringSet(KEY_PROVIDER_PROFILES, emptySet())
            .orEmpty()
            .sortedBy { it.lowercase(Locale.ROOT) }

    @Synchronized
    fun loadProfile(providerName: String): AiRuntimeConfig? {
        val requested = providerName.trim()
        if (requested.isBlank()) return null
        val storedName = savedProviderProfiles().firstOrNull {
            it.equals(requested, ignoreCase = true)
        } ?: return null
        val prefix = providerProfileKey(storedName)
        fun value(suffix: String, default: String): String =
            preferences.getString("${prefix}_${suffix}", default) ?: default

        return load().copy(
            mode = AiRuntimeMode.API,
            providerName = storedName,
            baseUrl = value("base_url", "https://api.example.com/v1"),
            model = value("model", "your-model"),
            apiPath = value("api_path", "/chat/completions"),
            apiKeyHeader = value("api_key_header", "Authorization"),
            apiKeyPrefix = value("api_key_prefix", "Bearer "),
            apiExtraHeadersJson = value("extra_headers", "{}"),
            apiKeyQueryParameter = value("api_key_query", ""),
            customRequestTemplate = value(
                "request_template",
                """{"model":{{model}},"messages":{{messages_json}},"max_tokens":{{max_tokens}}}"""
            ),
            customResponsePath = value("response_path", "choices.0.message.content"),
            customToolCallsPath = value("tool_calls_path", "choices.0.message.tool_calls"),
            customToolCallFormat = runCatching {
                AiCustomToolCallFormat.valueOf(value("tool_call_format", AiCustomToolCallFormat.OPENAI.name))
            }.getOrDefault(AiCustomToolCallFormat.OPENAI),
            apiProtocol = runCatching {
                AiApiProtocol.valueOf(value("api_protocol", AiApiProtocol.OPENAI_CHAT.name))
            }.getOrDefault(AiApiProtocol.OPENAI_CHAT)
        )
    }

    private fun providerProfileKey(providerName: String): String {
        val normalized = providerName.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
        val suffix = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "$PROFILE_PREFIX$suffix"
    }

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
            apiExtraHeadersJson = preferences.getString(KEY_API_EXTRA_HEADERS, "{}") ?: "{}",
            apiKeyQueryParameter = preferences.getString(KEY_API_KEY_QUERY, "") ?: "",
            customRequestTemplate = preferences.getString(KEY_CUSTOM_REQUEST_TEMPLATE, """{"model":{{model}},"messages":{{messages_json}},"max_tokens":{{max_tokens}}}""")
                ?: """{"model":{{model}},"messages":{{messages_json}},"max_tokens":{{max_tokens}}}""",
            customResponsePath = preferences.getString(KEY_CUSTOM_RESPONSE_PATH, "choices.0.message.content") ?: "choices.0.message.content",
            customToolCallsPath = preferences.getString(KEY_CUSTOM_TOOL_CALLS_PATH, "choices.0.message.tool_calls") ?: "choices.0.message.tool_calls",
            customToolCallFormat = runCatching {
                AiCustomToolCallFormat.valueOf(preferences.getString(KEY_CUSTOM_TOOL_CALL_FORMAT, AiCustomToolCallFormat.OPENAI.name) ?: AiCustomToolCallFormat.OPENAI.name)
            }.getOrDefault(AiCustomToolCallFormat.OPENAI),
            apiProtocol = runCatching {
                AiApiProtocol.valueOf(preferences.getString(KEY_API_PROTOCOL, AiApiProtocol.OPENAI_CHAT.name) ?: AiApiProtocol.OPENAI_CHAT.name)
            }.getOrDefault(AiApiProtocol.OPENAI_CHAT),
            localBackend = backend,
            allowRiskyLocalModels = preferences.getBoolean(KEY_ALLOW_RISKY_LOCAL_MODELS, false),
            localMaxOutputTokens = preferences.getInt(KEY_LOCAL_MAX_OUTPUT, 256),
            localTemperature = preferences.getString(KEY_LOCAL_TEMPERATURE, "0.7")?.toDoubleOrNull() ?: 0.7,
            localTopK = preferences.getInt(KEY_LOCAL_TOP_K, 32),
            localTopP = preferences.getString(KEY_LOCAL_TOP_P, "0.9")?.toDoubleOrNull() ?: 0.9
        )
    }

    @Synchronized
    fun save(config: AiRuntimeConfig) {
        config.validate()
        val editor = preferences.edit()
            .putString(KEY_MODE, config.mode.name)
            .putString(KEY_PROVIDER, config.providerName.trim())
            .putString(KEY_URL, config.baseUrl.trim().trimEnd('/'))
            .putString(KEY_MODEL, config.model.trim())
            .putString(KEY_API_PATH, config.apiPath.trim())
            .putString(KEY_API_KEY_HEADER, config.apiKeyHeader.trim())
            .putString(KEY_API_KEY_PREFIX, config.apiKeyPrefix)
            .putString(KEY_API_EXTRA_HEADERS, config.apiExtraHeadersJson)
            .putString(KEY_API_KEY_QUERY, config.apiKeyQueryParameter)
            .putString(KEY_CUSTOM_REQUEST_TEMPLATE, config.customRequestTemplate)
            .putString(KEY_CUSTOM_RESPONSE_PATH, config.customResponsePath)
            .putString(KEY_CUSTOM_TOOL_CALLS_PATH, config.customToolCallsPath)
            .putString(KEY_CUSTOM_TOOL_CALL_FORMAT, config.customToolCallFormat.name)
            .putString(KEY_API_PROTOCOL, config.apiProtocol.name)
            .putString(KEY_LOCAL_BACKEND, config.localBackend.name)
            .putBoolean(KEY_ALLOW_RISKY_LOCAL_MODELS, config.allowRiskyLocalModels)
            .putInt(KEY_LOCAL_MAX_OUTPUT, config.localMaxOutputTokens)
            .putString(KEY_LOCAL_TEMPERATURE, config.localTemperature.toString())
            .putInt(KEY_LOCAL_TOP_K, config.localTopK)
            .putString(KEY_LOCAL_TOP_P, config.localTopP.toString())

        if (config.mode == AiRuntimeMode.API && config.providerName.isNotBlank()) {
            val name = config.providerName.trim()
            val prefix = providerProfileKey(name)
            editor
                .putString("${prefix}_provider_name", name)
                .putString("${prefix}_base_url", config.baseUrl.trim().trimEnd('/'))
                .putString("${prefix}_model", config.model.trim())
                .putString("${prefix}_api_path", config.apiPath.trim())
                .putString("${prefix}_api_key_header", config.apiKeyHeader.trim())
                .putString("${prefix}_api_key_prefix", config.apiKeyPrefix)
                .putString("${prefix}_extra_headers", config.apiExtraHeadersJson)
                .putString("${prefix}_api_key_query", config.apiKeyQueryParameter)
                .putString("${prefix}_request_template", config.customRequestTemplate)
                .putString("${prefix}_response_path", config.customResponsePath)
                .putString("${prefix}_tool_calls_path", config.customToolCallsPath)
                .putString("${prefix}_tool_call_format", config.customToolCallFormat.name)
                .putString("${prefix}_api_protocol", config.apiProtocol.name)

            val names = savedProviderProfiles()
                .filterNot { it.equals(name, ignoreCase = true) }
                .toMutableSet()
                .apply { add(name) }
            editor.putStringSet(KEY_PROVIDER_PROFILES, names)
        }
        check(editor.commit()) { "AI settings could not be saved." }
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
        private const val KEY_API_EXTRA_HEADERS = "api_extra_headers"
        private const val KEY_API_KEY_QUERY = "api_key_query"
        private const val KEY_CUSTOM_REQUEST_TEMPLATE = "custom_request_template"
        private const val KEY_CUSTOM_RESPONSE_PATH = "custom_response_path"
        private const val KEY_CUSTOM_TOOL_CALLS_PATH = "custom_tool_calls_path"
        private const val KEY_CUSTOM_TOOL_CALL_FORMAT = "custom_tool_call_format"
        private const val KEY_API_PROTOCOL = "api_protocol"
        private const val KEY_PROVIDER_PROFILES = "saved_provider_profiles"
        private const val PROFILE_PREFIX = "provider_profile"
        private const val KEY_LOCAL_BACKEND = "local_backend"
        private const val KEY_ALLOW_RISKY_LOCAL_MODELS = "allow_risky_local_models"
        private const val KEY_LOCAL_MAX_OUTPUT = "local_max_output"
        private const val KEY_LOCAL_TEMPERATURE = "local_temperature"
        private const val KEY_LOCAL_TOP_K = "local_top_k"
        private const val KEY_LOCAL_TOP_P = "local_top_p"
    }
}
