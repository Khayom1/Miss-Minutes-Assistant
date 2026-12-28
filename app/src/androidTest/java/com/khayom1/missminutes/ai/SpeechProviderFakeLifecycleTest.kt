package com.khayom1.missminutes.ai

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Actual provider callback wiring on main, with no microphone or permission operation. */
@RunWith(AndroidJUnit4::class)
class SpeechProviderFakeLifecycleTest {
    private class FakeRecognizer : SpeechRecognizerHandle {
        lateinit var callbacks: RecognitionListener
        var intent: Intent? = null
        var startCount = 0
        var cancelCount = 0
        var destroyCount = 0
        var throwOnStart = false
        override fun setRecognitionListener(listener: RecognitionListener) { callbacks = listener }
        override fun startListening(intent: Intent) {
            this.intent = intent
            startCount++
            if (throwOnStart) throw IllegalStateException("synthetic start failure")
        }
        override fun cancel() { cancelCount++ }
        override fun destroy() { destroyCount++ }
        fun result(vararg words: String) {
            callbacks.onResults(Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, ArrayList(words.asList()))
            })
        }
        fun assertReleased() {
            assertEquals(1, cancelCount)
            assertEquals(1, destroyCount)
        }
    }

    private class FakeBackend : SpeechCaptureBackend {
        var available = true
        var eligibilityChecks = 0
        var throwOnCreate = false
        var throwOnStart = false
        val created = mutableListOf<FakeRecognizer>()
        override fun canStart(): Boolean { eligibilityChecks++; return available }
        override fun create(): SpeechRecognizerHandle {
            if (throwOnCreate) throw IllegalStateException("synthetic create failure")
            return FakeRecognizer().also { it.throwOnStart = throwOnStart; created.add(it) }
        }
    }

    private class FakeScheduler : SpeechDeadlineScheduler {
        data class Entry(val task: Runnable, val delay: Long)
        val posted = mutableListOf<Entry>()
        val active = linkedSetOf<Runnable>()
        var rejectNext = false
        var throwNext = false
        override fun postDelayed(task: Runnable, delayMillis: Long): Boolean {
            posted.add(Entry(task, delayMillis))
            if (throwNext) { throwNext = false; throw IllegalStateException("synthetic queue failure") }
            if (rejectNext) { rejectNext = false; return false }
            active.add(task)
            return true
        }
        override fun removeCallbacks(task: Runnable) { active.remove(task) }
        // Deliberately invoke even removed callbacks to exercise stale tickets.
        fun fire(entry: Entry) { active.remove(entry.task); entry.task.run() }
        fun assertOnly(delay: Long) {
            assertEquals(1, active.size)
            assertEquals(delay, posted.last().delay)
            assertTrue(active.contains(posted.last().task))
        }
    }

    private class Harness {
        val backend = FakeBackend()
        val queue = FakeScheduler()
        val provider = AndroidSpeechInputProvider(backend, queue)
        val results = mutableListOf<String>()
        var errors = 0
        fun start(locale: Locale = Locale.forLanguageTag("tg-TJ")) =
            provider.start(locale, { results.add(it) }, { errors++ })
        fun assertClean() { assertTrue(queue.active.isEmpty()) }
    }
    private fun onMain(action: () -> Unit) =
        InstrumentationRegistry.getInstrumentation().runOnMainSync { action() }

    @Test fun unavailableClosedAndOffMainNeverCreate() {
        val h = Harness()
        // This test thread is not the UI thread; no platform methods invoked.
        h.start()
        assertEquals(1, h.errors)
        assertEquals(0, h.backend.eligibilityChecks)
        onMain {
            h.backend.available = false
            h.start()
            assertEquals(2, h.errors)
            assertEquals(1, h.backend.eligibilityChecks)
            h.provider.close()
            h.backend.available = true
            h.start()
            assertEquals(3, h.errors)
            assertEquals(1, h.backend.eligibilityChecks)
            assertTrue(h.backend.created.isEmpty())
            h.assertClean()
        }
    }

    @Test fun startupDeadlineReleasesExactlyOnceAndNeverRetries() = onMain {
        val h = Harness()
        h.start()
        val r = h.backend.created.single()
        assertEquals(1, r.startCount)
        assertEquals("tg-TJ", r.intent?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertEquals(true, r.intent?.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
        assertEquals(false, r.intent?.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        h.queue.assertOnly(15_000L)
        val startup = h.queue.posted.single()
        h.queue.fire(startup)
        r.assertReleased()
        assertEquals(1, h.errors)
        r.result("late")
        r.callbacks.onError(SpeechRecognizer.ERROR_CLIENT)
        h.queue.fire(startup)
        assertEquals(1, h.errors)
        assertTrue(h.results.isEmpty())
        assertEquals(1, h.backend.created.size)
        h.assertClean()
    }

    @Test fun readyOrBeginningReleasesStartupAndEndpointOnlyArmsOnce() = onMain {
        for (beginning in listOf(false, true)) {
            val h = Harness()
            h.start()
            val r = h.backend.created.single()
            val startup = h.queue.posted.single()
            if (beginning) r.callbacks.onBeginningOfSpeech() else r.callbacks.onReadyForSpeech(null)
            h.assertClean()
            h.queue.fire(startup)
            r.callbacks.onBeginningOfSpeech()
            r.callbacks.onReadyForSpeech(null)
            assertEquals(0, h.errors)
            assertEquals(0, r.destroyCount)
            r.callbacks.onEndOfSpeech()
            h.queue.assertOnly(10_000L)
            val terminal = h.queue.posted.last()
            r.callbacks.onEndOfSpeech()
            assertEquals(2, h.queue.posted.size)
            r.result(" ", "  салом  ")
            assertEquals(listOf("салом"), h.results)
            assertEquals(0, h.errors)
            r.assertReleased()
            h.queue.fire(terminal)
            r.callbacks.onError(SpeechRecognizer.ERROR_CLIENT)
            assertEquals(0, h.errors)
            assertEquals(1, h.results.size)
            h.assertClean()
        }
    }

    @Test fun endpointWithoutReadinessAndMissingFinalIsBounded() = onMain {
        val h = Harness()
        h.start()
        val r = h.backend.created.single()
        val startup = h.queue.posted.single()
        r.callbacks.onEndOfSpeech()
        h.queue.assertOnly(10_000L)
        h.queue.fire(startup)
        r.callbacks.onReadyForSpeech(null)
        h.queue.assertOnly(10_000L)
        h.queue.fire(h.queue.posted.last())
        assertEquals(1, h.errors)
        assertTrue(h.results.isEmpty())
        r.assertReleased()
        h.assertClean()
    }

    @Test fun replacementStopAndCloseInvalidateAllOldCallbacksAndDeadlines() = onMain {
        val h = Harness()
        h.start()
        val old = h.backend.created.single()
        val oldStartup = h.queue.posted.single()
        old.callbacks.onEndOfSpeech()
        val oldTerminal = h.queue.posted.last()
        h.start(Locale.US)
        val now = h.backend.created.last()
        old.assertReleased()
        old.callbacks.onReadyForSpeech(null)
        old.callbacks.onBeginningOfSpeech()
        old.callbacks.onEndOfSpeech()
        old.result("stale")
        old.callbacks.onError(SpeechRecognizer.ERROR_CLIENT)
        h.queue.fire(oldStartup)
        h.queue.fire(oldTerminal)
        h.queue.assertOnly(15_000L)
        assertEquals(0, h.errors)
        assertTrue(h.results.isEmpty())
        assertEquals(0, now.destroyCount)
        h.provider.stop()
        now.assertReleased()
        h.queue.fire(h.queue.posted.last())
        now.result("stopped")
        h.provider.close()
        h.provider.close()
        h.provider.stop()
        h.start()
        assertEquals(1, h.errors)
        assertEquals(2, h.backend.created.size)
        assertTrue(h.results.isEmpty())
        h.assertClean()
    }

    @Test fun rejectedOrThrowingQueueFailsClosedBeforeCaptureOrAfterEndpoint() = onMain {
        for (throwing in listOf(false, true)) {
            val start = Harness()
            if (throwing) start.queue.throwNext = true else start.queue.rejectNext = true
            start.start()
            val r = start.backend.created.single()
            assertEquals(0, r.startCount)
            r.assertReleased()
            assertEquals(1, start.errors)
            start.queue.fire(start.queue.posted.single())
            assertEquals(1, start.errors)
            start.assertClean()

            val end = Harness()
            end.start()
            val active = end.backend.created.single()
            active.callbacks.onReadyForSpeech(null)
            if (throwing) end.queue.throwNext = true else end.queue.rejectNext = true
            active.callbacks.onEndOfSpeech()
            assertEquals(1, end.errors)
            active.assertReleased()
            active.result("late")
            end.queue.fire(end.queue.posted.last())
            assertEquals(1, end.errors)
            assertTrue(end.results.isEmpty())
            end.assertClean()
        }
    }

    @Test fun createStartAndBlankTerminalErrorsReleaseAndAllowExplicitRetry() = onMain {
        val h = Harness()
        h.backend.throwOnCreate = true
        h.start()
        assertEquals(1, h.errors)
        assertTrue(h.backend.created.isEmpty())
        h.assertClean()
        h.backend.throwOnCreate = false
        h.backend.throwOnStart = true
        h.start()
        h.backend.created.single().assertReleased()
        assertEquals(2, h.errors)
        h.assertClean()
        h.backend.throwOnStart = false
        h.start()
        val blank = h.backend.created.last()
        blank.result(" ", "")
        blank.assertReleased()
        assertEquals(3, h.errors)
        assertTrue(h.results.isEmpty())
        h.start()
        val good = h.backend.created.last()
        good.result("explicit retry")
        good.assertReleased()
        assertEquals(listOf("explicit retry"), h.results)
        assertEquals(3, h.errors)
        h.assertClean()
    }
}
