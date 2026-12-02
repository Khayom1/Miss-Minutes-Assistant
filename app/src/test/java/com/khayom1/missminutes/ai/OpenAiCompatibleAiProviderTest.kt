package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleAiProviderTest {
    private class FakeTransport(
        private val response: AiHttpResponse = AiHttpResponse(
            200,
            """{"model":"provider-model","choices":[{"message":{"content":"Hello from a compatible provider"}}]}"""
        )
    ) : AiHttpTransport {
        var calls = 0
        var url: String? = null
        var headers: Map<String, String> = emptyMap()
        var body: String? = null

        override suspend fun post(url: String, headers: Map<String, String>, body: String): AiHttpResponse {
            calls++
            this.url = url
            this.headers = headers
            this.body = body
            return response
        }
    }

    private val request = AiRequest(listOf(AiMessage(AiRole.USER, "Hello Miss Minutes")))

    @Test
    fun usesCustomEndpointModelAndUserOwnedKey() = runBlocking {
        val transport = FakeTransport()
        val config = AiRuntimeConfig(
            providerName = "My compatible provider",
            baseUrl = "https://example.ai/v1/",
            model = "org/model-7b"
        )
        val result = OpenAiCompatibleAiProvider(
            configSource = { config },
            apiKeySource = { "custom-token-123456789" },
            transport = transport
        ).complete(request)

        assertEquals("Hello from a compatible provider", result.content)
        assertEquals("provider-model", result.model)
        assertEquals("https://example.ai/v1/chat/completions", transport.url)
        assertEquals("Bearer custom-token-123456789", transport.headers["Authorization"])
        val payload = Json.parseToJsonElement(transport.body!!).jsonObject
        assertEquals("org/model-7b", payload["model"]!!.jsonPrimitive.content)
    }

    @Test
    fun supportsCustomApiKeyHeaderPrefixAndEndpointPath() = runBlocking {
        val transport = FakeTransport()
        val config = AiRuntimeConfig(
            providerName = "Custom gateway",
            baseUrl = "https://gateway.example/v2",
            apiPath = "/responses/chat/completions",
            apiKeyHeader = "x-api-key",
            apiKeyPrefix = "",
            model = "custom-model"
        )
        OpenAiCompatibleAiProvider(
            configSource = { config },
            apiKeySource = { "opaque-secret-token" },
            transport = transport
        ).complete(request)

        assertEquals("https://gateway.example/v2/responses/chat/completions", transport.url)
        assertEquals("opaque-secret-token", transport.headers["x-api-key"])
        assertFalse(transport.headers.containsKey("Authorization"))
    }


    @Test
    fun supportsAdditionalHeadersAndQueryApiKeyInOpenAiCompatibleMode() = runBlocking {
        val transport = FakeTransport()
        val config = AiRuntimeConfig(
            providerName = "Compatible gateway with query authentication",
            baseUrl = "https://example.ai/v1",
            apiKeyHeader = "",
            apiKeyPrefix = "",
            apiKeyQueryParameter = "api_key",
            apiExtraHeadersJson = """{"HTTP-Referer":"https://missminutes.example","X-Client-Name":"Miss Minutes"}"""
        )

        OpenAiCompatibleAiProvider(
            configSource = { config },
            apiKeySource = { "query token + value" },
            transport = transport
        ).complete(request)

        assertEquals(
            "https://example.ai/v1/chat/completions?api_key=query+token+%2B+value",
            transport.url
        )
        assertEquals("https://missminutes.example", transport.headers["HTTP-Referer"])
        assertEquals("Miss Minutes", transport.headers["X-Client-Name"])
        assertFalse(transport.headers.containsKey("Authorization"))
    }


    @Test
    fun acceptsLargeTextResponsesWithinTheExpandedSafetyBudget() = runBlocking {
        val answer = "x".repeat(70_000)
        val transport = FakeTransport(
            AiHttpResponse(
                200,
                """{"model":"large-response-model","choices":[{"message":{"content":"$answer"}}]}"""
            )
        )
        val result = OpenAiCompatibleAiProvider(
            configSource = { AiRuntimeConfig() },
            apiKeySource = { "custom-token-123456789" },
            transport = transport
        ).complete(request)

        assertEquals(70_000, result.content.length)
    }

    @Test
    fun rejectsUnsafeApiAuthenticationHeaderNames() {
        val error = runCatching {
            AiRuntimeConfig(apiKeyHeader = "Authorization\r\nX-Evil").validate()
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun allowsKeylessOllamaOnLoopbackAndUsesConfiguredModel() = runBlocking {
        val transport = FakeTransport()
        val config = AiRuntimeConfig(
            providerName = "Ollama",
            baseUrl = "http://127.0.0.1:11434/v1",
            model = "qwen2.5:0.5b"
        )
        OpenAiCompatibleAiProvider(
            configSource = { config },
            apiKeySource = { null },
            transport = transport
        ).complete(request)

        assertEquals("http://127.0.0.1:11434/v1/chat/completions", transport.url)
        assertFalse(transport.headers.containsKey("Authorization"))
        assertEquals("qwen2.5:0.5b", Json.parseToJsonElement(transport.body!!).jsonObject
            ["model"]!!.jsonPrimitive.content)
    }

    @Test
    fun missingRemoteKeyStopsBeforeNetworkRequest() = runBlocking {
        val transport = FakeTransport()
        val error = runCatching {
            OpenAiCompatibleAiProvider(
                configSource = { AiRuntimeConfig() },
                apiKeySource = { null },
                transport = transport
            ).complete(request)
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.MissingApiKey)
        assertEquals(0, transport.calls)
    }

    @Test
    fun rejectsInsecurePublicHttpEndpointBeforeNetworkRequest() = runBlocking {
        val transport = FakeTransport()
        val error = runCatching {
            OpenAiCompatibleAiProvider(
                configSource = {
                    AiRuntimeConfig(baseUrl = "http://public.example.com/v1")
                },
                apiKeySource = { "custom-token-123456789" },
                transport = transport
            ).complete(request)
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidConfiguration)
        assertEquals(0, transport.calls)
    }

    @Test
    fun mapsProviderAuthenticationFailure() = runBlocking {
        val error = runCatching {
            OpenAiCompatibleAiProvider(
                configSource = { AiRuntimeConfig() },
                apiKeySource = { "custom-token-123456789" },
                transport = FakeTransport(AiHttpResponse(401, """{"error":"not shown to user"}"""))
            ).complete(request)
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidApiKey)
        assertFalse(error?.message.orEmpty().contains("not shown"))
    }

    @Test
    fun parsesFunctionToolCallsWithoutExecutingThem() = runBlocking {
        val transport = FakeTransport(
            AiHttpResponse(
                200,
                """{"model":"test","choices":[{"message":{"content":null,"tool_calls":[{"id":"call_read_1","type":"function","function":{"name":"read_status","arguments":"{}"}}]}}]}"""
            )
        )
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{},"required":[],"additionalProperties":false}"""
        ).jsonObject
        val result = OpenAiCompatibleAiProvider(
            configSource = { AiRuntimeConfig() },
            apiKeySource = { "custom-token-123456789" },
            transport = transport
        ).complete(
            AiRequest(
                messages = listOf(AiMessage(AiRole.USER, "Read status")),
                tools = listOf(AiToolDefinition("read_status", "Read current status", schema))
            )
        )

        assertEquals("read_status", result.toolCalls.single().name)
        val payload = Json.parseToJsonElement(transport.body!!).jsonObject
        assertEquals("auto", payload["tool_choice"]!!.jsonPrimitive.content)
        assertEquals("read_status", payload["tools"]!!.jsonArray.single().jsonObject
            ["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
    }
}
