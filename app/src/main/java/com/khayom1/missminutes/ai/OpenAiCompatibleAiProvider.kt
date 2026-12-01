package com.khayom1.missminutes.ai

import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Client for providers that implement the OpenAI Chat Completions wire protocol.
 * This intentionally supports a documented compatibility standard, not every
 * vendor-specific API protocol.
 */
class OpenAiCompatibleAiProvider(
    private val configSource: () -> AiRuntimeConfig,
    private val apiKeySource: suspend () -> String?,
    private val transport: AiHttpTransport,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false }
) : AiProvider {
    override suspend fun complete(request: AiRequest): AiCompletion {
        val config = withContext(Dispatchers.IO) { configSource() }
        try {
            config.validate()
        } catch (error: IllegalArgumentException) {
            throw AiProviderException.InvalidConfiguration(error.message ?: "Provider settings are invalid.")
        }

        val key = withContext(Dispatchers.IO) { apiKeySource() }?.trim().orEmpty()
        if (key.isBlank() && !config.usesLocalHttp) throw AiProviderException.MissingApiKey()

        val payload = buildJsonObject {
            put("model", config.model)
            put("max_tokens", request.maxOutputTokens)
            put("stream", false)
            putJsonArray("messages") {
                request.messages.forEach { message ->
                    add(buildJsonObject {
                        put("role", message.role.wireValue)
                        if (message.content.isNotBlank()) put("content", message.content)
                        message.toolCallId?.let { put("tool_call_id", it) }
                        message.name?.let { put("name", it) }
                        if (message.toolCalls.isNotEmpty()) {
                            putJsonArray("tool_calls") {
                                message.toolCalls.forEach { call ->
                                    add(buildJsonObject {
                                        put("id", call.id)
                                        put("type", "function")
                                        putJsonObject("function") {
                                            put("name", call.name)
                                            put("arguments", call.arguments)
                                        }
                                    })
                                }
                            }
                        }
                    })
                }
            }
            if (request.tools.isNotEmpty()) {
                putJsonArray("tools") {
                    request.tools.forEach { tool ->
                        add(buildJsonObject {
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parameters)
                            }
                        })
                    }
                }
                put("tool_choice", "auto")
            }
        }

        val base = config.baseUrl.trim().trimEnd('/')
        val path = config.apiPath.trim()
        var endpoint = if (base.endsWith(path)) base else "$base$path"
        if (key.isNotBlank() && config.apiKeyQueryParameter.isNotBlank()) {
            val separator = if (endpoint.contains('?')) '&' else '?'
            endpoint += separator + URLEncoder.encode(config.apiKeyQueryParameter, "UTF-8") +
                "=" + URLEncoder.encode(key, "UTF-8")
        }
        val headers = linkedMapOf("Content-Type" to "application/json")
        json.parseToJsonElement(config.apiExtraHeadersJson).jsonObject.forEach { (name, value) ->
            headers[name] = value.jsonPrimitive.content
        }
        if (key.isNotBlank() && config.apiKeyHeader.isNotBlank()) {
            headers[config.apiKeyHeader] = config.apiKeyPrefix + key
        }
        val response = try {
            transport.post(endpoint, headers, payload.toString())
        } catch (error: AiProviderException) {
            throw error
        } catch (error: IOException) {
            throw mapAiTransportIOException(error)
        }

        when (response.statusCode) {
            200 -> Unit
            401, 403 -> throw AiProviderException.InvalidApiKey()
            408 -> throw AiProviderException.Timeout()
            429 -> throw AiProviderException.RateLimited()
            in 500..599 -> throw AiProviderException.Unavailable()
            in 400..499 -> throw AiProviderException.ProviderRejected(response.statusCode)
            else -> throw AiProviderException.InvalidResponse()
        }
        if (response.body.length > MAX_RESPONSE_BODY_CHARS) throw AiProviderException.InvalidResponse()

        val root = try {
            json.parseToJsonElement(response.body).jsonObject
        } catch (error: Exception) {
            throw AiProviderException.InvalidResponse(error)
        }
        val choices = root["choices"] as? JsonArray ?: throw AiProviderException.InvalidResponse()
        val message = choices.firstOrNull()?.let { choice ->
            (choice as? JsonObject)?.get("message") as? JsonObject
        } ?: throw AiProviderException.InvalidResponse()

        val content = extractContent(message["content"])
        val toolCalls = decodeToolCalls(message["tool_calls"])
        if (content.length > MAX_RESPONSE_CHARS || (content.isBlank() && toolCalls.isEmpty())) {
            throw AiProviderException.InvalidResponse()
        }
        val actualModel = (root["model"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: config.model
        return AiCompletion(content.trim(), actualModel, toolCalls)
    }

    private fun extractContent(value: kotlinx.serialization.json.JsonElement?): String = when (value) {
        is JsonPrimitive -> value.contentOrNull.orEmpty()
        is JsonArray -> value.mapNotNull { part ->
            (part as? JsonObject)?.get("text")?.let { (it as? JsonPrimitive)?.contentOrNull }
        }.joinToString("")
        else -> ""
    }

    private fun decodeToolCalls(value: kotlinx.serialization.json.JsonElement?): List<AiToolCall> {
        if (value == null) return emptyList()
        val entries = try { value.jsonArray } catch (error: Exception) {
            throw AiProviderException.InvalidResponse(error)
        }
        if (entries.size > MAX_TOOL_CALLS) throw AiProviderException.InvalidResponse()
        return entries.map { item ->
            try {
                val call = item.jsonObject
                require(call["type"]?.jsonPrimitive?.content == "function")
                val function = call["function"]!!.jsonObject
                val id = call["id"]!!.jsonPrimitive.content
                val name = function["name"]!!.jsonPrimitive.content
                val arguments = function["arguments"]!!.jsonPrimitive.content
                json.parseToJsonElement(arguments).jsonObject
                AiToolCall(id, name, arguments)
            } catch (error: Exception) {
                throw AiProviderException.InvalidResponse(error)
            }
        }
    }

    private companion object {
        const val MAX_RESPONSE_CHARS = 128_000
        const val MAX_RESPONSE_BODY_CHARS = 1_048_576
        const val MAX_TOOL_CALLS = 4
    }
}
