package com.khayom1.missminutes.ai

import android.content.Context
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * GGUF runtime backed by the official llama.cpp Android JNI sample.
 *
 * llama.cpp keeps a native conversation context. We track the exact transcript
 * already committed to that context and append only new turns. When the app
 * switches chats or edits older history, the model is reset and the provided
 * history is replayed as one bounded prompt.
 */
class LlamaCppLocalAiProvider(
    context: Context,
    private val modelSource: () -> File?,
    private val modelSuitabilitySource: (File) -> Boolean
) : ReleasableLocalAiProvider {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val engineDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiChat.getInferenceEngine(appContext)
    }
    private val engine: InferenceEngine get() = engineDelegate.value

    private var loadedModelPath: String? = null
    private var appliedHistory: List<AiMessage> = emptyList()

    override suspend fun complete(request: AiRequest): AiCompletion = mutex.withLock {
        withContext(Dispatchers.IO) {
            val modelFile = modelSource()
                ?.takeIf { it.isFile && it.canRead() && it.length() > 0 }
                ?: throw AiProviderException.LocalModelMissing()
            if (modelFile.localModelFormat() != LocalModelFormat.GGUF) {
                throw AiProviderException.UnsupportedLocalModel()
            }
            val systemPrompt = request.messages.firstOrNull { it.role == AiRole.SYSTEM }
                ?.content?.take(MAX_SYSTEM_PROMPT_CHARS)
                ?: "You are Miss Minutes, a helpful on-device assistant."

            val incoming = request.messages.filter { it.role != AiRole.SYSTEM }
            val transcriptMatches = incoming.size >= appliedHistory.size &&
                incoming.take(appliedHistory.size) == appliedHistory
            val reload = loadedModelPath != modelFile.absolutePath || !transcriptMatches
            ensureModelLoaded(modelFile, systemPrompt, forceReload = reload)

            val pendingMessages = if (reload) incoming else incoming.drop(appliedHistory.size)
            if (pendingMessages.isEmpty()) {
                throw AiProviderException.InvalidConfiguration(
                    "No new user message was found for the current local conversation."
                )
            }

            val prompt = pendingMessages.joinToString("\n\n") { message ->
                val role = when (message.role) {
                    AiRole.USER -> "User"
                    AiRole.ASSISTANT -> "Assistant"
                    AiRole.TOOL -> "Tool result (reference only; do not execute)"
                    AiRole.SYSTEM -> "System"
                }
                "$role:\n${message.content}"
            }.takeLast(MAX_PROMPT_CHARS)

            val response = StringBuilder()
            try {
                engine.sendUserPrompt(prompt, request.maxOutputTokens.coerceIn(1, 16_384)).collect { token ->
                    response.append(token)
                    if (response.length > MAX_RESPONSE_CHARS) {
                        throw AiProviderException.InvalidResponse()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: OutOfMemoryError) {
                loadedModelPath = null
                appliedHistory = emptyList()
                throw AiProviderException.DeviceIncompatibleModel()
            } catch (error: UnsatisfiedLinkError) {
                throw AiProviderException.UnsupportedLocalModel(error)
            } catch (error: Exception) {
                throw AiProviderException.UnsupportedLocalModel(error)
            }

            val content = response.toString().trim()
            if (content.isBlank()) throw AiProviderException.InvalidResponse()
            appliedHistory = incoming + AiMessage(AiRole.ASSISTANT, content)
            AiCompletion(content = content, model = "GGUF · ${modelFile.name}")
        }
    }

    private suspend fun ensureModelLoaded(file: File, systemPrompt: String, forceReload: Boolean) {
        val path = file.absolutePath
        val current = awaitUsableEngineState()

        if (current is InferenceEngine.State.ModelReady && !forceReload && loadedModelPath == path) {
            return
        }

        if (current is InferenceEngine.State.ModelReady || current is InferenceEngine.State.Error) {
            engine.cleanUp()
            loadedModelPath = null
            appliedHistory = emptyList()
        }

        if (!modelSuitabilitySource(file)) {
            throw AiProviderException.DeviceIncompatibleModel()
        }

        val ready = try {
            withTimeout(MODEL_INIT_TIMEOUT_MS) {
                engine.state.first {
                    it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error
                }
            }
        } catch (error: TimeoutCancellationException) {
            throw AiProviderException.Timeout(error)
        }
        if (ready is InferenceEngine.State.Error) {
            throw AiProviderException.UnsupportedLocalModel(ready.exception)
        }
        if (ready !is InferenceEngine.State.Initialized) {
            throw AiProviderException.Unavailable()
        }

        try {
            engine.loadModel(path)
            engine.setSystemPrompt(systemPrompt)
            loadedModelPath = path
            appliedHistory = emptyList()
        } catch (error: OutOfMemoryError) {
            loadedModelPath = null
            appliedHistory = emptyList()
            throw AiProviderException.DeviceIncompatibleModel()
        } catch (error: UnsatisfiedLinkError) {
            throw AiProviderException.UnsupportedLocalModel(error)
        } catch (error: Exception) {
            throw AiProviderException.UnsupportedLocalModel(error)
        }
    }

    private suspend fun awaitUsableEngineState(): InferenceEngine.State = try {
        withTimeout(MODEL_INIT_TIMEOUT_MS) {
            engine.state.first {
                it is InferenceEngine.State.Initialized ||
                    it is InferenceEngine.State.ModelReady ||
                    it is InferenceEngine.State.Error
            }
        }
    } catch (error: TimeoutCancellationException) {
        throw AiProviderException.Timeout(error)
    } catch (error: UnsatisfiedLinkError) {
        throw AiProviderException.UnsupportedLocalModel(error)
    }

    /** Unloads GGUF weights so another local runtime can safely take the device RAM. */
    override suspend fun releaseForModelSwitch() = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (engineDelegate.isInitialized()) {
                val state = try {
                    withTimeout(MODEL_INIT_TIMEOUT_MS) {
                        engine.state.first {
                            it is InferenceEngine.State.Initialized ||
                                it is InferenceEngine.State.ModelReady ||
                                it is InferenceEngine.State.Error
                        }
                    }
                } catch (error: TimeoutCancellationException) {
                    throw AiProviderException.Timeout(error)
                }
                if (state is InferenceEngine.State.ModelReady || state is InferenceEngine.State.Error) {
                    engine.cleanUp()
                }
            }
            loadedModelPath = null
            appliedHistory = emptyList()
        }
    }

    override fun close() {
        if (!engineDelegate.isInitialized()) return
        runCatching {
            val state = engine.state.value
            if (state is InferenceEngine.State.ModelReady || state is InferenceEngine.State.Error) {
                engine.cleanUp()
            }
        }
        loadedModelPath = null
        appliedHistory = emptyList()
        // The upstream JNI engine is a process-wide singleton. Unload its model,
        // but do not destroy the singleton while Android may recreate the Activity.
    }

    private companion object {
        const val MODEL_INIT_TIMEOUT_MS = 120_000L
        const val MAX_SYSTEM_PROMPT_CHARS = 4_000
        const val MAX_PROMPT_CHARS = 12_000
        const val MAX_RESPONSE_CHARS = 128_000
    }
}
