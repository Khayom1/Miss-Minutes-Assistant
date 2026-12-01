package com.khayom1.missminutes.a2a

/**
 * Deduplicates in-flight Agent Card discovery and applies a monotonic failure cooldown.
 * Invocation calls are deliberately outside this helper and are never retried.
 */
internal class A2aDiscoveryCooldown(
    private val cooldownNanos: Long = DEFAULT_COOLDOWN_NANOS,
    private val nanoTime: () -> Long = System::nanoTime
) {
    private val inFlight = mutableSetOf<String>()
    private val retryAtNanos = mutableMapOf<String, Long>()

    init {
        require(cooldownNanos > 0L)
    }

    @Synchronized
    fun tryStart(agentId: String): Boolean {
        require(agentId.isNotBlank())
        if (agentId in inFlight) return false
        val retryAt = retryAtNanos[agentId]
        if (retryAt != null) {
            if (nanoTime() - retryAt < 0L) return false
            retryAtNanos.remove(agentId)
        }
        return inFlight.add(agentId)
    }

    @Synchronized
    fun recordSuccess(agentId: String) {
        inFlight.remove(agentId)
        retryAtNanos.remove(agentId)
    }

    @Synchronized
    fun recordFailure(agentId: String) {
        if (inFlight.remove(agentId)) {
            retryAtNanos[agentId] = nanoTime() + cooldownNanos
        }
    }

    /** Cancellation releases the in-flight slot without recording a network failure. */
    @Synchronized
    fun release(agentId: String) {
        inFlight.remove(agentId)
    }

    @Synchronized
    fun clear(agentId: String) {
        inFlight.remove(agentId)
        retryAtNanos.remove(agentId)
    }

    @Synchronized
    fun isCoolingDown(agentId: String): Boolean {
        val retryAt = retryAtNanos[agentId] ?: return false
        if (nanoTime() - retryAt < 0L) return true
        retryAtNanos.remove(agentId)
        return false
    }

    @Synchronized
    fun isInFlight(agentId: String): Boolean = agentId in inFlight

    private companion object {
        const val DEFAULT_COOLDOWN_NANOS = 60_000_000_000L
    }
}
