package com.khayom1.missminutes.ai

import java.io.IOException
import kotlinx.coroutines.CancellationException

interface LocalInferenceRuntime {
    fun isAvailable(): Boolean

    suspend fun generate(messages: List<AiMessage>, maxOutputTokens: Int): String

    /** Local tool execution must return through the shared approval-gated dispatcher. */
    suspend fun complete(request: AiRequest): AiCompletion {
        if (request.tools.isNotEmpty() ||
            request.messages.any { it.role == AiRole.TOOL || it.toolCalls.isNotEmpty() }
        ) throw AiProviderException.Unavailable()
        return AiCompletion(
            content = generate(request.messages, request.maxOutputTokens),
            model = "local"
        )
    }
}

class OptionalLocalAiProvider(
    private val runtime: LocalInferenceRuntime
) : AiProvider {
    override suspend fun complete(request: AiRequest): AiCompletion {
        if (!runtime.isAvailable()) throw AiProviderException.Unavailable()
        val completion = try {
            runtime.complete(request)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiProviderException) {
            throw error
        } catch (error: IOException) {
            throw AiProviderException.Unavailable(error)
        }
        if (completion.content.isBlank() && completion.toolCalls.isEmpty()) {
            throw AiProviderException.InvalidResponse()
        }
        val allowedTools = request.tools.map { it.name }.toSet()
        if (completion.toolCalls.size > 4 ||
            completion.toolCalls.any { it.name !in allowedTools } ||
            completion.toolCalls.map { it.id }.distinct().size != completion.toolCalls.size
        ) throw AiProviderException.InvalidResponse()
        return completion
    }
}
