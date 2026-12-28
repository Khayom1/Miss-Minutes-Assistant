package com.khayom1.missminutes.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import java.util.Locale

/** Use the exact same requested locale/options for support and deliberate capture. */
internal fun onDeviceSpeechIntent(locale: Locale): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    }

/** One-shot, user-initiated on-device speech recognition. No network fallback. */
interface SpeechInputProvider {
    fun start(locale: Locale, onResult: (String) -> Unit, onError: () -> Unit)
    fun stop()
    fun close()
}

/**
 * Rejects callbacks from a recognizer session after it has been stopped,
 * replaced, or completed. SpeechRecognizer may deliver cancellation callbacks
 * asynchronously, so destroying the recognizer alone is not a session boundary.
 */
internal class SpeechInputSession {
    private var generation = 0L
    private var activeGeneration: Long? = null

    @Synchronized
    fun begin(): Long {
        generation += 1
        activeGeneration = generation
        return generation
    }

    @Synchronized
    fun isCurrent(sessionId: Long): Boolean = activeGeneration == sessionId

    @Synchronized
    fun finish(sessionId: Long): Boolean {
        if (activeGeneration != sessionId) return false
        activeGeneration = null
        return true
    }

    @Synchronized
    fun cancel() {
        generation += 1
        activeGeneration = null
    }
}

// Internal test seams. Production still checks the actual permission and platform
// capability and constructs only an on-device recognizer. No fake is reachable
// from the public Context constructor.
internal interface SpeechRecognizerHandle {
    fun setRecognitionListener(listener: RecognitionListener)
    fun startListening(intent: Intent)
    fun cancel()
    fun destroy()
}

internal interface SpeechCaptureBackend {
    fun canStart(): Boolean
    fun create(): SpeechRecognizerHandle
}

internal interface SpeechDeadlineScheduler {
    // Accepted callbacks are queued on main, never invoked inline.
    fun postDelayed(task: Runnable, delayMillis: Long): Boolean
    fun removeCallbacks(task: Runnable)
}

private class AndroidMainSpeechScheduler : SpeechDeadlineScheduler {
    private val main = Handler(Looper.getMainLooper())
    override fun postDelayed(task: Runnable, delayMillis: Long) = main.postDelayed(task, delayMillis)
    override fun removeCallbacks(task: Runnable) = main.removeCallbacks(task)
}

private class AndroidSpeechCaptureBackend(private val context: Context) : SpeechCaptureBackend {
    override fun canStart(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    override fun create(): SpeechRecognizerHandle {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val instance = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        return object : SpeechRecognizerHandle {
            override fun setRecognitionListener(listener: RecognitionListener) =
                instance.setRecognitionListener(listener)
            override fun startListening(intent: Intent) = instance.startListening(intent)
            override fun cancel() = instance.cancel()
            override fun destroy() = instance.destroy()
        }
    }
}

class AndroidSpeechInputProvider internal constructor(
    private val backend: SpeechCaptureBackend,
    private val scheduler: SpeechDeadlineScheduler
) : SpeechInputProvider {
    constructor(context: Context) : this(
        AndroidSpeechCaptureBackend(context.applicationContext),
        AndroidMainSpeechScheduler()
    )

    private val session = SpeechInputSession()
    private val deadlines = SpeechCallbackDeadline()
    private var deadlineTask: Runnable? = null
    private val startupWaitMillis = 15_000L
    private val finalWaitMillis = 10_000L
    private var recognizer: SpeechRecognizerHandle? = null
    private var closed = false

    override fun start(locale: Locale, onResult: (String) -> Unit, onError: () -> Unit) {
        // SpeechRecognizer creation, listening and callback transitions are
        // main-thread-only. Reject an invalid caller before touching capture.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            onError()
            return
        }
        stop()
        if (closed || !backend.canStart()) {
            onError()
            return
        }

        val sessionId = session.begin()
        var created: SpeechRecognizerHandle? = null
        try {
            val instance = backend.create()
            created = instance
            recognizer = instance
            val ticket = deadlines.begin(sessionId)
            if (!armDeadline(ticket, startupWaitMillis, sessionId, instance, onError)) {
                finishError(sessionId, instance, onError)
                return
            }
            instance.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (deadlines.readyOrBegan(sessionId)) cancelDeadlineTask()
                }
                override fun onBeginningOfSpeech() {
                    if (deadlines.readyOrBegan(sessionId)) cancelDeadlineTask()
                }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    val ticket = deadlines.ended(sessionId) ?: return
                    if (!armDeadline(ticket, finalWaitMillis, sessionId, instance, onError)) {
                        finishError(sessionId, instance, onError)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onResults(results: Bundle?) {
                    if (!session.finish(sessionId)) return
                    clearDeadline()
                    val transcript = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { it.isNotBlank() }
                        ?.trim()
                    releaseRecognizer(instance)
                    if (transcript.isNullOrEmpty()) onError() else onResult(transcript)
                }

                override fun onError(error: Int) {
                    finishError(sessionId, instance, onError)
                }
            })
            if (!session.isCurrent(sessionId)) return
            instance.startListening(onDeviceSpeechIntent(locale))
        } catch (_: SecurityException) {
            if (session.finish(sessionId)) {
                clearDeadline()
                created?.let(::releaseRecognizer)
                onError()
            }
        } catch (_: RuntimeException) {
            if (session.finish(sessionId)) {
                clearDeadline()
                created?.let(::releaseRecognizer)
                onError()
            }
        }
    }

    // This bounds missing startup/final callbacks, not speech duration. Android's
    // recognizer continues to own the ongoing listening endpoint after readiness.
    // Calls that operate an active SpeechRecognizer remain main-thread confined.
    private fun cancelDeadlineTask() {
        val old = deadlineTask
        deadlineTask = null
        if (old != null) scheduler.removeCallbacks(old)
    }

    private fun clearDeadline() {
        deadlines.clear()
        cancelDeadlineTask()
    }

    private fun armDeadline(
        ticket: SpeechCallbackDeadline.Ticket,
        delayMillis: Long,
        sessionId: Long,
        instance: SpeechRecognizerHandle,
        onError: () -> Unit
    ): Boolean {
        cancelDeadlineTask()
        val timeout = Runnable {
            if (deadlines.expire(ticket)) finishError(sessionId, instance, onError)
        }
        deadlineTask = timeout
        return runCatching { scheduler.postDelayed(timeout, delayMillis) }.getOrDefault(false)
    }

    private fun finishError(sessionId: Long, instance: SpeechRecognizerHandle, onError: () -> Unit) {
        if (!session.finish(sessionId)) return
        clearDeadline()
        releaseRecognizer(instance)
        onError()
    }

    override fun stop() {
        session.cancel()
        clearDeadline()
        releaseRecognizer()
    }

    override fun close() {
        if (closed) return
        closed = true
        stop()
    }

    private fun releaseRecognizer(expected: SpeechRecognizerHandle? = null) {
        val current = expected ?: recognizer ?: return
        if (recognizer === current) recognizer = null
        runCatching { current.cancel() }
        runCatching { current.destroy() }
    }
}
