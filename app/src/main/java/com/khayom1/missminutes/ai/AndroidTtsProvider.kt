package com.khayom1.missminutes.ai

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID

internal data class TtsVoiceCandidate(
    val name: String,
    val languageTag: String,
    val quality: Int,
    val requiresNetwork: Boolean
)

internal fun selectBestOfflineTtsVoice(
    candidates: List<TtsVoiceCandidate>,
    preferredLocale: Locale
): TtsVoiceCandidate? = candidates
    .asSequence()
    .filter { !it.requiresNetwork }
    .filter { Locale.forLanguageTag(it.languageTag).language == preferredLocale.language }
    .maxByOrNull { it.quality }

/** On-device speech synthesis. No network, API key, account session or audio upload. */
interface TtsProvider {
    fun speak(text: String, onDone: () -> Unit, onError: () -> Unit)
    fun stop()
    fun close()
}

/** Internal transport seam. The production adapter is the only platform engine creator. */
internal interface TtsEngineHandle {
    val voices: Set<Voice>?
    val voice: Voice?
    fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int
    fun setLanguage(locale: Locale): Int
    fun setVoice(voice: Voice): Int
    fun setSpeechRate(rate: Float): Int
    fun setPitch(pitch: Float): Int
    fun speak(text: String, utteranceId: String): Int
    fun stop(): Int
    fun shutdown()
}

internal interface TtsEngineFactory {
    fun create(onInit: (Int) -> Unit): TtsEngineHandle
    fun maxSpeechInputLength(): Int
}

private class PlatformTtsFactory(private val appContext: Context) : TtsEngineFactory {
    override fun maxSpeechInputLength(): Int = TextToSpeech.getMaxSpeechInputLength()
    override fun create(onInit: (Int) -> Unit): TtsEngineHandle {
        val engine = TextToSpeech(appContext) { status -> onInit(status) }
        return object : TtsEngineHandle {
            override val voices: Set<Voice>? get() = engine.voices
            override val voice: Voice? get() = engine.voice
            override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int =
                engine.setOnUtteranceProgressListener(listener)
            override fun setLanguage(locale: Locale): Int = engine.setLanguage(locale)
            override fun setVoice(voice: Voice): Int = engine.setVoice(voice)
            override fun setSpeechRate(rate: Float): Int = engine.setSpeechRate(rate)
            override fun setPitch(pitch: Float): Int = engine.setPitch(pitch)
            override fun speak(text: String, utteranceId: String): Int =
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            override fun stop(): Int = engine.stop()
            override fun shutdown() = engine.shutdown()
        }
    }
}

/** post must enqueue, not execute inline, including when called on main. */
internal interface TtsMainDispatcher {
    fun isMain(): Boolean
    fun post(task: Runnable): Boolean
    fun postDelayed(task: Runnable, delayMillis: Long): Boolean
    fun removeCallbacks(task: Runnable)
}

private class PlatformTtsDispatcher : TtsMainDispatcher {
    private val handler = Handler(Looper.getMainLooper())
    override fun isMain(): Boolean = Looper.myLooper() == Looper.getMainLooper()
    override fun post(task: Runnable): Boolean = handler.post(task)
    override fun postDelayed(task: Runnable, delayMillis: Long): Boolean = handler.postDelayed(task, delayMillis)
    override fun removeCallbacks(task: Runnable) = handler.removeCallbacks(task)
}

