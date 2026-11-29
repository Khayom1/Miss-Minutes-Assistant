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
    fun corruptStoreFailsClosedWithoutOverwritingItsPayload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().putString("agents_v1", "{ not json").commit()
        val store = AndroidA2aAgentStore(context)

        try {
            assertTrue(store.load().isEmpty())
            assertFalse(store.add("Research", "https://agent.example/a2a"))
            assertEquals("{ not json", preferences.getString("agents_v1", null))
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun stripsBidiControlsFromConfiguredNames() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aAgentStore(context)

        try {
            assertTrue(store.add("Res\u202Eearch", "https://agent.example/a2a"))
            assertEquals("Research", store.load().single().name)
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
}
