package com.khayom1.missminutes.memory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreStandaloneTransactionTest {
    private class FixtureCipher : ConversationCipher {
        override fun encrypt(ownerId: String, plaintext: String) = "$ownerId:$plaintext"
        override fun decrypt(ownerId: String, ciphertext: String) =
            ciphertext.removePrefix("$ownerId:")
    }
    private val payload = """{"schemaVersion":2,"retentionDays":365,"conversations":[{"id":"new-chat","title":"after","createdAt":1,"updatedAt":2,"messages":[]}],"memory":[]}"""
    private fun withStore(block: (LocalConversationStore) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "restore-admission-fixture-${UUID.randomUUID()}.db"
        val store = LocalConversationStore(context, FixtureCipher(), name)
        try {
            assertEquals(2, store.readableDatabase.version)
            block(store)
        } finally {
            store.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun outerTransactionRejectsRestoreBeforeWriteAndCanCommitUnrelatedMarker() = withStore { store ->
        val old = store.createConversation("owner-a")
        val other = store.createConversation("owner-b")
        val db = store.writableDatabase
        db.execSQL("CREATE TABLE fixture_marker(value TEXT NOT NULL)")
        db.beginTransaction()
        try {
            db.execSQL("INSERT INTO fixture_marker VALUES('before-restore')")
            val error = runCatching {
                store.restoreAll("owner-a", payload, RestoreConflictPolicy.REPLACE, restoreSettings = false)
            }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals("Restore requires a standalone database transaction.", error?.message)
            assertTrue(db.inTransaction())
            assertEquals(old, store.listConversations("owner-a").single().id)
            assertEquals(other, store.listConversations("owner-b").single().id)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        assertFalse(db.inTransaction())
        assertEquals(old, store.listConversations("owner-a").single().id)
        assertEquals(other, store.listConversations("owner-b").single().id)
        db.rawQuery("SELECT value FROM fixture_marker", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("before-restore", it.getString(0))
            assertFalse(it.moveToNext())
        }
    }

    @Test fun ordinaryStandaloneRestoreStillCommits() = withStore { store ->
        store.createConversation("owner-a")
        val other = store.createConversation("owner-b")
        val summary = store.restoreAll("owner-a", payload, RestoreConflictPolicy.REPLACE, restoreSettings = false)
        assertEquals(RestoreSummary(1, 0, 0, 0), summary)
        assertFalse(store.readableDatabase.inTransaction())
        assertEquals("new-chat", store.listConversations("owner-a").single().id)
        assertEquals(other, store.listConversations("owner-b").single().id)
    }
}
