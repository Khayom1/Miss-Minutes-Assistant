package com.khayom1.missminutes.memory

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Diagnostic only, using disposable synthetic SQLite databases.
 * The exact held typed boundary is exercised with a test-only fresh witness;
 * current v2 LocalConversationStore does not have that witness or use this
 * helper. The legacy characterization is not a claim of v4 equivalence.
 */
@RunWith(AndroidJUnit4::class)
class RestoreBoundaryCurrentMainNativeDiagnosticTest {
    private fun withWitness(action:(SQLiteDatabase)->Unit) {
        val db=SQLiteDatabase.create(null)
        try {
            db.execSQL("CREATE TABLE fixture_receipts(owner TEXT PRIMARY KEY, token TEXT NOT NULL, payload TEXT NOT NULL)")
            db.execSQL("INSERT INTO fixture_receipts VALUES('owner-a','old-a','before-a')")
            db.execSQL("INSERT INTO fixture_receipts VALUES('owner-b','old-b','before-b')")
            action(db)
        } finally {db.close()}
    }

    private fun row(db:SQLiteDatabase, owner:String):Pair<String,String> =
        db.rawQuery("SELECT token,payload FROM fixture_receipts WHERE owner=?", arrayOf(owner)).use {
            check(it.moveToFirst());it.getString(0) to it.getString(1)
        }

    private fun runBoundary(db:SQLiteDatabase, body:()->String):RestoreTransactionOutcome<String> =
        RestoreTransactionBoundary.execute(
            inTransaction=db::inTransaction, begin=db::beginTransaction,
            markSuccessful=db::setTransactionSuccessful, end=db::endTransaction,
            witness={row(db,"owner-a").first}, body=body
        )

    private fun update(db:SQLiteDatabase, token:String, payload:String) {
        db.execSQL("UPDATE fixture_receipts SET token=?, payload=? WHERE owner='owner-a'", arrayOf<Any>(token,payload))
    }

    @Test fun freshSyntheticWitnessConfirmsActualAndroidTransactionCommit() = withWitness {db ->
        val result=runBoundary(db) { update(db,"new-a","after-a");"summary" }
        assertEquals(RestoreTransactionOutcome.Committed("summary"),result)
        assertFalse(db.inTransaction())
        assertEquals("new-a" to "after-a",row(db,"owner-a"))
        assertEquals("old-b" to "before-b",row(db,"owner-b"))
    }

    @Test fun failedNestedAndroidTransactionNeverClaimsTypedCommit() = withWitness {db ->
        val result=runBoundary(db) {
            update(db,"new-a","after-a")
            db.beginTransaction()
            try {
                update(db,"nested-a","nested payload")
                // No successful mark: the nested scope makes outer completion roll back.
            } finally {db.endTransaction()}
            "summary"
        }
        assertTrue(result is RestoreTransactionOutcome.Unknown)
        assertFalse(db.inTransaction())
        assertEquals("old-a" to "before-a",row(db,"owner-a"))
        assertEquals("old-b" to "before-b",row(db,"owner-b"))
    }

    @Test fun existingAndroidOuterTransactionIsNotClosedOrModified() = withWitness {db ->
        db.beginTransaction()
        try {
            var admitted=false
            val outcome=runBoundary(db){admitted=true;"should not run"}
            assertTrue(outcome is RestoreTransactionOutcome.NotStarted)
            assertFalse(admitted);assertTrue(db.inTransaction())
            assertEquals("old-a" to "before-a",row(db,"owner-a"))
        } finally {db.endTransaction()}
        assertFalse(db.inTransaction())
    }

    @Test fun absentFreshWitnessDoesNotCommitSyntheticPayload() = withWitness {db ->
        val result=runBoundary(db) {update(db,"old-a","after-a");"summary"}
        assertTrue(result is RestoreTransactionOutcome.RolledBack)
        assertFalse(db.inTransaction())
        assertEquals("old-a" to "before-a",row(db,"owner-a"))
    }

