package com.khayom1.missminutes.ai

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A bounded provider/tool loop. Tool names must come from the request's connected catalog. */
data class AiToolExecutionResult(val content: String)

fun interface AiToolExecutor {
    suspend fun execute(call: AiToolCall): AiToolExecutionResult
}

class AiToolExecutionLoop(
    private val provider: AiProvider,
    private val executor: AiToolExecutor,
    private val maxToolRounds: Int = 2,
    private val maxToolCalls: Int = 4
) {
    init {
        require(maxToolRounds in 1..4)
        require(maxToolCalls in 1..8)
    }

    suspend fun complete(request: AiRequest): AiCompletion {
        requireAiRequestUnicode(request)
        val allowedNames = request.tools.map { it.name }.toSet()
        val sideEffectNames = request.tools.filter { it.sideEffect }.map { it.name }.toSet()
        val messages = request.messages.toMutableList()
        val seenCallIds = mutableSetOf<String>()
        val seenActionFingerprints = mutableSetOf<String>()
        var completion = provider.complete(request)
        var executedCalls = 0
        var rounds = 0

        while (completion.toolCalls.isNotEmpty()) {
            requireAiCompletionUnicode(completion)
            if (request.tools.isEmpty() || rounds >= maxToolRounds) {
                throw AiProviderException.InvalidResponse()
            }
            val calls = completion.toolCalls
            if (calls.size > 4 ||
                calls.map { it.id }.distinct().size != calls.size ||
                calls.any { it.id in seenCallIds || it.name !in allowedNames } ||
                executedCalls + calls.size > maxToolCalls ||
                messages.size + 1 + calls.size > MAX_MESSAGES
            ) {
                throw AiProviderException.InvalidResponse()
            }

            // Validate every call in the round before any tool can execute.
            val parsedArguments = calls.map(::validatedToolArguments)
            val actionFingerprints = calls.zip(parsedArguments)
                .filter { (call, _) -> call.name in sideEffectNames }
                .map { (call, arguments) -> actionFingerprint(call, arguments) }
            if (actionFingerprints.distinct().size != actionFingerprints.size ||
                actionFingerprints.any { it in seenActionFingerprints }) {
                throw AiProviderException.InvalidResponse()
            }

            val baseCharacters = messages.sumOf { it.content.length } + completion.content.length
            if (completion.content.length > MAX_MESSAGE_CONTENT_CHARACTERS ||
                baseCharacters > MAX_MESSAGE_CHARACTERS
            ) {
                throw AiProviderException.InvalidResponse()
            }
            var remainingCharacters = MAX_MESSAGE_CHARACTERS - baseCharacters
            // Reject before invoking even the first tool if its complete round
            // cannot reserve space for a meaningful result for every call.
            if (remainingCharacters < calls.size * MIN_TOOL_RESULT_CHARACTERS) {
                throw AiProviderException.InvalidResponse()
            }

            seenCallIds += calls.map { it.id }
            seenActionFingerprints += actionFingerprints
            messages += AiMessage(
                role = AiRole.ASSISTANT,
                content = completion.content,
                toolCalls = calls
            )
            for ((index, call) in calls.withIndex()) {
                val result = try {
                    executor.execute(call).content
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    "TOOL_EXECUTION_FAILED: The action could not be completed safely."
                }
                // A tool may have completed before returning invalid data. Do not
                // replay it or ask the provider for another action on this response.
                if (result.length > MAX_RAW_TOOL_RESULT_CHARACTERS || !AiUnicode.isScalarText(result)) {
                    throw AiProviderException.InvalidResponse()
                }
                val candidate = result.trim().ifBlank {
                    "TOOL_EXECUTION_FAILED: The action returned no result."
                }
                val reservedForLater = (calls.lastIndex - index) * MIN_TOOL_RESULT_CHARACTERS
                val available = minOf(MAX_TOOL_RESULT_CHARACTERS, remainingCharacters - reservedForLater)
                val safeResult = boundedPrefix(candidate, available)
                if (safeResult.isBlank()) throw AiProviderException.InvalidResponse()
                remainingCharacters -= safeResult.length
                messages += AiMessage(
                    role = AiRole.TOOL,
                    content = safeResult,
                    toolCallId = call.id,
                    name = call.name
                )
                executedCalls++
            }

            completion = provider.complete(request.copy(messages = messages.toList()))
            rounds++
        }
        // Empty content is allowed in intermediate tool-call responses only.
        requireAiCompletionUnicode(completion)
        if (completion.content.isBlank() || completion.content.length > MAX_MESSAGE_CONTENT_CHARACTERS) {
            throw AiProviderException.InvalidResponse()
        }
        return completion
    }

    private fun boundedPrefix(value: String, limit: Int): String {
        if (value.length <= limit) return value
        val end = if (limit > 0 && value[limit - 1].isHighSurrogate() && value[limit].isLowSurrogate()) {
            limit - 1
        } else {
            limit
        }
        return value.take(end)
    }

    private fun actionFingerprint(call: AiToolCall, arguments: JsonObject): String =
        call.name + ":" + canonicalizeArguments(arguments)

    private fun canonicalizeArguments(element: JsonElement): String = when (element) {
        is JsonObject -> element.entries
            .sortedBy { it.key }
            .joinToString(prefix = "{", postfix = "}") { (key, value) ->
                JsonPrimitive(key).toString() + ":" + canonicalizeArguments(value)
            }
        is JsonArray -> element.joinToString(prefix = "[", postfix = "]") {
            canonicalizeArguments(it)
        }
        else -> element.toString()
    }

    private companion object {
        const val MAX_MESSAGES = 32
        const val MAX_MESSAGE_CHARACTERS = 20_000
        const val MAX_MESSAGE_CONTENT_CHARACTERS = 8_000
        // Enough for both built-in failure descriptions, before executing any call.
        const val MIN_TOOL_RESULT_CHARACTERS = 80
        const val MAX_TOOL_RESULT_CHARACTERS = 1_000
        const val MAX_RAW_TOOL_RESULT_CHARACTERS = 128_000
    }
}
