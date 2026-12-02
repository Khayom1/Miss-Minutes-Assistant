package com.khayom1.missminutes.ai

/**
 * Local inference backend that can release model weights without permanently
 * shutting down the provider. Used when switching between model formats.
 */
interface ReleasableLocalAiProvider : AiProvider, AutoCloseable {
    suspend fun releaseForModelSwitch()
}
