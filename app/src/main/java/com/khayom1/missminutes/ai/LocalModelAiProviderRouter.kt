package com.khayom1.missminutes.ai

import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Routes local inference to the engine matching the selected model's file format.
 * Only one backend is allowed to retain model weights at a time.
 */
class LocalModelAiProviderRouter(
    private val modelSource: () -> File?,
    private val liteRtProvider: AiProvider,
    private val ggufProvider: AiProvider
) : AiProvider, AutoCloseable {
    private val mutex = Mutex()
    private var activeFormat: LocalModelFormat? = null

    override suspend fun complete(request: AiRequest): AiCompletion = mutex.withLock {
        val model = modelSource()?.takeIf { it.isFile && it.canRead() }
            ?: throw AiProviderException.LocalModelMissing()
        val format = model.localModelFormat()
            ?: throw AiProviderException.UnsupportedLocalModel()

        if (activeFormat != null && activeFormat != format) {
            when (activeFormat) {
                LocalModelFormat.LITERT_LM ->
                    (liteRtProvider as? ReleasableLocalAiProvider)?.releaseForModelSwitch()
                LocalModelFormat.GGUF ->
                    (ggufProvider as? ReleasableLocalAiProvider)?.releaseForModelSwitch()
                null -> Unit
            }
        }

        activeFormat = format
        when (format) {
            LocalModelFormat.LITERT_LM -> liteRtProvider.complete(request)
            LocalModelFormat.GGUF -> ggufProvider.complete(request)
        }
    }

    override fun close() {
        activeFormat = null
        (liteRtProvider as? AutoCloseable)?.close()
        (ggufProvider as? AutoCloseable)?.close()
    }
}
