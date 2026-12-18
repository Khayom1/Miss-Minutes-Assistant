package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigurableApiAiProviderTest {
    private class FakeTransport(
        private val response: AiHttpResponse
    ) : AiHttpTransport {
        var url: String? = null
        var headers: Map<String, String> = emptyMap()
        var body: String? = null

        override suspend fun post(url: String, headers: Map<String, String>, body: String): AiHttpResponse {
            this.url = url
            this.headers = headers
            this.body = body
            return response
        }
    }

    private val request = AiRequest(listOf(AiMessage(AiRole.USER, "Run this task")))

    @Test
    fun routesCustomJsonProtocolToTheConfiguredAdapter() = runBlocking {
        val transport = FakeTransport(
            AiHttpResponse(200, """{"data":{"text":"Custom JSON route works"}}""")
        )
        val config = AiRuntimeConfig(
            providerName = "Custom provider",
            baseUrl = "https://api.example",
            apiPath = "/v3/generate",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            apiKeyHeader = "x-api-key",
            apiKeyPrefix = "",
            customRequestTemplate = """{"model":{{model}},"prompt":{{user_prompt}}}""",
            customResponsePath = "data.text",
            customToolCallsPath = ""
        )
        val provider = ConfigurableApiAiProvider(
            configSource = { config },
            apiKeySource = { "custom-api-token" },
            transport = transport
        )

        val result = provider.complete(request)

        assertEquals("Custom JSON route works", result.content)
        assertEquals("https://api.example/v3/generate", transport.url)
        assertEquals("custom-api-token", transport.headers["x-api-key"])
    }

    @Test
    fun routesOpenAiChatProtocolToTheOpenAiCompatibleAdapter() = runBlocking {
        val transport = FakeTransport(
            AiHttpResponse(200, """{"model":"test","choices":[{"message":{"content":"OpenAI route works"}}]}""")
        )
        val config = AiRuntimeConfig(
            providerName = "OpenAI compatible",
            baseUrl = "https://api.example/v1",
            model = "test-model",
            apiProtocol = AiApiProtocol.OPENAI_CHAT
        )
        val provider = ConfigurableApiAiProvider(
            configSource = { config },
            apiKeySource = { "openai-api-token" },
            transport = transport
        )

        val result = provider.complete(request)

        assertEquals("OpenAI route works", result.content)
        assertEquals("https://api.example/v1/chat/completions", transport.url)
        assertEquals("Bearer openai-api-token", transport.headers["Authorization"])
    }
}
