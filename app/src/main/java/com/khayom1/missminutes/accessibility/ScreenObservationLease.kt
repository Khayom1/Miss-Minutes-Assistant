package com.khayom1.missminutes.accessibility

/**
 * A one-shot capability proving that the model was recently shown this exact screen.
 * The fingerprint is consumed before dispatch, including on mismatch or expiry.
 */
internal class ScreenObservationLease(
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS
) {
    private data class Observation(
        val fingerprint: String,
        val observedAtUptimeMillis: Long,
        val eventGeneration: Long
    )

    private var observation: Observation? = null

    init {
        require(maxAgeMillis > 0L)
    }

    @Synchronized
    fun record(
        fingerprint: String?,
        observedAtUptimeMillis: Long,
        eventGeneration: Long = 0L
    ) {
        observation = fingerprint
            ?.takeIf(String::isNotBlank)
            ?.takeIf { eventGeneration >= 0L && observedAtUptimeMillis >= 0L }
            ?.let { Observation(it, observedAtUptimeMillis, eventGeneration) }
    }

    @Synchronized
    fun consume(
        currentFingerprint: String?,
        nowUptimeMillis: Long,
        currentEventGeneration: Long = 0L
    ): Boolean {
        val recorded = observation
        observation = null
        if (recorded == null || currentFingerprint.isNullOrBlank() || currentEventGeneration < 0L) {
            return false
        }
        if (nowUptimeMillis < recorded.observedAtUptimeMillis) return false
        val age = nowUptimeMillis - recorded.observedAtUptimeMillis
        return age <= maxAgeMillis &&
            recorded.eventGeneration == currentEventGeneration &&
            recorded.fingerprint == currentFingerprint
    }

    @Synchronized
    fun clear() {
        observation = null
    }

    private companion object {
        const val DEFAULT_MAX_AGE_MILLIS = 15_000L
    }
}
