package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fake providers and tool executor only. No microphone, calendar, model or network calls. */
class AiUnicodeBoundaryTest {
    private val schema = Json.parseToJsonElement("""{"type":"object"}""").jsonObject
    private val first = AiToolDefinition("first_fixture", "Synthetic action", schema, sideEffect = true)
    private val second = AiToolDefinition("second_fixture", "Another synthetic action", schema, sideEffect = true)

    private fun request(text: String = "Салом 😀") =
        AiRequest(listOf(AiMessage(AiRole.USER, text)), tools = listOf(first, second))

    private class Fake(val replies: MutableList<AiCompletion>) : AiProvider {
        var calls = 0
        override suspend fun complete(request: AiRequest): AiCompletion {
            calls++
            return replies.removeAt(0)
        }
    }

    @Test
    fun malformedFinalIsRejectedWithoutRetry() = runBlocking {
        val provider = Fake(mutableListOf(AiCompletion("broken\uD800", "fixture")))
        var actions = 0
        val result = runCatching { AiToolExecutionLoop(provider, AiToolExecutor {
            actions++; AiToolExecutionResult("unexpected")
        }).complete(request()) }
        assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
        assertEquals(1, provider.calls)
        assertEquals(0, actions)
    }

    @Test
    fun malformedIntermediatePreventsEveryToolInRound() = runBlocking {
        val provider = Fake(mutableListOf(AiCompletion("\uDC00", "fixture", listOf(
            AiToolCall("one", first.name, "{}"), AiToolCall("two", second.name, "{}")
        ))))
        var actions = 0
        val result = runCatching { AiToolExecutionLoop(provider, AiToolExecutor {
            actions++; AiToolExecutionResult("unexpected")
        }).complete(request()) }
        assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
        assertEquals(0, actions)
    }

    @Test
    fun malformedSecondArgumentRejectsWholeRoundBeforeAnyAction() = runBlocking {
        val provider = Fake(mutableListOf(AiCompletion("", "fixture", listOf(
            AiToolCall("one", first.name, "{}"),
            AiToolCall("two", second.name, """{"nested":{"value":"\uD800"}}""")
        ))))
        var actions = 0
        val result = runCatching { AiToolExecutionLoop(provider, AiToolExecutor {
            actions++; AiToolExecutionResult("unexpected")
        }).complete(request()) }
        assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
        assertEquals(0, actions)
    }

    @Test
    fun malformedOrOversizedToolResultStopsWithoutSecondActionOrProviderRetry() = runBlocking {
        for (badResult in listOf("broken\uDC00", "x".repeat(128_001))) {
            val provider = Fake(mutableListOf(AiCompletion("", "fixture", listOf(
                AiToolCall("one", first.name, "{}"), AiToolCall("two", second.name, "{}")
            ))))
            var actions = 0
            val result = runCatching { AiToolExecutionLoop(provider, AiToolExecutor {
                actions++; AiToolExecutionResult(badResult)
            }).complete(request()) }
            assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
            assertEquals(1, actions)
            assertEquals(1, provider.calls)
        }
    }

    @Test
    fun malformedRequestNeverCallsProvider() = runBlocking {
        val provider = Fake(mutableListOf())
        val result = runCatching { AiToolExecutionLoop(provider, AiToolExecutor {
            error("Unexpected tool")
        }).complete(request("x\uD800")) }
        assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
        assertEquals(0, provider.calls)
    }

    @Test
    fun validUnicodeAndWhitespaceRemainExact() = runBlocking {
        val text = "  Салом 😀 e\u0301\r\n"
        val provider = Fake(mutableListOf(AiCompletion(text, "fixture")))
        val result = AiToolExecutionLoop(provider, AiToolExecutor {
            error("Unexpected tool")
        }).complete(request())
        assertEquals(text, result.content)
        assertEquals(1, provider.calls)
    }

    @Test
    fun duplicateDecodedArgumentRejectsWholeRoundBeforeAnyAction() = runBlocking {
        val duplicate = """{"nested":{"value":1,"\u0076alue":2}}"""
        val provider = Fake(mutableListOf(AiCompletion("", "fixture", listOf(
            AiToolCall("one", first.name, "{}"),
            AiToolCall("two", second.name, duplicate)
        ))))
        var actions = 0
        val result = runCatching { AiToolExecutionLoop(provider, AiToolExecutor {
            actions++; AiToolExecutionResult("unexpected")
        }).complete(request()) }
        assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
        assertEquals(0, actions)
        assertEquals(1, provider.calls)
    }

    @Test
    fun malformedUtf8IsNotSilentlyReplaced() {
        val result = runCatching { AiUnicode.decodeUtf8(byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte()), 65536) }
        assertTrue(result.exceptionOrNull() is java.nio.charset.CharacterCodingException)
        assertEquals("Салом 😀", AiUnicode.decodeUtf8("Салом 😀".toByteArray(Charsets.UTF_8), 65536))
    }
}
