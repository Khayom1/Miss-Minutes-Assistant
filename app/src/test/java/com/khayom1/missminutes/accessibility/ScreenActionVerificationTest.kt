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
    fun treeReadStopsAtItsDeadlineAndHardVisitedNodeLimit() {
        assertTrue(isAccessibilityTreeReadBudgetExceeded(250L, 250L, 0, 160))
        assertTrue(isAccessibilityTreeReadBudgetExceeded(249L, 250L, 160, 160))
        assertFalse(isAccessibilityTreeReadBudgetExceeded(249L, 250L, 159, 160))
    }

    @Test
    fun pendingTreeNodesCannotExceedTheHardVisitCap() {
        assertTrue(canQueueAccessibilityTreeNode(159, 0, 160))
        assertFalse(canQueueAccessibilityTreeNode(159, 1, 160))
        assertFalse(canQueueAccessibilityTreeNode(160, 0, 160))
    }

    @Test
    fun truncatedScreenObservationAlwaysKeepsItsMarkerWithinTheOutputBudget() {
        val rendered = formatAccessibilityScreenSnapshot(
            packageName = "com.example.test",
            nodeLines = listOf("x".repeat(512)),
            truncated = false,
            maxCharacters = 160
        )

        assertTrue(rendered.length <= 160)
        assertTrue(rendered.endsWith(ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER))
    }

    @Test
    fun boundedContextNoteCannotPushScreenSnapshotPastItsOutputLimit() {
        val rendered = formatAccessibilityScreenSnapshot(
            packageName = "com.example.test",
            nodeLines = listOf("button"),
            truncated = false,
            maxCharacters = 220,
            contextNote = "The foreground screen differs from the previous model observation."
        )

        assertTrue(rendered.length <= 220)
        assertTrue(rendered.contains("differs from the previous model observation"))
    }

    @Test
    fun oversizedContextNoteIsTruncatedAndMarkerStillFitsOutputBudget() {
        val rendered = formatAccessibilityScreenSnapshot(
            packageName = "com.example.test",
            nodeLines = listOf("button"),
            truncated = false,
            maxCharacters = 220,
            contextNote = "x".repeat(180)
        )

        assertTrue(rendered.length <= 220)
        assertTrue(rendered.endsWith(ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER))
    }

    @Test
    fun fingerprintFailsClosedInsteadOfHashingOnlyAnOversizedPrefix() {
        assertTrue(canAppendScreenFingerprint(5_990, 10, 6_000))
        assertFalse(canAppendScreenFingerprint(5_990, 11, 6_000))
        assertFalse(canAppendScreenFingerprint(6_001, 0, 6_000))
    }

    @Test
    fun onlyCompleteRenderedObservationsCanIssueActionLeases() {
        val complete = formatAccessibilityScreenSnapshot(
            packageName = "com.example.test",
            nodeLines = listOf("button"),
            truncated = false,
            maxCharacters = 220
        )
        val nodeTruncated = formatAccessibilityScreenSnapshot(
            packageName = "com.example.test",
            nodeLines = listOf("button"),
            truncated = true,
            maxCharacters = 220
        )
        val characterTruncated = formatAccessibilityScreenSnapshot(
            packageName = "com.example.test",
            nodeLines = listOf("x".repeat(512)),
            truncated = false,
            maxCharacters = 160
        )

        assertTrue(canIssueScreenObservationLease(false, complete))
        assertFalse(canIssueScreenObservationLease(true, nodeTruncated))
        assertFalse(canIssueScreenObservationLease(false, characterTruncated))
    }

    @Test
    fun observationLeaseIsBounded() {
        assertTrue(AccessibilityAutomationService.SCREEN_OBSERVATION_LEASE_MS in 1L..15_000L)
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
