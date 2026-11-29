package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityActionRepeatGuardTest {
    @Test
    fun blocksThirdIdenticalAttemptAfterTwoUnchangedOutcomes() {
        val guard = AccessibilityActionRepeatGuard()
        val key = "tap-save@screen-a"

        assertTrue(guard.tryBegin(key))
        guard.complete(key, visibleChange = false)
        assertTrue(guard.tryBegin(key))
        guard.complete(key, visibleChange = false)
        assertFalse(guard.tryBegin(key))
    }

    @Test
    fun sameActionOnANewScreenHasAnIndependentRetryBudget() {
        val guard = AccessibilityActionRepeatGuard()
        guard.tryBegin("tap-save@screen-a")
        guard.complete("tap-save@screen-a", visibleChange = false)
        guard.tryBegin("tap-save@screen-a")
        guard.complete("tap-save@screen-a", visibleChange = false)

        assertFalse(guard.tryBegin("tap-save@screen-a"))
        assertTrue(guard.tryBegin("tap-save@screen-b"))
    }

    @Test
    fun visibleChangeResetsTheGuard() {
        val guard = AccessibilityActionRepeatGuard()
        repeat(2) {
            assertTrue(guard.tryBegin("tap-save"))
            guard.complete("tap-save", visibleChange = false)
        }
        assertFalse(guard.tryBegin("tap-save"))
        guard.complete("tap-save", visibleChange = true)
        assertTrue(guard.tryBegin("tap-save"))
    }

    @Test
    fun aDifferentActionResetsTheRetryBudget() {
        val guard = AccessibilityActionRepeatGuard()
        repeat(2) {
            assertTrue(guard.tryBegin("tap-save"))
            guard.complete("tap-save", visibleChange = false)
        }
        assertFalse(guard.tryBegin("tap-save"))
        assertTrue(guard.tryBegin("tap-cancel"))
    }

    @Test
    fun rejectedActionCanReleaseItsReservation() {
        val guard = AccessibilityActionRepeatGuard()
        assertTrue(guard.tryBegin("tap-save"))
        guard.abort("tap-save")
        assertTrue(guard.tryBegin("tap-save"))
    }
}
