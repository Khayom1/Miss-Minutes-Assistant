package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityServiceLifecycleTest {
    @Test
    fun currentServiceInstanceOwnsSharedStateCleanup() {
        val currentService = Any()

        assertTrue(isCurrentAccessibilityServiceInstance(currentService, currentService))
    }

    @Test
    fun staleServiceCannotClearStateOwnedByReplacementInstance() {
        val currentService = Any()
        val destroyedService = Any()

        assertFalse(isCurrentAccessibilityServiceInstance(currentService, destroyedService))
    }

    @Test
    fun absentCurrentServiceDoesNotGrantCleanupOwnership() {
        assertFalse(isCurrentAccessibilityServiceInstance(null, Any()))
    }
}