    private class FixtureCipher : ConversationCipher {
        var beforeEncrypt:(()->Unit)?=null
        override fun encrypt(ownerId:String,plaintext:String):String {
            beforeEncrypt?.invoke()
            return "$ownerId:$plaintext"
        }
        override fun decrypt(ownerId:String,ciphertext:String):String {
            require(ciphertext.startsWith("$ownerId:"))
            return ciphertext.removePrefix("$ownerId:")
        }
    }

    private fun withLegacy(action:(LocalConversationStore,FixtureCipher)->Unit) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="restore-v2-diagnostic-${UUID.randomUUID()}.db"
        val cipher=FixtureCipher();val store=LocalConversationStore(context,cipher,name)
        try {
            assertEquals(2,store.readableDatabase.version)
            action(store,cipher)
        } finally {store.close();context.deleteDatabase(name)}
    }

    private val payload="""{"schemaVersion":2,"retentionDays":365,"conversations":[{"id":"new-chat","title":"after","createdAt":1,"updatedAt":2,"messages":[]}],"memory":[]}"""

    @Test fun characterizeLegacyV2NormalSummaryDespiteNestedRollback() = withLegacy {store,cipher ->
        val owner="owner-a";val a=store.createConversation(owner)
        val b=store.createConversation("owner-b");val db=store.writableDatabase
        cipher.beforeEncrypt={
            cipher.beforeEncrypt=null
            db.beginTransaction();db.endTransaction()
        }
        // This is the current legacy API, not the held typed store API.
        val summary=store.restoreAll(owner,payload,RestoreConflictPolicy.REPLACE,restoreSettings=false)
        assertEquals(1,summary.conversationsImported)
        assertFalse(db.inTransaction())
        // Characterization: the legacy summary is not evidence of durable commit.
        assertEquals(a,store.listConversations(owner).single().id)
        assertEquals(b,store.listConversations("owner-b").single().id)
        assertTrue(store.listConversations(owner).none{it.id=="new-chat"})
    }

    @Test fun characterizeLegacyV2PortableReplacementAfterRollbackLosesRowIdentityAndExpiry() = withLegacy {store,cipher ->
        val owner="owner-a";val a=store.createConversation(owner)
        store.appendMessage(owner,a,"user","original",10)
        val m=store.addMemory(owner,"original memory",20)
        val b=store.createConversation("owner-b")
        store.setRetentionDays(owner,30);store.setMemoryContextEnabled(owner,true)
        val db=store.writableDatabase;val expiry=9_000_000_000_000L
        db.execSQL("UPDATE memory_items SET expires_at=? WHERE owner_id=? AND id=?",arrayOf<Any>(expiry,owner,m))
        fun expiryValue():Long?=db.rawQuery("SELECT expires_at FROM memory_items WHERE owner_id=? AND id=?",arrayOf(owner,m)).use {
            check(it.moveToFirst());if(it.isNull(0))null else it.getLong(0)
        }
        val original=store.getMessages(owner,a).single()
        val portable=store.exportAll(owner)
        val failure=IllegalStateException("synthetic rollback")
        cipher.beforeEncrypt={throw failure}
        assertSame(failure,runCatching {store.restoreAll(owner,payload,RestoreConflictPolicy.REPLACE,restoreSettings=false)}.exceptionOrNull())
        cipher.beforeEncrypt=null
        assertEquals(original,store.getMessages(owner,a).single())
        assertEquals(expiry,expiryValue())
        // Deliberately reproduce the existing host-style portable REPLACE on
        // this synthetic fixture only. A native characterization, not a fix.
        store.restoreAll(owner,portable,RestoreConflictPolicy.REPLACE,restoreSettings=false)
        val rewritten=store.getMessages(owner,a).single()
        assertEquals(original.content,rewritten.content);assertEquals(original.createdAt,rewritten.createdAt)
        assertNotEquals(original.id,rewritten.id)
        assertNull(expiryValue())
        assertEquals(b,store.listConversations("owner-b").single().id)
        assertEquals(30,store.getRetentionDays(owner));assertTrue(store.isMemoryContextEnabled(owner))
    }
}
