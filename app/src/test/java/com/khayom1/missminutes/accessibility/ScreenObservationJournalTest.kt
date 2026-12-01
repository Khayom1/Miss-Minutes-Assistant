package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenObservationJournalTest {
    private val screenA = "a".repeat(64)
    private val screenB = "b".repeat(64)

    @Test
    fun modelObservationDetectsChangesAfterPostActionSamples() {
        val journal = ScreenObservationJournal()
        journal.record(screenA, 100L, ScreenObservationOrigin.MODEL_INSPECTION)
        journal.record(screenB, 200L, ScreenObservationOrigin.POST_ACTION)

        val update = journal.record(screenB, 300L, ScreenObservationOrigin.MODEL_INSPECTION)

        assertTrue(update!!.changedSinceLastInspection)
        assertFalse(update.revisitedRecentScreen)
    }

    @Test
    fun revisitingARecentScreenIsReportedWithoutRetainingScreenText() {
        val journal = ScreenObservationJournal()
        journal.record(screenA, 100L, ScreenObservationOrigin.MODEL_INSPECTION)
        journal.record(screenB, 200L, ScreenObservationOrigin.POST_ACTION)

        val update = journal.record(screenA, 300L, ScreenObservationOrigin.MODEL_INSPECTION)

        assertFalse(update!!.changedSinceLastInspection)
        assertTrue(update.revisitedRecentScreen)
        assertEquals(listOf(screenA, screenB, screenA), journal.snapshot().map { it.fingerprint })
    }

    @Test
    fun consecutiveDuplicateSnapshotsDoNotGrowTheJournal() {
        val journal = ScreenObservationJournal()
        journal.record(screenA, 100L, ScreenObservationOrigin.MODEL_INSPECTION)
        journal.record(screenA, 200L, ScreenObservationOrigin.MODEL_INSPECTION)

        assertEquals(1, journal.snapshot().size)
        assertEquals(200L, journal.snapshot().single().observedAtUptimeMillis)
    }

    @Test
    fun journalEnforcesItsEntryLimit() {
        val journal = ScreenObservationJournal(maxEntries = 3)
        repeat(10) { index ->
            journal.record(index.toString().padStart(64, '0'), index * 10L, ScreenObservationOrigin.MODEL_INSPECTION)
        }

        assertEquals(3, journal.snapshot().size)
    }

    @Test
    fun oldEntriesExpireByMonotonicAge() {
        val journal = ScreenObservationJournal(maxAgeMillis = 100L)
        journal.record(screenA, 100L, ScreenObservationOrigin.MODEL_INSPECTION)
        journal.record(screenB, 201L, ScreenObservationOrigin.POST_ACTION)

        assertEquals(listOf(screenB), journal.snapshot().map { it.fingerprint })
    }

    @Test
    fun monotonicClockRollbackClearsPreviousSessionHistory() {
        val journal = ScreenObservationJournal()
        journal.record(screenA, 100L, ScreenObservationOrigin.MODEL_INSPECTION)
        journal.record(screenB, 50L, ScreenObservationOrigin.MODEL_INSPECTION)

        assertEquals(listOf(screenB), journal.snapshot().map { it.fingerprint })
        assertFalse(journal.snapshot().single().fingerprint == screenA)
    }

    @Test
    fun rawTextIsRejectedInsteadOfBeingRetained() {
        val journal = ScreenObservationJournal()

        assertNull(journal.record("password=not-a-screen-hash", 100L, ScreenObservationOrigin.MODEL_INSPECTION))
        assertTrue(journal.snapshot().isEmpty())
    }

    @Test
    fun clearRemovesAllObservationMetadata() {
        val journal = ScreenObservationJournal()
        journal.record(screenA, 100L, ScreenObservationOrigin.MODEL_INSPECTION)

        journal.clear()

        assertTrue(journal.snapshot().isEmpty())
    }
}
