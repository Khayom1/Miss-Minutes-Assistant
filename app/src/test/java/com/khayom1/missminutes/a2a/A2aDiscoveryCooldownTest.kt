package com.khayom1.missminutes.a2a

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class A2aDiscoveryCooldownTest {
    @Test
    fun concurrentRefreshesDoNotStartDuplicateDiscovery() {
        val cooldown = A2aDiscoveryCooldown()
        assertTrue(cooldown.tryStart("agent-1"))
        assertFalse(cooldown.tryStart("agent-1"))
        assertTrue(cooldown.isInFlight("agent-1"))

        cooldown.recordSuccess("agent-1")

        assertFalse(cooldown.isInFlight("agent-1"))
        assertTrue(cooldown.tryStart("agent-1"))
    }

    @Test
    fun failedDiscoveryWaitsForTheMonotonicCooldownDeadline() {
        var now = 0L
        val cooldown = A2aDiscoveryCooldown(cooldownNanos = 100L, nanoTime = { now })

        assertTrue(cooldown.tryStart("agent-1"))
        cooldown.recordFailure("agent-1")
        assertTrue(cooldown.isCoolingDown("agent-1"))
        assertFalse(cooldown.tryStart("agent-1"))

        now = 99L
        assertFalse(cooldown.tryStart("agent-1"))
        now = 100L
        assertFalse(cooldown.isCoolingDown("agent-1"))
        assertTrue(cooldown.tryStart("agent-1"))
    }

    @Test
    fun successfulDiscoveryClearsAnExpiredFailureWindow() {
        var now = 0L
        val cooldown = A2aDiscoveryCooldown(cooldownNanos = 10L, nanoTime = { now })

        assertTrue(cooldown.tryStart("agent-1"))
        cooldown.recordFailure("agent-1")
        now = 10L
        assertTrue(cooldown.tryStart("agent-1"))
        cooldown.recordSuccess("agent-1")

        assertFalse(cooldown.isCoolingDown("agent-1"))
        assertTrue(cooldown.tryStart("agent-1"))
    }

    @Test
    fun cancellationReleasesInFlightStateWithoutStartingCooldown() {
        val cooldown = A2aDiscoveryCooldown()
        assertTrue(cooldown.tryStart("agent-1"))

        cooldown.release("agent-1")

        assertFalse(cooldown.isInFlight("agent-1"))
        assertFalse(cooldown.isCoolingDown("agent-1"))
        assertTrue(cooldown.tryStart("agent-1"))
    }

    @Test
    fun cooldownsAreIsolatedBetweenAgents() {
        var now = 0L
        val cooldown = A2aDiscoveryCooldown(cooldownNanos = 50L, nanoTime = { now })

        assertTrue(cooldown.tryStart("agent-1"))
        cooldown.recordFailure("agent-1")

        assertFalse(cooldown.tryStart("agent-1"))
        assertTrue(cooldown.tryStart("agent-2"))
        cooldown.recordSuccess("agent-2")
        now = 50L
        assertTrue(cooldown.tryStart("agent-1"))
    }

    @Test
    fun clearingAnAgentRemovesItsCooldownAndInFlightReservation() {
        var now = 0L
        val cooldown = A2aDiscoveryCooldown(cooldownNanos = 50L, nanoTime = { now })
        assertTrue(cooldown.tryStart("agent-1"))
        cooldown.recordFailure("agent-1")
        assertFalse(cooldown.tryStart("agent-1"))

        cooldown.clear("agent-1")

        assertFalse(cooldown.isCoolingDown("agent-1"))
        assertTrue(cooldown.tryStart("agent-1"))
    }
}
