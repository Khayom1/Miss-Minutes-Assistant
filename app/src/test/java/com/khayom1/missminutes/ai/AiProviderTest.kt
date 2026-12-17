package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderTest {
    private val validRequest = AiRequest(
        messages = listOf(AiMessage(AiRole.USER, "Hello Miss Minutes"))
    )

    @Test
    fun requestRejectsNonUserFinalMessageAndExcessiveOutputLimit() {
        val wrongFinalRole = runCatching {
            AiRequest(listOf(AiMessage(AiRole.ASSISTANT, "This cannot be the final input")))
        }.exceptionOrNull()
        val excessiveTokens = runCatching {
            AiRequest(listOf(AiMessage(AiRole.USER, "hello")), maxOutputTokens = 4_096)
        }.exceptionOrNull()
        assertTrue(wrongFinalRole is IllegalArgumentException)
        assertTrue(excessiveTokens is IllegalArgumentException)
    }

    @Test
    fun localProviderRequiresAnAvailableImportedModel() = runBlocking {
        val provider = OptionalLocalAiProvider(
            object : LocalInferenceRuntime {
                override fun isAvailable(): Boolean = false
                override suspend fun generate(messages: List<AiMessage>, maxOutputTokens: Int): String =
                    error("Unavailable runtime must not generate.")
            }
        )
        val failure = runCatching { provider.complete(validRequest) }.exceptionOrNull()
        assertTrue(failure is AiProviderException.Unavailable)
    }

    @Test
    fun localProviderUsesTheLifecycleManagedRuntimeWhenAvailable() = runBlocking {
        val provider = OptionalLocalAiProvider(
            object : LocalInferenceRuntime {
                override fun isAvailable(): Boolean = true
                override suspend fun generate(messages: List<AiMessage>, maxOutputTokens: Int): String =
                    "Local response"
            }
        )
        val result = provider.complete(validRequest)
        assertEquals("Local response", result.content)
        assertEquals("local", result.model)
    }
}
