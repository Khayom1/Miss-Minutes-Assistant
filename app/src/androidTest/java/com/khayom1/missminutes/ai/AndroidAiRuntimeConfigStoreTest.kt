package com.khayom1.missminutes.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidAiRuntimeConfigStoreTest {
    @Test
    fun savesAndRestoresIndependentProviderProfiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("miss_minutes_ai_runtime", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidAiRuntimeConfigStore(context)

        val anthropic = AiRuntimeConfig(
            providerName = "Anthropic Messages",
            baseUrl = "https://api.anthropic.com",
            model = "claude-sonnet-4-5",
            apiPath = "/v1/messages",
            apiKeyHeader = "x-api-key",
            apiKeyPrefix = "",
            apiExtraHeadersJson = """{"anthropic-version":"2023-06-01"}""",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            customRequestTemplate = """{"model":{{model}},"max_tokens":{{max_tokens}},"system":{{system_prompt}},"messages":{{anthropic_messages_json}},"tools":{{anthropic_tools_json}}}""",
            customResponsePath = "content",
            customToolCallsPath = "content",
            customToolCallFormat = AiCustomToolCallFormat.ANTHROPIC
        )
        val gateway = AiRuntimeConfig(
            providerName = "My Private Gateway",
            baseUrl = "https://gateway.example",
            model = "my-private-model",
            apiPath = "/api/v2/generate",
            apiKeyHeader = "X-Token",
            apiKeyPrefix = "Token ",
            apiProtocol = AiApiProtocol.CUSTOM_JSON,
            customRequestTemplate = """{"model":{{model}},"input":{{user_prompt}}}""",
            customResponsePath = "result.answer",
            customToolCallsPath = ""
        )

        try {
            store.save(anthropic)
            store.save(gateway)

            val restoredAnthropic = store.loadProfile("anthropic messages")
            val restoredGateway = store.loadProfile("MY PRIVATE GATEWAY")

            assertEquals("/v1/messages", restoredAnthropic?.apiPath)
            assertEquals("x-api-key", restoredAnthropic?.apiKeyHeader)
            assertEquals("", restoredAnthropic?.apiKeyPrefix)
            assertEquals("claude-sonnet-4-5", restoredAnthropic?.model)
            assertEquals(AiCustomToolCallFormat.ANTHROPIC, restoredAnthropic?.customToolCallFormat)

            assertEquals("https://gateway.example", restoredGateway?.baseUrl)
            assertEquals("/api/v2/generate", restoredGateway?.apiPath)
            assertEquals("my-private-model", restoredGateway?.model)
            assertEquals("X-Token", restoredGateway?.apiKeyHeader)
            assertEquals("Token ", restoredGateway?.apiKeyPrefix)
            assertEquals("result.answer", restoredGateway?.customResponsePath)

            assertEquals(2, store.savedProviderProfiles().size)
            assertNull(store.loadProfile("Unknown provider"))
            assertEquals("My Private Gateway", store.load().providerName)

            val profilePreferences = preferences.all
                .filterKeys { it.startsWith("provider_profile_") }
                .values.filterIsInstance<String>()
            assertTrue(profilePreferences.any { it.contains("my-private-model") })
            assertTrue(profilePreferences.none { it.contains("sk-") })
        } finally {
            preferences.edit().clear().commit()
        }
    }
    @Test
    fun persistsLocalRiskOverrideAndExtendedOutputTokenLimit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("miss_minutes_ai_runtime", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        try {
            val store = AndroidAiRuntimeConfigStore(context)
            store.save(
                AiRuntimeConfig(
                    mode = AiRuntimeMode.LOCAL,
                    allowRiskyLocalModels = true,
                    localMaxOutputTokens = 16_384
                )
            )
            val restored = store.load()
            assertTrue(restored.allowRiskyLocalModels)
            assertEquals(16_384, restored.localMaxOutputTokens)
        } finally {
            preferences.edit().clear().commit()
        }
    }

}
