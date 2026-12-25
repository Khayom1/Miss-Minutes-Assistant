package com.khayom1.missminutes.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Validate Unicode before provider calls or tool admission, without rewriting the text. */
internal fun requireAiRequestUnicode(request: AiRequest) {
    val validMessages = request.messages.all { message ->
        AiUnicode.isScalarText(message.content) &&
            (message.toolCallId == null || AiUnicode.isScalarText(message.toolCallId)) &&
            (message.name == null || AiUnicode.isScalarText(message.name)) &&
            message.toolCalls.all { AiStrictJson.isObject(it.arguments, 32) }
    }
    if (!validMessages || request.tools.any {
            !AiUnicode.isScalarText(it.description) ||
                !AiStrictJson.isObject(it.parameters.toString(), 32)
        }) throw AiProviderException.InvalidResponse()
}

internal fun validatedToolArguments(call: AiToolCall): JsonObject {
    if (!AiStrictJson.isObject(call.arguments, 32)) throw AiProviderException.InvalidResponse()
    return try {
        Json.parseToJsonElement(call.arguments) as? JsonObject
            ?: throw AiProviderException.InvalidResponse()
    } catch (error: AiProviderException) {
        throw error
    } catch (error: Exception) {
        throw AiProviderException.InvalidResponse(error)
    }
}

internal fun requireAiCompletionUnicode(completion: AiCompletion) {
    if (!AiUnicode.isScalarText(completion.content) || !AiUnicode.isScalarText(completion.model)) {
        throw AiProviderException.InvalidResponse()
    }
}
