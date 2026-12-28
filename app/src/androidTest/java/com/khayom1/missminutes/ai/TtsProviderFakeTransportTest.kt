package com.khayom1.missminutes.ai

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Actual provider sequencing using a fake transport. No Android TTS engine/audio is created. */
@RunWith(AndroidJUnit4::class)
class TtsProviderFakeTransportTest {
    private class FakeDispatcher : TtsMainDispatcher {
        data class Timer(val task: Runnable, val delay: Long)
        val immediate = ArrayDeque<Runnable>()
        val timers = mutableListOf<Timer>()
        val active = linkedSetOf<Runnable>()
        var rejectSchedule = false
        var throwSchedule = false
        private val owner = Thread.currentThread()
        @Volatile var rejectImmediate = false
        override fun isMain() = Thread.currentThread() === owner
        override fun post(task: Runnable): Boolean = synchronized(immediate) {
            if (rejectImmediate) false else { immediate.addLast(task); true }
        }
        override fun postDelayed(task: Runnable, delayMillis: Long): Boolean {
            timers.add(Timer(task, delayMillis))
            if (throwSchedule) throw IllegalStateException("synthetic scheduler failure")
            if (rejectSchedule) return false
            active.add(task)
            return true
        }
        override fun removeCallbacks(task: Runnable) { active.remove(task) }
        fun drain() {
            check(isMain())
            while (true) {
                val task = synchronized(immediate) { immediate.removeFirstOrNull() } ?: return
                task.run()
            }
        }
        fun fire(timer: Timer) { active.remove(timer.task); timer.task.run(); drain() }
    }

    private class FakeEngine : TtsEngineHandle {
        data class Request(val text: String, val id: String)
        val offline = Voice("synthetic-tajik", Locale.forLanguageTag("tg-TJ"), 300, 100, false, emptySet())
        val network = Voice("synthetic-network", Locale.forLanguageTag("tg-TJ"), 500, 100, true, emptySet())
        lateinit var listener: UtteranceProgressListener
        override var voices: Set<Voice>? = setOf(offline, network)
        var selectedVoice: Voice? = null
        override val voice: Voice? get() = selectedVoice
        var listenerResult = TextToSpeech.SUCCESS
        var stopResult = TextToSpeech.SUCCESS
        var speakResult = TextToSpeech.SUCCESS
        var failSpeak = false
        var stops = 0
        var closes = 0
        val requests = mutableListOf<Request>()
        private val owner = Thread.currentThread()
        private fun checkMain() { check(Thread.currentThread() === owner) }
        override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int {
            checkMain(); this.listener = listener; return listenerResult
        }
        override fun setLanguage(locale: Locale) = TextToSpeech.LANG_AVAILABLE
        override fun setVoice(voice: Voice): Int { selectedVoice = voice; return TextToSpeech.SUCCESS }
        override fun setSpeechRate(rate: Float) = TextToSpeech.SUCCESS
        override fun setPitch(pitch: Float) = TextToSpeech.SUCCESS
        override fun speak(text: String, utteranceId: String): Int {
            checkMain(); requests.add(Request(text, utteranceId))
            if (failSpeak) throw IllegalStateException("synthetic speak failure")
            return speakResult
        }
        override fun stop(): Int { checkMain(); stops++; return stopResult }
        override fun shutdown() { checkMain(); closes++ }
    }

    private class FakeFactory(val engine: FakeEngine) : TtsEngineFactory {
        var creates = 0
        var limit = 12
        var initStatus = TextToSpeech.SUCCESS
        override fun maxSpeechInputLength() = limit
        override fun create(onInit: (Int) -> Unit): TtsEngineHandle {
            creates++
            // Synchronous callback must queue until the handle/listener is installed.
            onInit(initStatus)
            return engine
        }
    }

