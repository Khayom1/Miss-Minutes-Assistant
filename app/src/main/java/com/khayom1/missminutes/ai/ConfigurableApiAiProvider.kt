package com.khayom1.missminutes.ai

/** Shared API protocol router used by interactive chat and background voice actions. */
class ConfigurableApiAiProvider(
    private val configSource: () -> AiRuntimeConfig,
    private val apiKeySource: suspend () -> String?,
    private val transport: AiHttpTransport
) : AiProvider {

    override suspend fun complete(request: AiRequest): AiCompletion =
        complete(request, configSource())

    suspend fun complete(request: AiRequest, config: AiRuntimeConfig): AiCompletion {
        if (config.mode != AiRuntimeMode.API) {
            throw AiProviderException.InvalidConfiguration(
                "This API adapter requires API/online mode. Select an API provider in AI settings."
            )
        }

        // Use one immutable settings snapshot for the whole request.
        return when (config.apiProtocol) {
            AiApiProtocol.OPENAI_CHAT -> OpenAiCompatibleAiProvider(
                configSource = { config },
                apiKeySource = apiKeySource,
                transport = transport
            ).complete(request)
            AiApiProtocol.CUSTOM_JSON -> CustomJsonAiProvider(
                configSource = { config },
                apiKeySource = apiKeySource,
                transport = transport
            ).complete(request)
        }
    }
}
