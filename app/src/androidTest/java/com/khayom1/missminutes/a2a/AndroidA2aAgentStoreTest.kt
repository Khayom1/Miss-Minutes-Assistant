package com.khayom1.missminutes.a2a

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidA2aAgentStoreTest {
    @Test
    fun storesBoundedMetadataAndRejectsNonLoopbackCleartext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aAgentStore(context)

        try {
            assertFalse(store.add("Unsafe", "http://10.0.0.2:8080/a2a"))
            assertTrue(store.add("Research", "https://agent.example/a2a"))
            assertFalse(store.add("research", "https://other.example/a2a"))
            val saved = store.load().single()
            assertEquals("Research", saved.name)
            assertTrue(saved.enabled)

            val raw = preferences.getString("agents_v1", "").orEmpty()
            assertFalse(raw.contains("token", ignoreCase = true))
            assertTrue(store.setEnabled(saved.id, false))
            assertFalse(store.load().single().enabled)
            assertTrue(store.remove(saved.id))
            assertTrue(store.load().isEmpty())
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun capsTheNumberOfConfiguredAgents() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aAgentStore(context)
        try {
            repeat(4) { index ->
                assertTrue(store.add("Agent " + index, "https://agent" + index + ".example/a2a"))
            }
            assertFalse(store.add("Agent 4", "https://agent4.example/a2a"))
            assertEquals(4, store.load().size)
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun corruptMetadataIsNotOverwrittenByMutations() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        val corrupt = "{ not json"
        preferences.edit().putString("agents_v1", corrupt).commit()
        val store = AndroidA2aAgentStore(context)

        try {
            assertTrue(store.load().isEmpty())
            assertTrue(store.hasStorageError)
            assertFalse(store.add("Research", "https://agent.example/a2a"))
            assertFalse(store.setEnabled("aabbccddeeff", true))
            assertFalse(store.remove("aabbccddeeff"))
            assertEquals(corrupt, preferences.getString("agents_v1", null))
            assertTrue(store.hasStorageError)
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun malformedEntriesFailClosedInsteadOfBeingSilentlyDropped() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        val malformed = """[{"id":"aabbccddeeff","name":"Research"}]"""
        preferences.edit().putString("agents_v1", malformed).commit()
        val store = AndroidA2aAgentStore(context)

        try {
            assertTrue(store.load().isEmpty())
            assertTrue(store.hasStorageError)
            assertFalse(store.add("Other", "https://other.example/a2a"))
            assertEquals(malformed, preferences.getString("agents_v1", null))
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun bidiAndControlCharactersAreRemovedFromAgentNames() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aAgentStore(context)

        try {
            assertTrue(store.add("Re\u202Esearch\u0007", "https://agent.example/a2a"))
            assertEquals("Research", store.load().single().name)
            assertFalse(preferences.getString("agents_v1", "").orEmpty().contains(0x202E.toChar()))
        } finally {
            preferences.edit().clear().commit()
        }
    }
}
