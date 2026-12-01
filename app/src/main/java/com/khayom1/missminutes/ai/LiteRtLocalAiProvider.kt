package com.khayom1.missminutes.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

/**
 * On-device text generation backed by LiteRT-LM.
 * A single background thread owns the Engine and all Conversation operations.
 */
class LiteRtLocalAiProvider(
    context: Context,
    private val modelSource: () -> File?,
    private val configSource: () -> AiRuntimeConfig,
    private val modelSuitabilitySource: (File) -> Boolean = { true }
) : ReleasableLocalAiProvider {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MissMinutes-LiteRT").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val closed = AtomicBoolean(false)
    private var engine: Engine? = null
    private var loadedModelPath: String? = null
    private var loadedBackendPreference: AiLocalBackend? = null

    override suspend fun complete(request: AiRequest): AiCompletion {
        if (closed.get()) throw AiProviderException.Unavailable()
        val modelFile = withContext(Dispatchers.IO) { modelSource() }
            ?.takeIf { it.isFile && it.canRead() && it.length() > 0 }
            ?: throw AiProviderException.LocalModelMissing()
        return try {
            withContext(dispatcher) {
            if (closed.get()) throw AiProviderException.Unavailable()
            val config = configSource()
            ensureEngine(modelFile, config.localBackend)

            // This first local runtime is deliberately chat-only. API-backed mode
            // remains responsible for tool calls, device control and remote actions.
            val systemInstruction = request.messages.firstOrNull { it.role == AiRole.SYSTEM }
                ?.content?.take(MAX_SYSTEM_INSTRUCTION_CHARACTERS)
                ?: "You are Miss Minutes, a helpful offline assistant."
            val prompt = request.messages
                .filter { it.role != AiRole.SYSTEM }
                .joinToString(separator = "\n\n") { message ->
                    val role = when (message.role) {
                        AiRole.SYSTEM -> "System"
                        AiRole.USER -> "User"
                        AiRole.ASSISTANT -> "Assistant"
                        AiRole.TOOL -> "Tool result"
                    }
                    "$role:\n${message.content}"
                }
                .takeLast(MAX_PROMPT_CHARACTERS)

            val conversation = checkNotNull(engine).createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    samplerConfig = SamplerConfig(
                        topK = config.localTopK,
                        topP = config.localTopP,
                        temperature = config.localTemperature
                    ),
                    maxOutputToken = config.localMaxOutputTokens
                )
            )
            try {
                val answer = StringBuilder()
                conversation.sendMessageAsync(prompt).collect { chunk ->
                    answer.append(chunk.toString())
                    if (answer.length > MAX_RESPONSE_CHARACTERS) {
                        throw AiProviderException.InvalidResponse()
                    }
                }
                val text = answer.toString().trim()
                if (text.isBlank()) throw AiProviderException.InvalidResponse()
                AiCompletion(
                    content = text,
                    model = "Local · ${modelFile.name}",
                    toolCalls = emptyList()
                )
            } catch (error: OutOfMemoryError) {
                throw AiProviderException.DeviceIncompatibleModel()
            } finally {
                conversation.close()
            }
            }
        } catch (error: OutOfMemoryError) {
            releaseForModelSwitch()
            throw AiProviderException.DeviceIncompatibleModel()
        } catch (error: AiProviderException.DeviceIncompatibleModel) {
            releaseForModelSwitch()
            throw error
        }
    }

    private fun ensureEngine(modelFile: File, backendPreference: AiLocalBackend) {
        val path = modelFile.absolutePath
        if (engine != null && loadedModelPath == path && loadedBackendPreference == backendPreference) return

        val previousEngine = engine
        engine = null
        loadedModelPath = null
        loadedBackendPreference = null
        previousEngine?.close()

        // Check available RAM only after releasing any previous model instance.
        if (!modelSuitabilitySource(modelFile)) {
            throw AiProviderException.DeviceIncompatibleModel()
        }

        // Per LiteRT-LM lifecycle requirements, do not retain or close an Engine
        // instance if initialize() throws. AUTO can safely fall back to a fresh CPU engine.
        val initialized = try {
            when (backendPreference) {
                AiLocalBackend.CPU -> createInitializedEngine(path, Backend.CPU())
                AiLocalBackend.GPU -> createInitializedEngine(path, Backend.GPU())
                AiLocalBackend.AUTO -> runCatching {
                    createInitializedEngine(path, Backend.GPU())
                }.getOrElse {
                    createInitializedEngine(path, Backend.CPU())
                }
            }
        } catch (error: AiProviderException) {
            throw error
        } catch (error: OutOfMemoryError) {
            throw AiProviderException.DeviceIncompatibleModel()
        } catch (error: Exception) {
            throw AiProviderException.UnsupportedLocalModel(error)
        }
        engine = initialized
        loadedModelPath = path
        loadedBackendPreference = backendPreference
    }

    private fun createInitializedEngine(path: String, backend: Backend): Engine {
        val cacheDirectory = File(appContext.cacheDir, "litert-cache").apply { mkdirs() }
        val candidate = Engine(
            EngineConfig(
                modelPath = path,
                backend = backend,
                cacheDir = cacheDirectory.absolutePath
            )
        )
        candidate.initialize()
        return candidate
    }

    /** Releases resident weights but keeps this provider reusable after a model-format switch. */
    override suspend fun releaseForModelSwitch() {
        if (closed.get()) return
        withContext(dispatcher) {
            val previousEngine = engine
            engine = null
            loadedModelPath = null
            loadedBackendPreference = null
            previousEngine?.close()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            executor.execute {
                try {
                    engine?.close()
                } finally {
                    engine = null
                    loadedModelPath = null
                    loadedBackendPreference = null
                    dispatcher.close()
                }
            }
        }.onFailure {
            dispatcher.close()
        }
    }

    private companion object {
        const val MAX_SYSTEM_INSTRUCTION_CHARACTERS = 4_000
        const val MAX_PROMPT_CHARACTERS = 12_000
        const val MAX_RESPONSE_CHARACTERS = 128_000
    }
}

/** Routes API requests through the selected wire protocol, independent of chat or voice entrypoint. */
class ConfigurableAiProvider(
    private val configSource: () -> AiRuntimeConfig,
    apiKeySource: suspend () -> String?,
    transport: AiHttpTransport,
    private val localProvider: AiProvider
) : AiProvider {
    private val apiProvider = ConfigurableApiAiProvider(
        configSource = configSource,
        apiKeySource = apiKeySource,
        transport = transport
    )

    override suspend fun complete(request: AiRequest): AiCompletion {
        val config = configSource()
        return when (config.mode) {
            AiRuntimeMode.LOCAL -> localProvider.complete(
                request.copy(maxOutputTokens = config.localMaxOutputTokens)
            )
            AiRuntimeMode.API -> apiProvider.complete(request, config)
        }
    }
}
