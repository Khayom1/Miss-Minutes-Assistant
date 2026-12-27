package com.khayom1.missminutes.ai

import kotlinx.serialization.json.buildJsonObject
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
    fun toolDefinitionRejectsInvalidNamesAndBlankDescriptions() {
        val invalidName = runCatching {
            AiToolDefinition("invalid name", "Valid description", buildJsonObject {})
        }.exceptionOrNull()
        val blankDescription = runCatching {
            AiToolDefinition("valid_tool", "  ", buildJsonObject {})
        }.exceptionOrNull()

        assertTrue(invalidName is IllegalArgumentException)
        assertTrue(blankDescription is IllegalArgumentException)
    }

    @Test
    fun toolDefinitionEnforcesDescriptionAndParameterSizeLimits() {
        val oversizedDescription = runCatching {
            AiToolDefinition("valid_tool", "d".repeat(513), buildJsonObject {})
        }.exceptionOrNull()
        val oversizedParameters = runCatching {
            AiToolDefinition(
                "valid_tool",
                "Valid description",
                buildJsonObject { put("payload", kotlinx.serialization.json.JsonPrimitive("x".repeat(8_180))) }
            )
        }.exceptionOrNull()

        assertTrue(oversizedDescription is IllegalArgumentException)
        assertTrue(oversizedParameters is IllegalArgumentException)
    }

    @Test
    fun toolCallRejectsInvalidIdentifiersAndOversizedArguments() {
        val invalidId = runCatching {
            AiToolCall("bad id", "valid_tool", "{}")
        }.exceptionOrNull()
        val invalidName = runCatching {
            AiToolCall("call_1", "bad name", "{}")
        }.exceptionOrNull()
        val oversizedArguments = runCatching {
            AiToolCall("call_1", "valid_tool", "{" + "x".repeat(2_000) + "}")
        }.exceptionOrNull()

        assertTrue(invalidId is IllegalArgumentException)
        assertTrue(invalidName is IllegalArgumentException)
        assertTrue(oversizedArguments is IllegalArgumentException)
    }

    @Test
    fun validToolDefinitionAndCallAreAcceptedAtSupportedShape() {
        val definition = AiToolDefinition("lookup_status", "Read service status", buildJsonObject {})
        val call = AiToolCall("call_1", "lookup_status", "{}")

        assertEquals("lookup_status", definition.name)
        assertEquals("call_1", call.id)
    }

    @Test
    fun localInferenceIsExplicitlyUnavailableWithoutAnInstalledRuntime() {
        assertFalse(LocalInferenceStatus.isAvailable)
        assertTrue(LocalInferenceStatus.reason.isNotBlank())
    }
}
