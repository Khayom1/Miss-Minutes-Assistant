package com.khayom1.missminutes

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.khayom1.missminutes.ai.AndroidDeepSeekApiKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeepSeekApiKeyStoreTest {
    @Test
    fun encryptsPersistsAndRemovesUserKey() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = AndroidDeepSeekApiKeyStore(context)
        val key = "sk-user-owned-instrumentation-test-key-123456"
        store.clear()

        store.save(key)
        assertEquals(key, store.load())

        val preferences = context.getSharedPreferences("miss_minutes_deepseek_credentials", android.content.Context.MODE_PRIVATE)
        val ciphertext = preferences.getString("deepseek_api_key_v1", null).orEmpty()
        assertFalse(ciphertext.isEmpty())
        assertFalse(ciphertext.contains(key))

        store.clear()
        assertNull(store.load())
    }
    @Test
    fun storesDifferentEncryptedCredentialsForDifferentProviders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = AndroidDeepSeekApiKeyStore(context)
        store.clear("OpenAI")
        store.clear("OpenRouter")

        store.save("OpenAI", "openai-user-key-123456")
        store.save("OpenRouter", "openrouter-user-key-123456")

        assertEquals("openai-user-key-123456", store.load("OpenAI"))
        assertEquals("openrouter-user-key-123456", store.load("OpenRouter"))
        assertNull(store.load("Anthropic"))

        val preferences = context.getSharedPreferences(
            "miss_minutes_deepseek_credentials",
            android.content.Context.MODE_PRIVATE
        )
        val encryptedProviderEntries = preferences.all
            .filterKeys { it.startsWith("provider_api_key_v1_") }
            .values.filterIsInstance<String>()
        assertEquals(2, encryptedProviderEntries.size)
        assertFalse(encryptedProviderEntries.any { it.contains("openai-user-key-123456") })
        assertFalse(encryptedProviderEntries.any { it.contains("openrouter-user-key-123456") })

        store.clear("OpenAI")
        assertNull(store.load("OpenAI"))
        assertEquals("openrouter-user-key-123456", store.load("OpenRouter"))
        store.clear("OpenRouter")
    }

}
