package com.khayom1.missminutes.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Actual stop helper and RecognitionSession; no platform provider or microphone. */
@RunWith(AndroidJUnit4::class)
class RoleRecognitionStopFailureTest {
    private class Handle { var releases = 0 }
    private val failure = IllegalStateException("synthetic stop failure")

    @Test fun synchronousFailureRetiresBeforeCleanupAndError() {
        val sessions = RecognitionSession<Handle>()
        val handle = Handle()
        val id = sessions.begin(handle)
        var errors = 0
        var retiredBeforeRelease = false
        var releaseBeforeError = false
        stopRoleRecognition(sessions, stop = { throw failure }, release = {
            retiredBeforeRelease = !sessions.isCurrent(id, it) && !sessions.finish(id, it)
            it.releases++
        }, error = {
            releaseBeforeError = sessions.current() == null && handle.releases == 1
            errors++
        })
        assertTrue(retiredBeforeRelease)
        assertTrue(releaseBeforeError)
        assertEquals(1, errors)
        assertFalse(sessions.finish(id, handle))
    }

    @Test fun ordinaryStopLeavesSessionForNormalTerminalCallback() {
        val sessions = RecognitionSession<Handle>()
        val handle = Handle(); val id = sessions.begin(handle)
        var stopped: Handle? = null
        var unexpected = 0
        stopRoleRecognition(sessions, stop = { stopped = it },
            release = { unexpected++ }, error = { unexpected++ })
        assertSame(handle, stopped)
        assertEquals(0, unexpected)
        assertTrue(sessions.finish(id,handle))
    }

    @Test fun terminalCallbackInsideStopSuppressesSecondTerminalAfterThrow() {
        val sessions = RecognitionSession<Handle>()
        val handle = Handle(); val id = sessions.begin(handle)
        var completed = false
        var unexpected = 0
        stopRoleRecognition(sessions, stop = {
            completed = sessions.finish(id, it); it.releases++
            throw failure
        }, release = { unexpected++ }, error = { unexpected++ })
        assertTrue(completed)
        assertEquals(0, unexpected)
        assertEquals(1, handle.releases)
    }

    @Test fun replacementInsideFailedStopSurvives() {
        val sessions = RecognitionSession<Handle>()
        val old = Handle(); sessions.begin(old)
        val next = Handle()
        var nextId = -1L
        var cancelled: Handle? = null
        var unexpected = 0
        stopRoleRecognition(sessions, stop = {
            cancelled = sessions.cancel(); old.releases++
            nextId = sessions.begin(next)
            throw failure
        }, release = { unexpected++ }, error = { unexpected++ })
        assertSame(old, cancelled)
        assertEquals(0, unexpected)
        assertTrue(sessions.isCurrent(nextId,next))
        assertEquals(1,old.releases)
        assertEquals(0,next.releases)
    }

    @Test fun cleanupReplacementOrCompletedReplacementSuppressesObsoleteError() {
        for (complete in listOf(false,true)) {
            val sessions = RecognitionSession<Handle>()
            val old = Handle(); sessions.begin(old)
            val next = Handle()
            var nextId = -1L
            var completed = false
            var errors = 0
            stopRoleRecognition(sessions, stop = { throw failure }, release = {
                it.releases++
                nextId = sessions.begin(next)
                if (complete) completed = sessions.finish(nextId,next)
            }, error = { errors++ })
            assertEquals(0, errors)
            assertEquals(complete, completed)
            assertEquals(!complete,sessions.isCurrent(nextId,next))
            assertEquals(1,old.releases)
            assertEquals(0,next.releases)
        }
    }

    @Test fun noSessionRetainsExistingErrorAndThrowingErrorDoesNotReviveFailedSession() {
        val sessions = RecognitionSession<Handle>()
        var errors = 0
        var unexpected = 0
        stopRoleRecognition(sessions,stop={unexpected++},release={unexpected++},error={errors++})
        assertEquals(0, unexpected)
        val handle=Handle(); val id=sessions.begin(handle)
        stopRoleRecognition(sessions,stop={throw failure},release={it.releases++},error={errors++;throw failure})
        assertEquals(2,errors)
        assertEquals(1,handle.releases)
        assertFalse(sessions.isCurrent(id,handle))
    }
}
