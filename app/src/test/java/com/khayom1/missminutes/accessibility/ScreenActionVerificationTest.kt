package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertEquals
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
}
