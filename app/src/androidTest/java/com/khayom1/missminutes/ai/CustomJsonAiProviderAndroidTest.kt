package com.khayom1.missminutes.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomJsonAiProviderAndroidTest {
    private class RecordingTransport : AiHttpTransport {
        var requestUrl: String? = null
        var requestBody: String? = null

        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            body: String
        ): AiHttpResponse {
            requestUrl = url
            requestBody = body
            return AiHttpResponse(200, """{"answer":"Android custom JSON works"}""")
        }
    }

    @Test
    fun validCustomJsonTemplateExecutesOnAndroidRuntime() = runBlocking {
        val transport = RecordingTransport()
        val config = AiRuntimeConfig(
            providerName = "Android custom",
            baseUrl = "https://api.example.com",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            customRequestTemplate = """{"prompt":{{user_prompt}}}""",
            customResponsePath = "answer",
            customToolCallsPath = ""
        )

        val result = CustomJsonAiProvider(
            configSource = { config },
            apiKeySource = { "android-test-key" },
            transport = transport
        ).complete(AiRequest(listOf(AiMessage(AiRole.USER, "hello"))))

        assertEquals("Android custom JSON works", result.content)
        assertEquals("https://api.example.com/chat/completions", transport.requestUrl)
        assertTrue(transport.requestBody.orEmpty().contains("\"prompt\":\"hello\""))
    }
}
