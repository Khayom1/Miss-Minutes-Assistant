package com.khayom1.missminutes.ai

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechCapabilityTest {
    private val tajik = Locale.forLanguageTag("tg-TJ")
    private val russian = Locale.forLanguageTag("ru-RU")
    private val english = Locale.US

    @Test
    fun classifiesOnlyExactAdvertisedLocales() {
        val support = SpeechSupportSnapshot(
            installed = listOf("RU-ru", "tg", "en-GB"),
            pending = listOf("tg-TJ"),
            supported = listOf("en-US")
        )
        assertEquals(SpeechCapability.INSTALLED_ON_DEVICE, classifySpeechCapability(russian, support))
        assertEquals(SpeechCapability.DOWNLOAD_PENDING, classifySpeechCapability(tajik, support))
        assertEquals(SpeechCapability.DOWNLOAD_REQUIRED, classifySpeechCapability(english, support))
        assertEquals(SpeechCapability.NOT_ADVERTISED, classifySpeechCapability(tajik,
            SpeechSupportSnapshot(installed = listOf("tg", "tg-TJ-extra-invalid!", "tg_TJ", "tg-AF"))))
    }

    @Test
    fun distinguishesOnlineAndUnknownFromInstalled() {
        assertEquals(SpeechCapability.ONLINE_ONLY, classifySpeechCapability(tajik,
            SpeechSupportSnapshot(online = listOf("tg-TJ"))))
        assertEquals(SpeechCapability.NOT_ADVERTISED, classifySpeechCapability(tajik, SpeechSupportSnapshot()))
        assertEquals(SpeechCapability.QUERY_UNKNOWN, classifySpeechCapability(Locale.ROOT, SpeechSupportSnapshot()))
        assertEquals(SpeechCapability.INSTALLED_ON_DEVICE, classifySpeechCapability(tajik,
            SpeechSupportSnapshot(installed = listOf("tg-TJ"), online = listOf("tg-TJ"))))
    }

    private class FakeBackend : SpeechSupportBackend {
        data class Request(val locale: Locale, val complete: (SpeechSupportOutcome) -> Unit, var releases: Int = 0)
        val requests = mutableListOf<Request>()
        override fun query(locale: Locale, complete: (SpeechSupportOutcome) -> Unit): () -> Unit {
            val request = Request(locale, complete)
            requests += request
            return { request.releases++ }
        }
    }

    @Test
    fun replacementAndDuplicateCallbacksCannotUpdateCurrentLocale() {
        val backend = FakeBackend()
        val checker = LocalSpeechCapabilityChecker(backend)
        val results = mutableListOf<SpeechCapability>()
        checker.check(tajik, { results.add(it) })
        checker.check(russian, { results.add(it) })
        assertEquals(1, backend.requests[0].releases)
        backend.requests[0].complete(SpeechSupportOutcome.Snapshot(SpeechSupportSnapshot(installed = listOf("tg-TJ"))))
        backend.requests[1].complete(SpeechSupportOutcome.Snapshot(SpeechSupportSnapshot(installed = listOf("ru-RU"))))
        backend.requests[1].complete(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_FAILED))
        assertEquals(listOf(SpeechCapability.INSTALLED_ON_DEVICE), results)
        assertEquals(1, backend.requests[1].releases)
    }

    @Test
    fun cancelCloseAndInvalidLocaleNeverStartAnUnexpectedQuery() {
        val backend = FakeBackend()
        val checker = LocalSpeechCapabilityChecker(backend)
        val results = mutableListOf<SpeechCapability>()
        checker.check(Locale.ROOT, { results.add(it) })
        checker.check(tajik, { results.add(it) })
        checker.cancel()
        backend.requests.single().complete(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_TIMED_OUT))
        checker.check(english, { results.add(it) })
        checker.close()
        checker.close()
        backend.requests.last().complete(SpeechSupportOutcome.Snapshot(SpeechSupportSnapshot(installed = listOf("en-US"))))
        checker.check(tajik, { results.add(it) })
        assertEquals(listOf(SpeechCapability.QUERY_UNKNOWN, SpeechCapability.CLOSED), results)
        assertEquals(listOf(1, 1), backend.requests.map { it.releases })
    }

    @Test
    fun synchronousFailureReleasesHandleAndDistinguishesReason() {
        var released = 0
        val checker = LocalSpeechCapabilityChecker(SpeechSupportBackend { _, complete ->
            complete(SpeechSupportOutcome.Failure(SpeechCapability.SERVICE_UNAVAILABLE))
            val release: () -> Unit = { released++ }
            release
        })
        val results = mutableListOf<SpeechCapability>()
        checker.check(tajik, { results.add(it) })
        checker.cancel()
        assertEquals(listOf(SpeechCapability.SERVICE_UNAVAILABLE), results)
        assertEquals(1, released)
    }

    @Test
    fun backendFailureIsNotMistakenForNoSpeechOrInstalledLanguage() {
        val checker = LocalSpeechCapabilityChecker(SpeechSupportBackend { _, _ ->
            throw IllegalStateException("synthetic service creation failure")
        })
        val results = mutableListOf<SpeechCapability>()
        checker.check(tajik, { results.add(it) })
        assertEquals(listOf(SpeechCapability.QUERY_FAILED), results)
    }
}
