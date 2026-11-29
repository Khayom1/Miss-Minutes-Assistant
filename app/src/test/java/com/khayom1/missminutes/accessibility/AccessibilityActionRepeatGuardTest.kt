package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityActionRepeatGuardTest {
    @Test
    fun blocksThirdIdenticalActionAfterTwoUnchangedOutcomes() {
        val guard = AccessibilityActionRepeatGuard()

        assertFalse(guard.shouldBlock("tap-save"))
        guard.record("tap-save", visibleChange = false)
        assertFalse(guard.shouldBlock("tap-save"))
        guard.record("tap-save", visibleChange = false)
        assertTrue(guard.shouldBlock("tap-save"))
    }

    @Test
    fun differentActionResetsTheUnchangedAttemptCounter() {
        val guard = AccessibilityActionRepeatGuard()
        guard.record("tap-save", visibleChange = false)
        guard.record("tap-save", visibleChange = false)

        assertFalse(guard.shouldBlock("tap-cancel"))
        guard.record("tap-cancel", visibleChange = false)
        assertFalse(guard.shouldBlock("tap-cancel"))
    }

    @Test
    fun sameActionOnANewScreenHasAnIndependentRetryBudget() {
        val guard = AccessibilityActionRepeatGuard()
        guard.record("tap-save@screen-a", visibleChange = false)
        guard.record("tap-save@screen-a", visibleChange = false)

        assertTrue(guard.shouldBlock("tap-save@screen-a"))
        assertFalse(guard.shouldBlock("tap-save@screen-b"))
    }

    @Test
    fun visibleChangeResetsTheLoopGuard() {
        val guard = AccessibilityActionRepeatGuard()
        guard.record("tap-save", visibleChange = false)
        guard.record("tap-save", visibleChange = false)

        guard.record("tap-save", visibleChange = true)

        assertFalse(guard.shouldBlock("tap-save"))
    }

    @Test
    fun uncertainOutcomesCountAsUnchangedForRetryProtection() {
        val guard = AccessibilityActionRepeatGuard()
        guard.record("tap-save", visibleChange = false)
        guard.record("tap-save", visibleChange = false)

        assertTrue(guard.shouldBlock("tap-save"))
    }
}