    private class Harness(setup: (FakeEngine) -> Unit = {}) {
        val engine = FakeEngine().also(setup)
        val factory = FakeFactory(engine)
        val queue = FakeDispatcher()
        val provider = AndroidTtsProvider(factory, queue, Locale.forLanguageTag("tg-TJ"))
        var done = 0
        var errors = 0
        fun ready() = queue.drain()
        fun speak(text: String) = provider.speak(text, { done++ }, { errors++ })
        fun start(id: String) { engine.listener.onStart(id); queue.drain() }
        fun complete(id: String) { engine.listener.onDone(id); queue.drain() }
        fun error(id: String) { engine.listener.onError(id, TextToSpeech.ERROR); queue.drain() }
        fun assertClean() = assertTrue(queue.active.isEmpty())
    }

    private fun onMain(action: () -> Unit) =
        InstrumentationRegistry.getInstrumentation().runOnMainSync { action() }

    private fun background(action: () -> Unit) {
        val failure = AtomicReference<Throwable?>()
        val worker = Thread { try { action() } catch (error: Throwable) { failure.set(error) } }
        worker.start()
        worker.join(5_000L)
        assertFalse("synthetic background command must finish", worker.isAlive)
        failure.get()?.let { throw AssertionError("Background command failed", it) }
    }

    @Test fun offMainStopRevokesAlreadyQueuedTerminalBeforeCleanup() = onMain {
        val h = Harness(); h.ready(); h.speak("first second third fourth")
        val id = h.engine.requests.single().id
        h.engine.listener.onDone(id) // terminal is queued ahead of physical cleanup
        background { h.provider.stop() }
        h.queue.drain()
        assertEquals(1, h.engine.requests.size)
        assertEquals(1, h.engine.stops)
        assertEquals(0, h.done); assertEquals(0, h.errors)
        h.assertClean()
        h.speak("fresh")
        h.complete(h.engine.requests.last().id)
        assertEquals(1, h.done)
        h.provider.close()
    }

    @Test fun queuedObsoleteSpeakAndCloseCannotAdmitNewPlatformChunk() = onMain {
        val h = Harness(); h.ready()
        background { h.speak("obsolete"); h.provider.stop() }
        h.queue.drain()
        assertTrue(h.engine.requests.isEmpty())
        assertEquals(0, h.done); assertEquals(0, h.errors)
        h.speak("first second third fourth")
        val old = h.engine.requests.single().id
        h.engine.listener.onDone(old)
        background { h.provider.close() }
        h.speak("explicit closed request") // main caller gets explicit rejection only
        h.queue.drain()
        assertEquals(1, h.engine.requests.size)
        assertEquals(1, h.engine.stops); assertEquals(1, h.engine.closes)
        assertEquals(0, h.done); assertEquals(1, h.errors)
        h.assertClean(); h.provider.close()
        assertEquals(1, h.engine.closes)
    }

    @Test fun queuedOlderStopCleanupCannotStopNewMainPlayback() = onMain {
        val h = Harness(); h.ready(); h.speak("one")
        val old = h.engine.requests.single().id
        background { h.provider.stop() } // cleanup has not drained
        h.speak("two")
        assertEquals(1, h.engine.stops)
        val fresh = h.engine.requests.last().id
        h.queue.drain()
        assertEquals(1, h.engine.stops)
        h.complete(old); assertEquals(0, h.done)
        h.complete(fresh); assertEquals(1, h.done)
        assertEquals(0, h.errors); h.assertClean(); h.provider.close()
    }

    @Test fun rejectedOffMainCleanupStillRevokesQueuedContinuation() = onMain {
        val h = Harness(); h.ready(); h.speak("first second third fourth")
        val id = h.engine.requests.single().id
        h.engine.listener.onDone(id)
        h.queue.rejectImmediate = true
        background { h.provider.stop() } // no transport on wrong thread
        assertEquals(0, h.engine.stops)
        h.queue.rejectImmediate = false
        h.queue.drain() // old terminal may clean up, never continue
        assertEquals(1, h.engine.requests.size); assertEquals(1, h.engine.stops)
        assertEquals(0, h.done); assertEquals(0, h.errors); h.assertClean()
        h.provider.close()
    }

