package com.khayom1.missminutes.accessibility

import com.khayom1.missminutes.plugins.AndroidAccessibilityAutomationPlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenActionVerificationTest {
    @Test
    fun changedScreenIsReportedAsAVisibleResponse() {
        assertEquals(
            ScreenActionVerification.VISIBLE_CHANGE,
            classifyScreenActionVerification("package\nButton@0,0-10,10|Next", "package\nButton@0,0-10,10|Done")
        )
    }

    @Test
    fun unchangedScreenDoesNotClaimTheRequestedOutcomeWasVerified() {
        assertEquals(
            ScreenActionVerification.NO_VISIBLE_CHANGE,
            classifyScreenActionVerification("same-screen", "same-screen")
        )
    }

    @Test
    fun missingSnapshotsFailClosed() {
        assertEquals(
            ScreenActionVerification.UNAVAILABLE,
            classifyScreenActionVerification("before", null)
        )
        assertEquals(
            ScreenActionVerification.UNAVAILABLE,
            classifyScreenActionVerification(null, "after")
        )
    }

    @Test
    fun actionVerificationBudgetFitsTheAccessibilityPluginTimeout() {
        assertTrue(
            AccessibilityAutomationService.ACTION_VERIFICATION_BUDGET_MS + 250L <
                AndroidAccessibilityAutomationPlugin.PLUGIN_EXECUTION_TIMEOUT_MS
        )
    }

    @Test
    fun actionDispatchRequiresTheExactFreshObservation() {
        assertTrue(isScreenObservationFresh("screen-a", "screen-a"))
        assertFalse(isScreenObservationFresh("screen-a", "screen-b"))
        assertFalse(isScreenObservationFresh("screen-a", null))
        assertFalse(isScreenObservationFresh(null, "screen-a"))
        assertFalse(isScreenObservationFresh("", "screen-a"))
    }
}
