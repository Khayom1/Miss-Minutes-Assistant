package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomJsonAiProviderTest {
    private class FakeTransport(
        private val response: AiHttpResponse = AiHttpResponse(200, """{"data":{"answer":"custom API reply"}}""")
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

    @Test
    fun sendsCustomBodyHeadersAndExtractsResponseByPath() = runBlocking {
        val transport = FakeTransport()
        val config = AiRuntimeConfig(
            providerName = "Private REST AI",
            baseUrl = "https://ai.example/v2",
            apiPath = "/generate",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            apiKeyHeader = "x-api-key",
            apiKeyPrefix = "Token ",
            apiExtraHeadersJson = """{"x-client":"MissMinutes","anthropic-version":"2023-06-01"}""",
            customRequestTemplate = """{"model":{{model}},"prompt":{{user_prompt}},"secret":{{api_key}},"max":{{max_tokens}}}""",
            customResponsePath = "data.answer",
            customToolCallsPath = ""
        )
        val result = CustomJsonAiProvider(
            configSource = { config },
            apiKeySource = { "private-token-123" },
            transport = transport
        ).complete(AiRequest(listOf(AiMessage(AiRole.USER, "Hello"))))

        assertEquals("custom API reply", result.content)
        assertEquals("https://ai.example/v2/generate", transport.url)
        assertEquals("Token private-token-123", transport.headers["x-api-key"])
        assertEquals("MissMinutes", transport.headers["x-client"])
        val body = kotlinx.serialization.json.Json.parseToJsonElement(transport.body!!).jsonObject
        assertEquals("private-token-123", body["secret"]!!.jsonPrimitive.content)
        assertEquals("Hello", body["prompt"]!!.jsonPrimitive.content)
    }

    @Test
    fun supportsQueryParameterAuthenticationAndArrayResponsePaths() = runBlocking {
        val transport = FakeTransport(AiHttpResponse(201, """{"result":[{"text":"created"}]}"""))
        val config = AiRuntimeConfig(
            providerName = "Query key API",
            baseUrl = "https://ai.example",
            apiPath = "/v1/run",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            apiKeyHeader = "",
            apiKeyQueryParameter = "access_key",
            customRequestTemplate = """{"input":{{user_prompt}}}""",
            customResponsePath = "result.0.text",
            customToolCallsPath = ""
        )
        val result = CustomJsonAiProvider(
            configSource = { config },
            apiKeySource = { "token-12345678" },
            transport = transport
        ).complete(AiRequest(listOf(AiMessage(AiRole.USER, "Hi"))))

        assertEquals("created", result.content)
        assertTrue(transport.url!!.contains("access_key=token-12345678"))
        assertFalse(transport.headers.containsKey("Authorization"))
    }

    @Test
    fun rejectsUnknownTemplateTokensBeforeNetworkRequest() = runBlocking {
        val transport = FakeTransport()
        val config = AiRuntimeConfig(
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            customRequestTemplate = """{"prompt":{{unknown_value}}}"""
        )
        val error = runCatching {
            CustomJsonAiProvider({ config }, { "token-12345678" }, transport)
                .complete(AiRequest(listOf(AiMessage(AiRole.USER, "Hi"))))
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidConfiguration)
        assertEquals(null, transport.url)
    }

    @Test
    fun mapsProviderErrorsWithoutExposingResponseBody() = runBlocking {
        val transport = FakeTransport(AiHttpResponse(401, """{"error":"secret diagnostic"}"""))
        val config = AiRuntimeConfig(apiProtocol = AiApiProtocol.CUSTOM_JSON)
        val error = runCatching {
            CustomJsonAiProvider({ config }, { "token-12345678" }, transport)
                .complete(AiRequest(listOf(AiMessage(AiRole.USER, "Hi"))))
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidApiKey)
        assertFalse(error?.message.orEmpty().contains("secret diagnostic"))
    }
}
