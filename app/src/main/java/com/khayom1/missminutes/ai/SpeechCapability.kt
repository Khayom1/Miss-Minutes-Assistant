package com.khayom1.missminutes.ai

import java.util.IllformedLocaleException
import java.util.Locale

/** A capability advertisement, not measured recognition accuracy or a capture permission. */
internal enum class SpeechCapability {
    INSTALLED_ON_DEVICE,
    DOWNLOAD_PENDING,
    DOWNLOAD_REQUIRED,
    ONLINE_ONLY,
    NOT_ADVERTISED,
    SERVICE_UNAVAILABLE,
    LANGUAGE_UNSUPPORTED,
    LANGUAGE_UNAVAILABLE,
    QUERY_UNKNOWN,
    QUERY_DENIED,
    QUERY_FAILED,
    QUERY_TIMED_OUT,
    CLOSED
}

internal data class SpeechSupportSnapshot(
    val installed: List<String> = emptyList(),
    val pending: List<String> = emptyList(),
    val supported: List<String> = emptyList(),
    val online: List<String> = emptyList()
)

private fun canonicalLanguageTag(tag: String): String? = try {
    Locale.Builder().setLanguageTag(tag).build().takeIf { it.language.isNotEmpty() }
        ?.toLanguageTag()?.takeUnless { it == "und" }
} catch (_: IllformedLocaleException) {
    null
}

/** Exact BCP 47 match: generic 'tg' or a different region is not proof of 'tg-TJ'. */
internal fun classifySpeechCapability(locale: Locale, snapshot: SpeechSupportSnapshot): SpeechCapability {
    val requested = canonicalLanguageTag(locale.toLanguageTag()) ?: return SpeechCapability.QUERY_UNKNOWN
    fun List<String>.advertisesRequestedLocale(): Boolean = any { canonicalLanguageTag(it) == requested }
    return when {
        snapshot.installed.advertisesRequestedLocale() -> SpeechCapability.INSTALLED_ON_DEVICE
        snapshot.pending.advertisesRequestedLocale() -> SpeechCapability.DOWNLOAD_PENDING
        snapshot.supported.advertisesRequestedLocale() -> SpeechCapability.DOWNLOAD_REQUIRED
        snapshot.online.advertisesRequestedLocale() -> SpeechCapability.ONLINE_ONLY
        else -> SpeechCapability.NOT_ADVERTISED
    }
}

internal sealed interface SpeechSupportOutcome {
    data class Snapshot(val value: SpeechSupportSnapshot) : SpeechSupportOutcome
    data class Failure(val capability: SpeechCapability) : SpeechSupportOutcome
}

/** Only support queries are possible through this interface; it cannot start speech or downloads. */
internal fun interface SpeechSupportBackend {
    fun query(locale: Locale, complete: (SpeechSupportOutcome) -> Unit): () -> Unit
}

/**
 * Single outstanding query. Call checks, callbacks and close on the same owner
 * thread (the Android adapter uses its main executor). A replaced, cancelled or
 * completed query cannot update the current locale's result.
 */
internal class LocalSpeechCapabilityChecker(private val backend: SpeechSupportBackend) {
    private class Pending(val locale: Locale, val complete: (SpeechCapability) -> Unit) {
        var release: (() -> Unit)? = null
    }

    private var active: Pending? = null
    private var closed = false

    fun check(locale: Locale, complete: (SpeechCapability) -> Unit) {
        cancel()
        if (closed) {
            complete(SpeechCapability.CLOSED)
            return
        }
        if (canonicalLanguageTag(locale.toLanguageTag()) == null) {
            complete(SpeechCapability.QUERY_UNKNOWN)
            return
        }
        val pending = Pending(locale, complete)
        active = pending
        val release = try {
            backend.query(locale) { outcome ->
                if (active === pending) {
                    active = null
                    pending.release?.let { runCatching(it) }
                    val capability = when (outcome) {
                        is SpeechSupportOutcome.Snapshot -> classifySpeechCapability(pending.locale, outcome.value)
                        is SpeechSupportOutcome.Failure -> outcome.capability
                    }
                    pending.complete(capability)
                }
            }
        } catch (error: RuntimeException) {
            if (active !== pending) throw error
            active = null
            complete(SpeechCapability.QUERY_FAILED)
            return
        }
        // A fake or unavailable service may complete synchronously before
        // returning its cleanup handle. Release it without touching a newer query.
        if (active === pending) pending.release = release else runCatching(release)
    }

    fun cancel() {
        val pending = active
        active = null
        pending?.release?.let { runCatching(it) }
    }

    fun close() {
        closed = true
        cancel()
    }
}
