package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenChangeWatchTest {
    @Test
    fun changedScreenCompletesTheWatchImmediately() {
        val watch = ScreenChangeWatch("screen-a", 100L, 750L)

        assertEquals(ScreenChangeWatchDecision.WAITING, watch.observe("screen-a", 200L))
        assertEquals(ScreenChangeWatchDecision.CHANGED, watch.observe("screen-b", 300L))
        assertEquals(ScreenChangeWatchDecision.CHANGED, watch.observe("screen-a", 400L))
    }

    @Test
    fun unchangedScreenExpiresAsNoChange() {
        val watch = ScreenChangeWatch("screen-a", 100L, 300L)

        assertEquals(ScreenChangeWatchDecision.WAITING, watch.observe("screen-a", 200L))
        assertEquals(ScreenChangeWatchDecision.NO_CHANGE, watch.observe("screen-a", 400L))
    }

    @Test
    fun missingSnapshotFailsClosed() {
        val watch = ScreenChangeWatch("screen-a", 100L, 300L)

        assertEquals(ScreenChangeWatchDecision.UNAVAILABLE, watch.observe(null, 200L))
    }

    @Test
    fun lateScreenChangeIsNotAttributedToTheAction() {
        val watch = ScreenChangeWatch("screen-a", 100L, 300L)

        assertEquals(ScreenChangeWatchDecision.UNAVAILABLE, watch.observe("screen-b", 401L))
    }

    @Test
    fun lateUnchangedScreenIsUnavailableRatherThanNoChange() {
        val watch = ScreenChangeWatch("screen-a", 100L, 300L)

        assertEquals(ScreenChangeWatchDecision.UNAVAILABLE, watch.observe("screen-a", 401L))
    }

    @Test
    fun reversedMonotonicTimeFailsClosed() {
        val watch = ScreenChangeWatch("screen-a", 100L, 300L)

        assertEquals(ScreenChangeWatchDecision.UNAVAILABLE, watch.observe("screen-a", 99L))
    }

    @Test
    fun sampleBudgetCannotBeExceededOrMistakenForNoChange() {
        val watch = ScreenChangeWatch("screen-a", 100L, 750L, maxSamples = 2)

        assertEquals(ScreenChangeWatchDecision.WAITING, watch.observe("screen-a", 200L))
        assertEquals(ScreenChangeWatchDecision.UNAVAILABLE, watch.observe("screen-a", 300L))
    }

    @Test
    fun watchWindowAndSampleCountAreHardBounded() {
        val watch = ScreenChangeWatch("screen-a", 0L, ScreenChangeWatch.MAX_WINDOW_MILLIS, maxSamples = 6)

        assertEquals(ScreenChangeWatchDecision.NO_CHANGE, watch.observe("screen-a", 750L))
    }
}
