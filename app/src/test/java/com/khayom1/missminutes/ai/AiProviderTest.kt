package com.khayom1.missminutes.ai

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
    fun localInferenceRuntimeIsAvailableAndRequiresACompatibleModelFile() {
        assertTrue(LocalInferenceStatus.isAvailable)
        assertTrue(LocalInferenceStatus.reason.contains(".litertlm"))
    }

    @Test
    fun deviceIncompatibleModelExplainsRecoveryPath() {
        val error = AiProviderException.DeviceIncompatibleModel()
        assertEquals(
            "This model is too large for the phone’s currently available memory. Select a lighter model or use an API provider.",
            error.message
        )
    }

}
