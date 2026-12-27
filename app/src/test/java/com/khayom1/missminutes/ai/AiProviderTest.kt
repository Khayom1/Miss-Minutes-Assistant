package com.khayom1.missminutes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun requestRejectsMoreThanThirtyTwoMessages() {
        val messages = List(33) { AiMessage(AiRole.USER, "message $it") }
        val error = runCatching { AiRequest(messages) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun requestRejectsMessageOverEightThousandCharacters() {
        val error = runCatching {
            AiRequest(listOf(AiMessage(AiRole.USER, "x".repeat(8_001))))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun requestRejectsConversationOverTwentyThousandCharacters() {
        val messages = listOf(
            AiMessage(AiRole.USER, "a".repeat(7_000)),
            AiMessage(AiRole.USER, "b".repeat(7_000)),
            AiMessage(AiRole.USER, "c".repeat(6_001))
        )
        val error = runCatching { AiRequest(messages) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun requestAcceptsExactMessageAndConversationBoundaries() {
        val messages = List(32) { AiMessage(AiRole.USER, "x".repeat(625)) }
        val request = AiRequest(messages)
        assertEquals(32, request.messages.size)
        assertEquals(20_000, request.messages.sumOf { it.content.length })
    }

    @Test
    fun localInferenceIsExplicitlyUnavailableWithoutAnInstalledRuntime() {
        assertFalse(LocalInferenceStatus.isAvailable)
        assertTrue(LocalInferenceStatus.reason.isNotBlank())
    }
}
