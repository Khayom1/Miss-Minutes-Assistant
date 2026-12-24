package com.khayom1.missminutes.ai

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.SpeechRecognizer
import androidx.annotation.MainThread
import java.util.Locale

/**
 * Explicit, query-only API for the future voice settings UI. Creation of this
 * object does not query a service. No microphone, model download, generic
 * recognizer or remote fallback is started by this adapter.
 */
internal class AndroidSpeechCapabilityProbe(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val checker = LocalSpeechCapabilityChecker(SpeechSupportBackend(::query))

    @MainThread
    fun check(locale: Locale, complete: (SpeechCapability) -> Unit) {
        requireMainThread()
        checker.check(locale, complete)
    }

    @MainThread
    fun cancel() {
        requireMainThread()
        checker.cancel()
    }

    @MainThread
    fun close() {
        requireMainThread()
        checker.close()
    }

    private fun requireMainThread() {
        kotlin.check(Looper.myLooper() == Looper.getMainLooper()) { "Speech support queries must run on the main thread." }
    }

    private fun query(locale: Locale, complete: (SpeechSupportOutcome) -> Unit): () -> Unit {
        val available = try {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        } catch (_: RuntimeException) {
            complete(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_FAILED))
            return {}
        }
        if (!available) {
            complete(SpeechSupportOutcome.Failure(SpeechCapability.SERVICE_UNAVAILABLE))
            return {}
        }
        val instance = try {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } catch (_: SecurityException) {
            complete(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_DENIED))
            return {}
        } catch (_: RuntimeException) {
            complete(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_FAILED))
            return {}
        }
        var live = true
        lateinit var timeout: Runnable
        fun dispose() {
            if (!live) return
            live = false
            handler.removeCallbacks(timeout)
            runCatching { instance.destroy() }
        }
        fun finish(outcome: SpeechSupportOutcome) {
            if (!live) return
            dispose()
            complete(outcome)
        }
        timeout = Runnable { finish(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_TIMED_OUT)) }
        handler.postDelayed(timeout, QUERY_TIMEOUT_MILLIS)
        try {
            // Required listener registration is inert: this recognizer never starts listening.
            instance.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) = Unit
                override fun onResults(results: Bundle?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            instance.checkRecognitionSupport(
                onDeviceSpeechIntent(locale),
                appContext.mainExecutor,
                object : RecognitionSupportCallback {
                    override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                        finish(SpeechSupportOutcome.Snapshot(SpeechSupportSnapshot(
                            installed = recognitionSupport.installedOnDeviceLanguages.toList(),
                            pending = recognitionSupport.pendingOnDeviceLanguages.toList(),
                            supported = recognitionSupport.supportedOnDeviceLanguages.toList(),
                            online = recognitionSupport.onlineLanguages.toList()
                        )))
                    }

                    override fun onError(error: Int) {
                        val status = when (error) {
                            SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> SpeechCapability.QUERY_UNKNOWN
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechCapability.QUERY_DENIED
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> SpeechCapability.LANGUAGE_UNSUPPORTED
                            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechCapability.LANGUAGE_UNAVAILABLE
                            else -> SpeechCapability.QUERY_FAILED
                        }
                        finish(SpeechSupportOutcome.Failure(status))
                    }
                }
            )
        } catch (_: SecurityException) {
            finish(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_DENIED))
        } catch (_: RuntimeException) {
            finish(SpeechSupportOutcome.Failure(SpeechCapability.QUERY_FAILED))
        }
        return { dispose() }
    }

    private companion object {
        const val QUERY_TIMEOUT_MILLIS = 5_000L
    }
}
