package com.khayom1.missminutes.accessibility

internal enum class ScreenChangeWatchDecision {
    WAITING,
    CHANGED,
    NO_CHANGE,
    UNAVAILABLE
}

/**
 * One-shot post-action watcher. It accepts only bounded samples within a short monotonic window.
 * A change observed after the deadline is not attributed to the action and fails closed.
 */
internal class ScreenChangeWatch(
    private val baselineFingerprint: String,
    private val startedAtUptimeMillis: Long,
    private val windowMillis: Long,
    private val maxSamples: Int = MAX_SAMPLES
) {
    private val deadlineUptimeMillis = startedAtUptimeMillis + windowMillis
    private var samples = 0
    private var terminalDecision: ScreenChangeWatchDecision? = null

    init {
        require(baselineFingerprint.isNotBlank())
        require(startedAtUptimeMillis >= 0L)
        require(windowMillis in 1L..MAX_WINDOW_MILLIS)
        require(maxSamples in 1..MAX_SAMPLES)
    }

    @Synchronized
    fun observe(currentFingerprint: String?, nowUptimeMillis: Long): ScreenChangeWatchDecision {
        terminalDecision?.let { return it }
        if (nowUptimeMillis < startedAtUptimeMillis) {
            return finish(ScreenChangeWatchDecision.UNAVAILABLE)
        }
        if (nowUptimeMillis > deadlineUptimeMillis) {
            return finish(
                if (currentFingerprint == baselineFingerprint) {
                    ScreenChangeWatchDecision.NO_CHANGE
                } else {
                    ScreenChangeWatchDecision.UNAVAILABLE
                }
            )
        }

        samples++
        if (currentFingerprint.isNullOrBlank()) {
            return finish(ScreenChangeWatchDecision.UNAVAILABLE)
        }
        if (currentFingerprint != baselineFingerprint) {
            return finish(ScreenChangeWatchDecision.CHANGED)
        }
        if (nowUptimeMillis >= deadlineUptimeMillis) {
            return finish(ScreenChangeWatchDecision.NO_CHANGE)
        }
        if (samples >= maxSamples) {
            return finish(ScreenChangeWatchDecision.UNAVAILABLE)
        }
        return ScreenChangeWatchDecision.WAITING
    }

    private fun finish(decision: ScreenChangeWatchDecision): ScreenChangeWatchDecision {
        terminalDecision = decision
        return decision
    }

    internal companion object {
        const val MAX_WINDOW_MILLIS = 750L
        const val MAX_SAMPLES = 6
    }
}
