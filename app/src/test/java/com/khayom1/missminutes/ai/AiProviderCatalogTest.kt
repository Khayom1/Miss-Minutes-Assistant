package com.khayom1.missminutes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderCatalogTest {
    @Test
    fun endpointPolicyAllowsHttpsAndLoopbackOnlyHttp() {
        assertTrue(isAllowedAiEndpoint("https://api.example.com/v1/chat/completions"))
        assertTrue(isAllowedAiEndpoint("http://127.0.0.1:8080/v1/chat/completions"))
        assertTrue(isAllowedAiEndpoint("http://localhost:11434/v1/chat/completions"))
        assertFalse(isAllowedAiEndpoint("http://example.com/v1/chat/completions"))
        assertFalse(isAllowedAiEndpoint("https://user:pass@example.com/chat"))
        assertFalse(isAllowedAiEndpoint("https://example.com/chat?token=secret"))
    }

    @Test
    fun eightGbPhoneGetsConservativeQuantizedRecommendation() {
        val result = LocalModelAdvisor.recommend(
            AiDeviceCapabilities(
                totalRamMb = 8_192,
                availableRamMb = 4_800,
                cpuCores = 8,
                isLowRamDevice = false,
                androidApiLevel = 35
            )
        )
        assertTrue(result.available)
        assertEquals("1.5B–3B parameters", result.modelSizeLabel)
        assertEquals("4-bit quantized", result.quantization)
        assertEquals(2_000_000_000L, result.maxModelFileBytes)
    }

    @Test
    fun lowRamDeviceDoesNotReceiveUnsafeLocalModelRecommendation() {
        val result = LocalModelAdvisor.recommend(
            AiDeviceCapabilities(
                totalRamMb = 3_000,
                availableRamMb = 1_200,
                cpuCores = 4,
                isLowRamDevice = true,
                androidApiLevel = 34
            )
        )
        assertFalse(result.available)
        assertEquals(0L, result.maxModelFileBytes)
    }
}
