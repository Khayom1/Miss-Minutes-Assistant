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
class AndroidA2aTaskStoreTest {
    @Test
    fun storesOnlyBoundedTaskMetadataAndKeepsNewestThirtyTwo() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_tasks_v1", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aTaskStore(context)
        try {
            repeat(40) { index -> assertTrue(store.record("aabbccddeeff", "Research", "task-$index", "working")) }
            val tasks = store.load()
            assertEquals(32, tasks.size)
            assertEquals("task-8", tasks.first().taskId)
            assertEquals("task-39", tasks.last().taskId)
            val raw = preferences.getString("tasks_v1", "").orEmpty()
            assertFalse(raw.contains("remote result"))
        } finally { preferences.edit().clear().commit() }
    }

    @Test
    fun corruptTaskMetadataIsNotOverwritten() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_tasks_v1", Context.MODE_PRIVATE)
        val corrupt = "{ broken task json"
        preferences.edit().putString("tasks_v1", corrupt).commit()
        val store = AndroidA2aTaskStore(context)
        try {
            assertTrue(store.load().isEmpty())
            assertTrue(store.hasStorageError)
            assertFalse(store.record("aabbccddeeff", "Research", "task-1", "working"))
            assertEquals(corrupt, preferences.getString("tasks_v1", null))
        } finally { preferences.edit().clear().commit() }
    }

    @Test
    fun removingAgentRemovesItsTaskIdentifiers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_tasks_v1", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aTaskStore(context)
        try {
            assertTrue(store.record("aabbccddeeff", "Research", "task-1", "working"))
            assertTrue(store.record("112233445566", "Writing", "task-2", "completed"))
            assertTrue(store.removeForAgent("aabbccddeeff"))
            assertEquals(listOf("task-2"), store.load().map { it.taskId })
        } finally { preferences.edit().clear().commit() }
    }
}