class AndroidTtsProvider internal constructor(
    private val factory: TtsEngineFactory,
    private val main: TtsMainDispatcher,
    private val locale: Locale
) : TtsProvider {
    constructor(context: Context, locale: Locale = Locale.getDefault()) :
        this(PlatformTtsFactory(context.applicationContext), PlatformTtsDispatcher(), locale)

    private var engine: TtsEngineHandle? = null
    private var ready = false
    private var closed = false
    private var configured = false
    private var selectedVoice: Voice? = null

    private val commands = TtsCommandGate()

    private class Playback(
        val ticket: TtsCommandGate.Ticket,
        val chunks: List<String>,
        val onDone: () -> Unit,
        val onError: () -> Unit
    ) {
        var next = 0
        var currentId: String? = null
    }
    private var playback: Playback? = null
    private val startupGate = TtsChunkStartupGate()
    private var startupTimeout: Runnable? = null
    private val startupWaitMillis = 10_000L

    private fun onMain(block: () -> Unit): Boolean {
        if (main.isMain()) {
            block()
            return true
        }
        return try { main.post { block() } } catch (_: Exception) { false }
    }

    init {
        onMain {
            if (!closed && !commands.isClosed()) {
                try {
                    val created = factory.create { status ->
                        // Always post: even a synchronous constructor callback must
                        // run after the engine and listener are installed.
                        main.post { configure(status) }
                    }
                    engine = created
                    val listenerStatus = created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String) { main.post { acknowledgeStart(utteranceId) } }
                        override fun onDone(utteranceId: String) { main.post { finishChunk(utteranceId, true) } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String) { main.post { finishChunk(utteranceId, false) } }
                        override fun onError(utteranceId: String, errorCode: Int) { main.post { finishChunk(utteranceId, false) } }
                        override fun onStop(utteranceId: String, interrupted: Boolean) {
                            main.post { finishChunk(utteranceId, false) }
                        }
                    })
                    if (listenerStatus != TextToSpeech.SUCCESS) {
                        configured = true
                        ready = false
                    }
                } catch (_: Exception) {
                    configured = true
                    ready = false
                }
            }
        }
    }

    private fun configure(status: Int) {
        if (closed || commands.isClosed() || configured) return
        configured = true
        val tts = engine ?: return
        if (status != TextToSpeech.SUCCESS) return
        try {
            val installed = tts.voices.orEmpty()
            val candidates = installed.map { voice ->
                TtsVoiceCandidate(voice.name, voice.locale.toLanguageTag(), voice.quality, voice.isNetworkConnectionRequired)
            }
            // A missing requested language is not permission to pronounce text
            // in the device's different language, even with an offline voice.
            val candidate = selectBestOfflineTtsVoice(candidates, locale)
                ?: return
            val voice = candidate.let { chosen ->
                installed.firstOrNull { v -> v.name == chosen.name && v.locale.toLanguageTag() == chosen.languageTag && !v.isNetworkConnectionRequired }
            }
                ?: return
            if (tts.setLanguage(voice.locale) < TextToSpeech.LANG_AVAILABLE ||
                tts.setVoice(voice) != TextToSpeech.SUCCESS) return
            selectedVoice = voice
            if (!isSelectedOfflineVoice(tts)) return
            tts.setSpeechRate(0.96f)
            tts.setPitch(0.98f)
            ready = true
        } catch (_: Exception) {
            ready = false
        }
    }

    private fun isSelectedOfflineVoice(tts: TtsEngineHandle): Boolean {
        val expected = selectedVoice ?: return false
        val actual = tts.voice ?: return false
        return !actual.isNetworkConnectionRequired && actual.name == expected.name && actual.locale == expected.locale
    }

    override fun speak(text: String, onDone: () -> Unit, onError: () -> Unit) {
        val ticket = commands.speak()
        if (ticket == null) {
            onMain { onError() }
            return
        }
        val queued = onMain {
            if (!commands.isCurrent(ticket)) return@onMain
            if (closed || !ready || engine == null || !stopCurrent()) {
                if (commands.claimTerminal(ticket)) onError()
                return@onMain
            }
            val chunks = try {
                if (text.isBlank()) throw IllegalArgumentException("Empty speech text")
                TtsTextPlan.plan(text, factory.maxSpeechInputLength(), selectedVoice?.locale ?: locale)
            } catch (_: Exception) {
                if (commands.claimTerminal(ticket)) onError()
                return@onMain
            }
            // Planning may take time while another caller stops/replaces us.
            if (!commands.isCurrent(ticket)) return@onMain
            val current = Playback(ticket, chunks, onDone, onError)
            playback = current
            startChunk(current)
        }
        // A stopped/unavailable main queue is not permission to execute
        // Android transport calls or callbacks on the caller's wrong thread.
        if (!queued) commands.cancel(ticket)
    }

    // A missing onStart or terminal callback should not leave Read Aloud stuck
    // while waiting for synthesis to begin. This does not cap playback duration.
    private fun cancelStartupWait() {
        startupGate.clear()
        val old = startupTimeout
        startupTimeout = null
        if (old != null) main.removeCallbacks(old)
    }

    private fun acknowledgeStart(id: String) {
        val current = playback ?: return
        if (current.currentId != id || !ensureCurrent(current) || !startupGate.acknowledge(id)) return
        cancelStartupWait()
    }

    private fun armStartupWait(current: Playback, id: String): Boolean {
        cancelStartupWait()
        val ticket = startupGate.arm(id)
        val timeout = Runnable {
            if (playback === current && current.currentId == id && ensureCurrent(current) && startupGate.expire(ticket)) {
                startupTimeout = null
                fail(current)
            }
        }
        startupTimeout = timeout
        return main.postDelayed(timeout, startupWaitMillis)
    }

    private fun startChunk(current: Playback) {
        if (closed || !ensureCurrent(current)) return
        val tts = engine
        if (tts == null || !ready || current.next !in current.chunks.indices) {
            fail(current)
            return
        }
        try {
            val chunk = current.chunks[current.next]
            if (!isSelectedOfflineVoice(tts) || chunk.length > factory.maxSpeechInputLength()) {
                fail(current)
                return
            }
            val id = UUID.randomUUID().toString()
            current.currentId = id
            if (!armStartupWait(current, id)) {
                fail(current)
                return
            }
            var status = TextToSpeech.ERROR
            val admitted = commands.runIfCurrent(current.ticket) { status = tts.speak(chunk, id) }
            if (!admitted) {
                ensureCurrent(current)
                return
            }
            if (status != TextToSpeech.SUCCESS) fail(current)
        } catch (_: Exception) {
            fail(current)
        }
    }

    private fun finishChunk(id: String, success: Boolean) {
        val current = playback ?: return
        if (current.currentId != id || !ensureCurrent(current)) return
        cancelStartupWait()
        current.currentId = null
        if (!success) {
            fail(current)
            return
        }
        current.next++
        if (current.next == current.chunks.size) {
            playback = null
            if (commands.claimTerminal(current.ticket)) current.onDone()
        } else startChunk(current)
    }

    private fun ensureCurrent(current: Playback): Boolean {
        if (playback !== current) return false
        if (commands.isCurrent(current.ticket)) return true
        // A callback arriving before queued stop/close/replacement cleanup
        // must not schedule the next chunk or report a stale terminal.
        stopCurrent()
        return false
    }

    private fun fail(current: Playback) {
        if (!ensureCurrent(current)) return
        stopCurrent()
        if (commands.claimTerminal(current.ticket)) current.onError()
    }

    private fun stopCurrent(): Boolean {
        val hadPlayback = playback != null
        playback = null
        cancelStartupWait()
        if (!hadPlayback) return true
        val successful = try { engine?.stop() == TextToSpeech.SUCCESS } catch (_: Exception) { false }
        if (!successful) ready = false
        return successful
    }

    override fun stop() {
        commands.stop()
        onMain {
            // A newer explicitly admitted playback may already have started
            // before this older queued cleanup. Do not stop the new ticket.
            val current = playback
            if (current == null || !commands.isCurrent(current.ticket)) stopCurrent()
        }
    }

    override fun close() {
        commands.close()
        onMain {
            if (!closed) {
                closed = true
                stopCurrent()
                ready = false
                selectedVoice = null
                val closing = engine
                engine = null
                try { closing?.shutdown() } catch (_: Exception) { }
            }
        }
    }
}
