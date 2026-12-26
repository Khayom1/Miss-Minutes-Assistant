package com.khayom1.missminutes.ai

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Configurable OpenAI Chat Completions-compatible endpoint.
 *
 * This deliberately supports the common compatibility protocol rather than
 * pretending every vendor has the same native API. Gemini and Anthropic need
 * their own adapters; users can still connect compatible gateways and custom
 * endpoints here.
 */
data class OpenAiCompatibleConfig(
    val endpoint: String,
    val model: String,
    val apiKey: String?,
    val apiKeyHeader: String = "Authorization",
    val apiKeyPrefix: String = "Bearer "
) {
    init {
        require(model.isNotBlank() && model.length <= 160)
        require(apiKeyHeader.matches(Regex("^[A-Za-z0-9-]{1,64}$")))
        require(apiKeyPrefix.length <= 32)
        require(isAllowedAiEndpoint(endpoint)) {
            "Use HTTPS, or HTTP only for localhost/on-device endpoints."
        }
        require(apiKey == null || apiKey.length <= 512)
    }
}

fun isLoopbackAiEndpoint(raw: String): Boolean = runCatching {
    val uri = URI(raw.trim())
    uri.scheme.equals("http", ignoreCase = true) &&
        uri.host?.lowercase() in setOf("localhost", "127.0.0.1", "::1")
}.getOrDefault(false)

fun isAllowedAiEndpoint(raw: String): Boolean = runCatching {
    val uri = URI(raw.trim())
    val scheme = uri.scheme?.lowercase()
    val host = uri.host?.lowercase()
    uri.isAbsolute && uri.userInfo == null && uri.query == null && uri.fragment == null &&
        !host.isNullOrBlank() && uri.port in -1..65535 &&
        (scheme == "https" || (scheme == "http" && host in setOf("localhost", "127.0.0.1", "::1")))
}.getOrDefault(false)

fun interface AiApiKeySource {
    suspend fun currentApiKey(): String?
}

class OpenAiCompatibleProvider(
    private val config: OpenAiCompatibleConfig,
    private val keySource: AiApiKeySource,
    private val transport: AiHttpTransport,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : AiProvider {
    override suspend fun complete(request: AiRequest): AiCompletion {
        val key = config.apiKey ?: withContext(Dispatchers.IO) { keySource.currentApiKey() }
        if (config.apiKeyHeader.equals("Authorization", ignoreCase = true) && key.isNullOrBlank() && !isLoopbackAiEndpoint(config.endpoint)) {
            throw AiProviderException.MissingApiKey()
        }
        val payload = buildJsonObject {
            put("model", config.model)
            put("stream", false)
            put("max_tokens", request.maxOutputTokens)
            put("messages", buildJsonArray {
                request.messages.forEach { message ->
                    add(buildJsonObject {
                        put("role", message.role.wireValue)
                        if (message.content.isNotBlank()) put("content", message.content)
                        message.toolCallId?.let { put("tool_call_id", it) }
                        message.name?.let { put("name", it) }
                        if (message.toolCalls.isNotEmpty()) {
                            put("tool_calls", buildJsonArray {
                                message.toolCalls.forEach { call ->
                                    add(buildJsonObject {
                                        put("id", call.id)
                                        put("type", "function")
                                        put("function", buildJsonObject {
                                            put("name", call.name)
                                            put("arguments", call.arguments)
                                        })
                                    })
                                }
                            })
                        }
                    })
                }
            })
            if (request.tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    request.tools.forEach { tool ->
                        add(buildJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parameters)
                            })
                        })
                    }
                })
                put("tool_choice", "auto")
            }
        }
        val headers = buildMap {
            put("Content-Type", "application/json")
            if (!key.isNullOrBlank()) put(config.apiKeyHeader, config.apiKeyPrefix + key)
        }
        val response = transport.post(config.endpoint.trim(), headers, payload.toString())
        when (response.statusCode) {
            200 -> Unit
            401, 403 -> throw AiProviderException.InvalidApiKey()
            408 -> throw AiProviderException.Timeout()
            429 -> throw AiProviderException.RateLimited()
            in 500..599 -> throw AiProviderException.Unavailable()
            in 400..499 -> throw AiProviderException.ProviderRejected(response.statusCode)
            else -> throw AiProviderException.InvalidResponse()
        }
        if (response.body.length > 64 * 1024) throw AiProviderException.InvalidResponse()
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { throw AiProviderException.InvalidResponse(it) }
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiProviderException.InvalidResponse()
        val message = choice["message"]?.jsonObject ?: throw AiProviderException.InvalidResponse()
        val content = message["content"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val calls = message["tool_calls"]?.jsonArray.orEmpty().map { item ->
            val call = item.jsonObject
            val function = call["function"]?.jsonObject ?: throw AiProviderException.InvalidResponse()
            val id = call["id"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{1,128}$")) }
                ?: throw AiProviderException.InvalidResponse()
            val name = function["name"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{1,64}$")) }
                ?: throw AiProviderException.InvalidResponse()
            val arguments = function["arguments"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.length in 2..2_000 }
                ?: throw AiProviderException.InvalidResponse()
            runCatching { json.parseToJsonElement(arguments).jsonObject }
                .getOrElse { throw AiProviderException.InvalidResponse(it) }
            AiToolCall(id, name, arguments)
        }
        if (calls.size > 4 || (content.isEmpty() && calls.isEmpty()) || content.length > 64_000) {
            throw AiProviderException.InvalidResponse()
        }
        if (calls.any { call -> request.tools.none { it.name == call.name } }) {
            throw AiProviderException.InvalidResponse()
        }
        return AiCompletion(
            content = content,
            model = root["model"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: config.model,
            toolCalls = calls
        )
    }
}
