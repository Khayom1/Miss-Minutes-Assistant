package com.khayom1.missminutes.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend\nimport com.google.ai.edge.litertlm.Contents\nimport com.google.ai.edge.litertlm.ConversationConfig\nimport com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device text generation backed by LiteRT-LM.
 *
 * One dedicated thread owns the Engine and every Conversation operation.
 * The selected model remains in app-private storage and is never copied into the APK.
 */
class LiteRtLocalAiProvider(
    context: Context,
    private val modelSource: () -> File?,\n    private val configSource: () -> AiRuntimeConfig
) : AiProvider, AutoCloseable {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MissMinutes-LiteRT").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val closed = AtomicBoolean(false)
    private var engine: Engine? = null
    private var loadedModelPath: String? = null\n    private var loadedBackendPreference: AiLocalBackend? = null

    override suspend fun complete(request: AiRequest): AiCompletion {
        if (closed.get()) throw AiProviderException.Unavailable()
        val modelFile = withContext(Dispatchers.IO) { modelSource() }
            ?.takeIf { it.isFile && it.canRead() && it.length() > 0 }
            ?: throw AiProviderException.LocalModelMissing()

        return withContext(dispatcher) {
            if (closed.get()) throw AiProviderException.Unavailable()
            ensureEngine(modelFile)

            // The local text runtime is deliberately chat-only in this first release.
            // Tool definitions are not forwarded as executable tools; no device or
            // account action can run from an offline model response.
            val prompt = request.messages.joinToString(separator = "\n\n") { message ->
                val role = when (message.role) {
                    AiRole.SYSTEM -> "System"
                    AiRole.USER -> "User"
                    AiRole.ASSISTANT -> "Assistant"
                    AiRole.TOOL -> "Tool result"
                }
                "$role:\n${message.content}"
            }.takeLast(MAX_PROMPT_CHARACTERS)

            val conversation = checkNotNull(engine).createConversation(\n                ConversationConfig(\n                    systemInstruction = Contents.of(systemInstruction),\n                    samplerConfig = SamplerConfig(\n                        topK = config.localTopK,\n                        topP = config.localTopP,\n                        temperature = config.localTemperature\n                    ),\n                    maxOutputToken = config.localMaxOutputTokens\n                )\n            )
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
            } finally {
                conversation.close()
            }
        }
    }

    private fun ensureEngine(modelFile: File) {
        val path = modelFile.absolutePath
        if (engine != null && loadedModelPath == path) return

        engine?.close()
        engine = null
        loadedModelPath = null

        // Do not retain or close a candidate if initialize() fails. LiteRT-LM
        // requires the engine to be stored only after initialization succeeds.
        val candidate = Engine(
            EngineConfig(
                modelPath = path,
                backend = Backend.CPU(),
                cacheDir = File(appContext.cacheDir, "litert-cache").absolutePath
            )
        )
        candidate.initialize()
        engine = candidate
        loadedModelPath = path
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
                    dispatcher.close()
                }
            }
        }.onFailure {
            dispatcher.close()
        }
    }

    private companion object {
        const val MAX_SYSTEM_INSTRUCTION_CHARACTERS = 4_000\n        const val MAX_PROMPT_CHARACTERS = 12_000
        const val MAX_RESPONSE_CHARACTERS = 64_000
    }
}

/** Chooses the current API or on-device runtime at request time, so Settings changes apply immediately. */
class ConfigurableAiProvider(
    private val configSource: () -> AiRuntimeConfig,
    apiKeySource: suspend () -> String?,
    transport: AiHttpTransport,
    private val localProvider: AiProvider
) : AiProvider {
    private val apiProvider = OpenAiCompatibleAiProvider(
        configSource = configSource,
        apiKeySource = apiKeySource,
        transport = transport
    )

    override suspend fun complete(request: AiRequest): AiCompletion =
        when (configSource().mode) {
            AiRuntimeMode.API -> apiProvider.complete(request)
            AiRuntimeMode.LOCAL -> localProvider.complete(request)
        }
}
