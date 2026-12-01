package com.khayom1.missminutes.ai

import java.io.File

/** Routes local inference to the engine matching the selected model's file format. */
class LocalModelAiProviderRouter(
    private val modelSource: () -> File?,
    private val liteRtProvider: AiProvider,
    private val ggufProvider: AiProvider
) : AiProvider, AutoCloseable {
    override suspend fun complete(request: AiRequest): AiCompletion {
        val model = modelSource()?.takeIf { it.isFile && it.canRead() }
            ?: throw AiProviderException.LocalModelMissing()
        return when (model.localModelFormat()) {
            LocalModelFormat.LITERT_LM -> liteRtProvider.complete(request)
            LocalModelFormat.GGUF -> ggufProvider.complete(request)
            null -> throw AiProviderException.UnsupportedLocalModel()
        }
    }

    override fun close() {
        (liteRtProvider as? AutoCloseable)?.close()
        (ggufProvider as? AutoCloseable)?.close()
    }
}
