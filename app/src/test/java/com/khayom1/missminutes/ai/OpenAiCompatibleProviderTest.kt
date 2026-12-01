package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleProviderTest {
    private class RecordingTransport(
        private val response: AiHttpResponse
    ) : AiHttpTransport {
        var url: String? = null
        var headers: Map<String, String> = emptyMap()
        var body: String? = null

        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            body: String
        ): AiHttpResponse {
            this.url = url
            this.headers = headers
            this.body = body
            return response
        }
    }

    @Test
    fun sendsUserOwnedKeyAndParsesCompatibleChatResponse() = runBlocking {
        val transport = RecordingTransport(
            AiHttpResponse(
                200,
                """{"model":"provider-model-v2","choices":[{"message":{"role":"assistant","content":"Hello from the configured provider."}}]}"""
            )
        )
        val provider = OpenAiCompatibleProvider(
            config = OpenAiCompatibleConfig(
                endpoint = "https://api.example.com/v1/chat/completions",
                model = "provider-model",
                apiKey = null
            ),
            keySource = AiApiKeySource { "user-owned-key" },
            transport = transport
        )

        val result = provider.complete(
            AiRequest(messages = listOf(AiMessage(AiRole.USER, "Hello")))
        )

        assertEquals("https://api.example.com/v1/chat/completions", transport.url)
        assertEquals("Bearer user-owned-key", transport.headers["Authorization"])
        assertTrue(transport.body!!.contains("\"model\":\"provider-model\""))
        assertEquals("Hello from the configured provider.", result.content)
        assertEquals("provider-model-v2", result.model)
    }

    @Test
    fun rejectsNonLoopbackHttpEndpoint() {
        val result = runCatching {
            OpenAiCompatibleConfig(
                endpoint = "http://api.example.com/v1/chat/completions",
                model = "model",
                apiKey = "key"
            )
        }
        assertTrue(result.isFailure)
    }

    @Test
    fun supportsLocalLoopbackEndpointWithoutApiKey() = runBlocking {
        val transport = RecordingTransport(
            AiHttpResponse(
                200,
                """{"choices":[{"message":{"role":"assistant","content":"Local response"}}]}"""
            )
        )
        val provider = OpenAiCompatibleProvider(
            config = OpenAiCompatibleConfig(
                endpoint = "http://127.0.0.1:11434/v1/chat/completions",
                model = "local-model",
                apiKey = null
            ),
            keySource = AiApiKeySource { null },
            transport = transport
        )
        val result = provider.complete(
            AiRequest(messages = listOf(AiMessage(AiRole.USER, "Hi")))
        )
        assertEquals("Local response", result.content)
        assertTrue(transport.headers["Authorization"] == null)
    }
}
