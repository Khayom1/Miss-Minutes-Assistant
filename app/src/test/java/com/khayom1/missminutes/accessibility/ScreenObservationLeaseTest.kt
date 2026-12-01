package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenObservationLeaseTest {
    @Test
    fun matchingObservationCanBeConsumedOnlyOnce() {
        val lease = ScreenObservationLease(maxAgeMillis = 1_000L)
        lease.record("screen-a", 100L)

        assertTrue(lease.consume("screen-a", 101L))
        assertFalse(lease.consume("screen-a", 102L))
    }

    @Test
    fun changedScreenConsumesTheLeaseAndRequiresAnotherInspection() {
        val lease = ScreenObservationLease()
        lease.record("screen-a", 100L)

        assertFalse(lease.consume("screen-b", 101L))
        assertFalse(lease.consume("screen-a", 102L))
    }

    @Test
    fun expiredAndTimeReversedObservationsFailClosed() {
        val expired = ScreenObservationLease(maxAgeMillis = 10L)
        expired.record("screen-a", 100L)
        assertFalse(expired.consume("screen-a", 111L))

        val reversed = ScreenObservationLease(maxAgeMillis = 10L)
        reversed.record("screen-a", 100L)
        assertFalse(reversed.consume("screen-a", 99L))
    }

    @Test
    fun blankFingerprintsCannotAuthorizeAnAction() {
        val lease = ScreenObservationLease()
        lease.record("  ", 100L)
        assertFalse(lease.consume("screen-a", 101L))

        lease.record("screen-a", 102L)
        assertFalse(lease.consume(" ", 103L))
    }

    @Test
    fun newestObservationReplacesThePreviousOne() {
        val lease = ScreenObservationLease()
        lease.record("screen-a", 100L)
        lease.record("screen-b", 200L)

        assertFalse(lease.consume("screen-a", 201L))
        lease.record("screen-b", 202L)
        assertTrue(lease.consume("screen-b", 203L))
    }

    @Test
    fun accessibilityEventInvalidatesLeaseEvenWhenFingerprintIsUnchanged() {
        val lease = ScreenObservationLease()
        lease.record("screen-a", 100L, eventGeneration = 7L)

        assertFalse(lease.consume("screen-a", 101L, currentEventGeneration = 8L))
        assertFalse(lease.consume("screen-a", 102L, currentEventGeneration = 7L))
    }

    @Test
    fun unchangedEventGenerationAllowsOneShotConsumption() {
        val lease = ScreenObservationLease()
        lease.record("screen-a", 100L, eventGeneration = 7L)

        assertTrue(lease.consume("screen-a", 101L, currentEventGeneration = 7L))
        assertFalse(lease.consume("screen-a", 102L, currentEventGeneration = 7L))
    }
}
