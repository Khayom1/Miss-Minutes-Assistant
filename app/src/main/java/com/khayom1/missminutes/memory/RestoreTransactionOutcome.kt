package com.khayom1.missminutes.memory

/** Only this local restore transaction; never compensation/replay authority. */
internal sealed interface RestoreTransactionOutcome<out T> {
    data class NotStarted(val cause: Exception) : RestoreTransactionOutcome<Nothing>
    data class RolledBack(val cause: Exception) : RestoreTransactionOutcome<Nothing>
    data class Unknown(val cause: Exception) : RestoreTransactionOutcome<Nothing>
    data class Committed<T>(val value: T) : RestoreTransactionOutcome<T>
}

/**
 * Synchronous, top-level, single-connection boundary. The witness must be an
 * opaque fresh owner-scoped token written by body in the SAME transaction.
 * No retry, compensation, second end, or attempt to infer a lost return value.
 */
internal object RestoreTransactionBoundary {
    fun <T : Any, W : Any> execute(
        inTransaction: () -> Boolean,
        begin: () -> Unit,
        markSuccessful: () -> Unit,
        end: () -> Unit,
        witness: () -> W?,
        body: () -> T
    ): RestoreTransactionOutcome<T> {
        try {
            if (inTransaction()) return RestoreTransactionOutcome.NotStarted(
                IllegalStateException("Nested local restore cannot establish an outcome."))
        } catch (failure: Exception) {
            return RestoreTransactionOutcome.NotStarted(failure)
        }
        try { begin() } catch (failure: Exception) {
            // Begin might have partially acquired transaction state. Never
            // end a transaction whose successful acquisition was not observed.
            return RestoreTransactionOutcome.Unknown(failure)
        }
        var markedAttempt = false
        var bodyFailure: Exception? = null
        var endFailure: Exception? = null
        var value: T? = null
        var expected: W? = null
        try {
            val before = witness()
            value = body()
            expected = checkNotNull(witness()) { "Restore transaction witness missing." }
            check(expected != before) { "Restore transaction witness unchanged." }
            markedAttempt = true
            markSuccessful()
        } catch (failure: Exception) {
            bodyFailure = failure
        } finally {
            // A fatal Error still runs cleanup and propagates; it is never a
            // typed rollback claim. If end throws, suppress it only on the
            // retained ordinary exception; never replace an unknown with rollback.
            try { end() } catch (failure: Exception) { endFailure = failure }
        }
        if (endFailure != null) {
            bodyFailure?.let { if (it !== endFailure) endFailure.addSuppressed(it) }
            return RestoreTransactionOutcome.Unknown(endFailure)
        }
        try {
            check(!inTransaction()) { "Restore transaction did not end." }
        } catch (failure: Exception) {
            bodyFailure?.let { if (it !== failure) failure.addSuppressed(it) }
            return RestoreTransactionOutcome.Unknown(failure)
        }
        if (bodyFailure != null) {
            return if (markedAttempt) RestoreTransactionOutcome.Unknown(bodyFailure)
            else RestoreTransactionOutcome.RolledBack(bodyFailure)
        }
        return try {
            // Android can end an outer successful-marked transaction normally
            // after a failed nested transaction. A matching durable witness is
            // necessary; a later concurrent replacement also means Unknown.
            check(expected != null && witness() == expected) { "Restore commit not observed." }
            RestoreTransactionOutcome.Committed(checkNotNull(value))
        } catch (failure: Exception) { RestoreTransactionOutcome.Unknown(failure) }
    }
}
