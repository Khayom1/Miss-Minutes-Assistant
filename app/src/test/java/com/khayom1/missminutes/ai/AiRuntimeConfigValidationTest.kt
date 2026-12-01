package com.khayom1.missminutes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRuntimeConfigValidationTest {
    @Test
    fun acceptsSecureRemoteEndpointsAndLoopbackOllama() {
        AiRuntimeConfig(baseUrl = "https://api.example.com/v1").validate()
        val local = AiRuntimeConfig(
            providerName = "Ollama",
            baseUrl = "http://127.0.0.1:11434/v1",
            model = "qwen2.5:0.5b"
        )
        local.validate()
        assertTrue(local.usesLocalHttp)
    }

    @Test
    fun rejectsPublicAndLanCleartextEndpoints() {
        listOf(
            "http://example.com/v1",
            "http://192.168.1.4:11434/v1",
            "http://10.0.0.8:11434/v1"
        ).forEach { endpoint ->
            val error = runCatching { AiRuntimeConfig(baseUrl = endpoint).validate() }.exceptionOrNull()
            assertTrue("Expected endpoint rejection: $endpoint", error is IllegalArgumentException)
        }
    }

    @Test
    fun rejectsCredentialsQueryAndFragmentInEndpointUrl() {
        listOf(
            "https://user:password@example.com/v1",
            "https://example.com/v1?token=secret",
            "https://example.com/v1#fragment"
        ).forEach { endpoint ->
            val error = runCatching { AiRuntimeConfig(baseUrl = endpoint).validate() }.exceptionOrNull()
            assertTrue("Expected endpoint rejection: $endpoint", error is IllegalArgumentException)
        }
    }

    @Test
    fun acceptsCustomOpenAiCompatibleEndpointAndAuthConfiguration() {
        AiRuntimeConfig(
            providerName = "Any compatible gateway",
            baseUrl = "https://gateway.example/custom",
            apiPath = "/v2/chat/completions",
            apiKeyHeader = "x-api-key",
            apiKeyPrefix = ""
        ).validate()
    }

    @Test
    fun acceptsCustomJsonApiWithQueryKeyAndDynamicModelPath() {
        AiRuntimeConfig(
            providerName = "Custom REST",
            baseUrl = "https://api.example.com",
            apiPath = "/v1/models/{{model}}:generate",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            apiKeyHeader = "",
            apiKeyQueryParameter = "key"
        ).validate()
    }

    @Test
    fun rejectsUnsafeCustomApiPathAndHeader() {
        listOf(
            AiRuntimeConfig(apiPath = "chat/completions"),
            AiRuntimeConfig(apiPath = "/v1/../admin"),
            AiRuntimeConfig(apiKeyHeader = "X-API-Key\r\nInjected")
        ).forEach { config ->
            assertFalse(runCatching { config.validate() }.isSuccess)
        }
    }

    @Test
    fun localModeDoesNotRequireAnUnusedApiEndpoint() {
        AiRuntimeConfig(
            mode = AiRuntimeMode.LOCAL,
            providerName = "",
            baseUrl = "",
            model = ""
        ).validate()
    }

    @Test
    fun apiModeStillRequiresAValidProviderEndpoint() {
        val error = runCatching {
            AiRuntimeConfig(mode = AiRuntimeMode.API, baseUrl = "").validate()
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun validatesLocalSamplingRanges() {
        assertFalse(runCatching { AiRuntimeConfig(localMaxOutputTokens = 0).validate() }.isSuccess)
        assertFalse(runCatching { AiRuntimeConfig(localTemperature = 2.1).validate() }.isSuccess)
        assertFalse(runCatching { AiRuntimeConfig(localTopK = 0).validate() }.isSuccess)
        assertFalse(runCatching { AiRuntimeConfig(localTopP = 0.0).validate() }.isSuccess)
        val valid = AiRuntimeConfig(
            mode = AiRuntimeMode.LOCAL,
            localMaxOutputTokens = 16_384,
            allowRiskyLocalModels = true,
            localTemperature = 0.3,
            localTopK = 64,
            localTopP = 0.95
        )
        valid.validate()
        assertEquals(16_384, valid.localMaxOutputTokens)
        assertTrue(valid.allowRiskyLocalModels)
    }
    @Test
    fun validatesAdditionalHeadersForOpenAiProtocolAndAllowsQueryOnlyAuthentication() {
        AiRuntimeConfig(
            apiKeyHeader = "",
            apiKeyPrefix = "",
            apiKeyQueryParameter = "key",
            apiExtraHeadersJson = """{"HTTP-Referer":"https://client.example"}"""
        ).validate()

        val invalid = runCatching {
            AiRuntimeConfig(apiExtraHeadersJson = """{"Bad Header":"value"}""").validate()
        }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
    }

}