    @Test fun synchronousInitIsQueuedAndOnlyOfflineVoiceCanSpeak() = onMain {
        val h = Harness()
        h.speak("before ready")
        assertEquals(1, h.errors)
        assertTrue(h.engine.requests.isEmpty())
        h.ready()
        assertEquals(h.engine.offline, h.engine.voice)
        assertEquals(1, h.factory.creates)
        h.speak("салом")
        assertEquals("салом", h.engine.requests.single().text)
        h.complete(h.engine.requests.single().id)
        assertEquals(1, h.done)
        h.assertClean()
        h.engine.selectedVoice = h.engine.network
        h.speak("again")
        assertEquals(2, h.errors)
        assertEquals(1, h.engine.requests.size)
        h.provider.close()
        assertEquals(1, h.engine.closes)
    }

    @Test fun exactUnicodeChunksDeliveredOneAtATimeNoDuplicateTerminal() = onMain {
        val h = Harness()
        h.ready()
        val text = "Салом 😀 дунё.\nМатни нав!  Good day."
        h.speak(text)
        assertEquals(1, h.engine.requests.size)
        val delivered = StringBuilder()
        val ids = mutableSetOf<String>()
        var i = 0
        while (h.done == 0) {
            assertTrue(i < 32)
            assertEquals(i + 1, h.engine.requests.size)
            val request = h.engine.requests[i++]
            assertTrue(ids.add(request.id))
            assertTrue(request.text.length <= h.factory.limit)
            assertFalse(Character.isHighSurrogate(request.text.last()))
            delivered.append(request.text)
            val timer = h.queue.timers.last()
            assertEquals(10_000L, timer.delay)
            h.start(request.id)
            h.assertClean()
            h.queue.fire(timer) // even removed timer cannot terminate an acknowledged chunk
            assertEquals(0, h.errors)
            h.complete(request.id)
            val count = h.engine.requests.size
            h.complete(request.id)
            h.error(request.id)
            assertEquals(count, h.engine.requests.size)
        }
        assertEquals(text, delivered.toString())
        assertEquals(1, h.done)
        assertEquals(0, h.errors)
        assertEquals(0, h.engine.stops)
        h.assertClean()
        h.provider.close()
    }

    @Test fun missingStartupTimesOutOnceAndNeverRetries() = onMain {
        val h = Harness(); h.ready(); h.speak("салом")
        val request = h.engine.requests.single()
        val timeout = h.queue.timers.single()
        h.queue.fire(timeout)
        assertEquals(1, h.errors)
        assertEquals(1, h.engine.stops)
        h.start(request.id); h.complete(request.id); h.error(request.id); h.queue.fire(timeout)
        assertEquals(1, h.errors)
        assertEquals(0, h.done)
        assertEquals(1, h.engine.requests.size)
        h.assertClean()
        h.provider.close()
    }

    @Test fun explicitStopReplacementAndCloseIgnoreOldCallbacks() = onMain {
        val h = Harness(); h.ready(); h.speak("one")
        val old = h.engine.requests.single()
        val oldTimer = h.queue.timers.single()
        h.speak("two")
        assertEquals(1, h.engine.stops)
        val replacement = h.engine.requests.last()
        assertNotEquals(old.id, replacement.id)
        h.start(old.id); h.complete(old.id); h.error(old.id); h.queue.fire(oldTimer)
        assertEquals(0, h.done); assertEquals(0, h.errors)
        assertEquals(1, h.queue.active.size)
        h.provider.stop()
        assertEquals(2, h.engine.stops); h.assertClean()
        h.complete(replacement.id)
        h.speak("three")
        val last = h.engine.requests.last()
        h.provider.close(); h.provider.close()
        assertEquals(3, h.engine.stops); assertEquals(1, h.engine.closes)
        h.complete(last.id); h.error(last.id)
        h.speak("closed")
        assertEquals(1, h.errors); assertEquals(0, h.done)
        assertEquals(3, h.engine.requests.size)
        h.assertClean()
    }

