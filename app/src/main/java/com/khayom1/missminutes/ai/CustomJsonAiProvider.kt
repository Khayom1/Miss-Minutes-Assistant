package com.khayom1.missminutes.ai

import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 * Configurable JSON-over-HTTPS adapter for providers whose request/response JSON
 * differs from OpenAI Chat Completions. The user supplies a JSON body template
 * and a response path; secrets remain in the encrypted credential store.
 *
 * Template tokens (inserted as correctly escaped JSON values):
 * {{model}}, {{api_key}}, {{system_prompt}}, {{user_prompt}},
 * {{messages_json}}, {{anthropic_messages_json}}, {{gemini_contents_json}},
 * {{tools_json}}, {{max_tokens}}.
 */
class CustomJsonAiProvider(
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

        val openAiMessages = buildJsonArray {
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
        val anthropicMessages = buildJsonArray {
            request.messages.filter { it.role != AiRole.SYSTEM }.forEach { message ->
                add(buildJsonObject {
                    put("role", if (message.role == AiRole.ASSISTANT) "assistant" else "user")
                    putJsonArray("content") {
                        if (message.role == AiRole.TOOL) {
                            add(buildJsonObject {
                                put("type", "tool_result")
                                put("tool_use_id", message.toolCallId.orEmpty())
                                put("content", message.content)
                            })
                        } else {
                            if (message.content.isNotBlank()) {
                                add(buildJsonObject { put("type", "text"); put("text", message.content) })
                            }
                            message.toolCalls.forEach { call ->
                                add(buildJsonObject {
                                    put("type", "tool_use")
                                    put("id", call.id)
                                    put("name", call.name)
                                    put("input", json.parseToJsonElement(call.arguments))
                                })
                            }
                        }
                    }
                })
            }
        }
        val geminiContents = buildJsonArray {
            request.messages.filter { it.role != AiRole.SYSTEM }.forEach { message ->
                add(buildJsonObject {
                    put("role", if (message.role == AiRole.ASSISTANT) "model" else "user")
                    putJsonArray("parts") {
                        if (message.role == AiRole.TOOL) {
                            add(buildJsonObject {
                                putJsonObject("functionResponse") {
                                    put("name", message.name.orEmpty())
                                    putJsonObject("response") { put("result", message.content) }
                                }
                            })
                        } else {
                            if (message.content.isNotBlank()) add(buildJsonObject { put("text", message.content) })
                            message.toolCalls.forEach { call ->
                                add(buildJsonObject {
                                    putJsonObject("functionCall") {
                                        put("name", call.name)
                                        put("args", json.parseToJsonElement(call.arguments))
                                    }
                                })
                            }
                        }
                    }
                })
            }
        }
        val tools = buildJsonArray {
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
        val anthropicTools = buildJsonArray {
            request.tools.forEach { tool ->
                add(buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("input_schema", tool.parameters)
                })
            }
        }
        val geminiTools = buildJsonArray {
            if (request.tools.isNotEmpty()) {
                add(buildJsonObject {
                    putJsonArray("functionDeclarations") {
                        request.tools.forEach { tool ->
                            add(buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parameters)
                            })
                        }
                    }
                })
            }
        }
        val systemPrompt = request.messages.firstOrNull { it.role == AiRole.SYSTEM }?.content.orEmpty()
        val userPrompt = request.messages.lastOrNull { it.role == AiRole.USER }?.content.orEmpty()
        val replacements = mapOf(
            "{{model}}" to JsonPrimitive(config.model).toString(),
            "{{api_key}}" to JsonPrimitive(key).toString(),
            "{{system_prompt}}" to JsonPrimitive(systemPrompt).toString(),
            "{{user_prompt}}" to JsonPrimitive(userPrompt).toString(),
            "{{messages_json}}" to openAiMessages.toString(),
            "{{anthropic_messages_json}}" to anthropicMessages.toString(),
            "{{gemini_contents_json}}" to geminiContents.toString(),
            "{{tools_json}}" to tools.toString(),
            "{{anthropic_tools_json}}" to anthropicTools.toString(),
            "{{gemini_tools_json}}" to geminiTools.toString(),
            "{{max_tokens}}" to request.maxOutputTokens.toString()
        )
        var body = config.customRequestTemplate
        replacements.forEach { (token, value) -> body = body.replace(token, value) }
        if (Regex("\\{\\{[a-zA-Z0-9_]+\\}\\}").containsMatchIn(body)) {
            throw AiProviderException.InvalidConfiguration("The custom JSON template contains an unknown template token.")
        }
        try {
            json.parseToJsonElement(body).jsonObject
        } catch (error: Exception) {
            throw AiProviderException.InvalidConfiguration("The custom request template must produce a valid JSON object.")
        }

        val headers = linkedMapOf("Content-Type" to "application/json")
        try {
            val extras = json.parseToJsonElement(config.apiExtraHeadersJson).jsonObject
            extras.forEach { (name, value) ->
                require(name.matches(Regex("^[A-Za-z0-9-]{1,64}$")))
                require(value is JsonPrimitive && value.isString)
                require(value.content.length <= 2_048 && !value.content.contains("\r") && !value.content.contains("\n"))
                headers[name] = value.content
            }
        } catch (error: Exception) {
            throw AiProviderException.InvalidConfiguration("Additional HTTP headers must be a JSON object containing safe string values.")
        }
        if (key.isNotBlank() && config.apiKeyHeader.isNotBlank()) {
            headers[config.apiKeyHeader] = config.apiKeyPrefix + key
        }

        val base = config.baseUrl.trim().trimEnd('/')
        val path = config.apiPath.trim().replace("{{model}}", URLEncoder.encode(config.model, "UTF-8"))
        var endpoint = if (base.endsWith(path.substringBefore('?'))) base + path.substring(path.substringBefore('?').length) else "$base$path"
        if (key.isNotBlank() && config.apiKeyQueryParameter.isNotBlank()) {
            val separator = if (endpoint.contains('?')) '&' else '?'
            endpoint += separator + URLEncoder.encode(config.apiKeyQueryParameter, "UTF-8") +
                "=" + URLEncoder.encode(key, "UTF-8")
        }
        val response = try {
            transport.post(endpoint, headers, body)
        } catch (error: AiProviderException) {
            throw error
        } catch (error: IOException) {
            throw mapAiTransportIOException(error)
        }

        when (response.statusCode) {
            in 200..299 -> Unit
            401, 403 -> throw AiProviderException.InvalidApiKey()
            408 -> throw AiProviderException.Timeout()
            429 -> throw AiProviderException.RateLimited()
            in 500..599 -> throw AiProviderException.Unavailable()
            in 400..499 -> throw AiProviderException.ProviderRejected(response.statusCode)
            else -> throw AiProviderException.InvalidResponse()
        }
        if (response.body.length > MAX_RESPONSE_BODY_CHARS) throw AiProviderException.InvalidResponse()

        val root = try {
            json.parseToJsonElement(response.body)
        } catch (error: Exception) {
            throw AiProviderException.InvalidResponse(error)
        }
        val contentValue = resolvePath(root, config.customResponsePath)
            ?: throw AiProviderException.InvalidResponse()
        val content = extractText(contentValue)
        val toolCalls = if (config.customToolCallsPath.isBlank()) emptyList() else {
            resolvePath(root, config.customToolCallsPath)?.let { decodeToolCalls(it, config.customToolCallFormat) }.orEmpty()
        }
        if (content.length > MAX_RESPONSE_CHARS || (content.isBlank() && toolCalls.isEmpty())) {
            throw AiProviderException.InvalidResponse()
        }
        return AiCompletion(content.trim(), config.model, toolCalls)
    }

    private fun resolvePath(root: JsonElement, path: String): JsonElement? {
        var current: JsonElement = root
        for (segment in path.split('.')) {
            current = when (val value = current) {
                is JsonObject -> value[segment] ?: return null
                is JsonArray -> segment.toIntOrNull()?.let { value.getOrNull(it) } ?: return null
                else -> return null
            }
        }
        return current
    }

    private fun extractText(value: JsonElement): String = when (value) {
        is JsonPrimitive -> value.contentOrNull.orEmpty()
        is JsonArray -> value.mapNotNull { part ->
            when (part) {
                is JsonPrimitive -> part.contentOrNull
                is JsonObject -> part["text"]?.let { (it as? JsonPrimitive)?.contentOrNull }
                else -> null
            }
        }.joinToString("")
        else -> ""
    }

    private fun decodeToolCalls(value: JsonElement, format: AiCustomToolCallFormat): List<AiToolCall> {
        val entries = try { value.jsonArray } catch (error: Exception) {
            throw AiProviderException.InvalidResponse(error)
        }
        val calls = entries.mapIndexedNotNull { index, item ->
            try {
                val call = item.jsonObject
                when (format) {
                    AiCustomToolCallFormat.OPENAI -> {
                        val function = call["function"]!!.jsonObject
                        val arguments = function["arguments"]!!.jsonPrimitive.content
                        json.parseToJsonElement(arguments).jsonObject
                        AiToolCall(call["id"]!!.jsonPrimitive.content, function["name"]!!.jsonPrimitive.content, arguments)
                    }
                    AiCustomToolCallFormat.ANTHROPIC -> {
                        if (call["type"]?.jsonPrimitive?.content != "tool_use") return@mapIndexedNotNull null
                        val input = call["input"]!!.jsonObject
                        AiToolCall(call["id"]!!.jsonPrimitive.content, call["name"]!!.jsonPrimitive.content, input.toString())
                    }
                    AiCustomToolCallFormat.GEMINI -> {
                        val function = call["functionCall"]?.jsonObject ?: return@mapIndexedNotNull null
                        val args = function["args"]?.jsonObject ?: JsonObject(emptyMap())
                        AiToolCall("gemini_tool_$index", function["name"]!!.jsonPrimitive.content, args.toString())
                    }
                }
            } catch (error: Exception) {
                throw AiProviderException.InvalidResponse(error)
            }
        }
        if (calls.size > MAX_TOOL_CALLS) throw AiProviderException.InvalidResponse()
        return calls
    }

    private companion object {
        const val MAX_RESPONSE_CHARS = 128_000
        const val MAX_RESPONSE_BODY_CHARS = 1_048_576
        const val MAX_TOOL_CALLS = 4
    }
}
