package com.khayom1.missminutes.accessibility

import java.util.ArrayDeque

internal enum class ScreenObservationOrigin {
    MODEL_INSPECTION,
    POST_ACTION
}

internal data class ScreenObservationJournalEntry(
    val fingerprint: String,
    val observedAtUptimeMillis: Long,
    val origin: ScreenObservationOrigin
)

internal data class ScreenObservationJournalUpdate(
    val changedSinceLastInspection: Boolean,
    val revisitedRecentScreen: Boolean,
    val retainedEntryCount: Int
)

/**
 * A short-lived, fingerprint-only history for explicit screen observations.
 *
 * It never stores labels, coordinates, text, node identifiers, or action arguments.
 * The ring is cleared with the AccessibilityService lifecycle and expires old entries.
 */
internal class ScreenObservationJournal(
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxAgeMillis: Long = MAX_AGE_MILLIS
) {
    private val entries = ArrayDeque<ScreenObservationJournalEntry>()

    init {
        require(maxEntries in 1..MAX_ENTRIES)
        require(maxAgeMillis in 1L..MAX_AGE_MILLIS)
    }

    @Synchronized
    fun record(
        fingerprint: String?,
        observedAtUptimeMillis: Long,
        origin: ScreenObservationOrigin
    ): ScreenObservationJournalUpdate? {
        val digest = fingerprint?.takeIf(::isSha256Fingerprint) ?: return null
        if (observedAtUptimeMillis < 0L) return null

        val latest = entries.lastOrNull()
        if (latest != null && observedAtUptimeMillis < latest.observedAtUptimeMillis) {
            entries.clear()
        }
        pruneExpired(observedAtUptimeMillis)

        val previous = entries.lastOrNull()
        val previousInspection = entries.lastOrNull {
            it.origin == ScreenObservationOrigin.MODEL_INSPECTION
        }
        val priorVisits = entries.count { it.fingerprint == digest }
        val update = ScreenObservationJournalUpdate(
            changedSinceLastInspection = origin == ScreenObservationOrigin.MODEL_INSPECTION &&
                previousInspection != null && previousInspection.fingerprint != digest,
            revisitedRecentScreen = priorVisits > 0 && previous?.fingerprint != digest,
            retainedEntryCount = entries.size
        )

        if (previous?.fingerprint == digest && previous.origin == origin) {
            entries.removeLast()
            entries.addLast(previous.copy(observedAtUptimeMillis = observedAtUptimeMillis))
        } else {
            entries.addLast(
                ScreenObservationJournalEntry(
                    fingerprint = digest,
                    observedAtUptimeMillis = observedAtUptimeMillis,
                    origin = origin
                )
            )
            while (entries.size > maxEntries) entries.removeFirst()
        }
        return update.copy(retainedEntryCount = entries.size)
    }

    @Synchronized
    fun snapshot(): List<ScreenObservationJournalEntry> = entries.toList()

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun pruneExpired(nowUptimeMillis: Long) {
        while (entries.isNotEmpty()) {
            val age = nowUptimeMillis - entries.first().observedAtUptimeMillis
            if (age <= maxAgeMillis) break
            entries.removeFirst()
        }
    }

    private fun isSha256Fingerprint(value: String): Boolean =
        value.length == SHA256_HEX_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }

    private companion object {
        const val MAX_ENTRIES = 12
        const val MAX_AGE_MILLIS = 30_000L
        const val SHA256_HEX_LENGTH = 64
    }
}