    @Test fun voiceDriftAndLimitChangeFailBeforeNextChunk() = onMain {
        for (networkDrift in listOf(true, false)) {
            val h = Harness(); h.ready(); h.speak("first second third fourth")
            val request = h.engine.requests.single()
            if (networkDrift) h.engine.selectedVoice = h.engine.network else h.factory.limit = 1
            h.complete(request.id)
            assertEquals(1, h.engine.requests.size)
            assertEquals(1, h.errors); assertEquals(0, h.done)
            h.assertClean(); h.provider.close()
        }
    }

    @Test fun failedScheduleOrSpeakFailsClosedWithoutRepeatedRequest() = onMain {
        for (failure in listOf("reject", "throw", "speak-error", "speak-throw")) {
            val h = Harness(); h.ready()
            when (failure) {
                "reject" -> h.queue.rejectSchedule = true
                "throw" -> h.queue.throwSchedule = true
                "speak-error" -> h.engine.speakResult = TextToSpeech.ERROR
                else -> h.engine.failSpeak = true
            }
            h.speak("салом")
            assertEquals(1, h.errors); assertEquals(0, h.done)
            assertEquals(if (failure.startsWith("speak")) 1 else 0, h.engine.requests.size)
            assertEquals(1, h.engine.stops)
            h.assertClean()
            h.queue.fire(h.queue.timers.single())
            h.engine.requests.forEach { h.complete(it.id); h.error(it.id) }
            assertEquals(1, h.errors); h.provider.close()
        }
    }

    @Test fun listenerFailureNetworkOnlyAndFailedStopNeverSpeakAgain() = onMain {
        val badListener = Harness { it.listenerResult = TextToSpeech.ERROR }
        badListener.ready(); badListener.speak("hello")
        assertEquals(1, badListener.errors); assertTrue(badListener.engine.requests.isEmpty())
        badListener.provider.close()
        val onlyNetwork = Harness { it.voices = setOf(it.network) }
        onlyNetwork.ready(); onlyNetwork.speak("hello")
        assertEquals(1, onlyNetwork.errors); assertTrue(onlyNetwork.engine.requests.isEmpty())
        onlyNetwork.provider.close()
        val h = Harness(); h.ready(); h.speak("one"); h.engine.stopResult = TextToSpeech.ERROR
        h.speak("two"); h.speak("three")
        assertEquals(2, h.errors); assertEquals(1, h.engine.requests.size)
        h.assertClean(); h.provider.close()
    }

    @Test fun missingRequestedLanguageNeverFallsBackToDifferentDeviceDefault() = onMain {
        val actualDefault = Locale.getDefault()
        val requested = if (actualDefault.language == "tg") Locale.forLanguageTag("ru-RU")
            else Locale.forLanguageTag("tg-TJ")
        val engine = FakeEngine()
        // The only offline voice matches the current system default, not the
        // explicit requested language. No global locale/permission is changed.
        engine.voices = setOf(Voice("synthetic-default-only", actualDefault, 500, 100, false, emptySet()))
        val factory = FakeFactory(engine)
        val queue = FakeDispatcher()
        val provider = AndroidTtsProvider(factory, queue, requested)
        queue.drain()
        var done = 0
        var errors = 0
        provider.speak("салом", { done++ }, { errors++ })
        assertEquals(1, errors)
        assertEquals(0, done)
        assertNull(engine.selectedVoice)
        assertTrue(engine.requests.isEmpty())
        assertTrue(queue.active.isEmpty())
        provider.close()
        assertEquals(1, engine.closes)
    }

}
