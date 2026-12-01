package com.khayom1.missminutes.ai

/** Shared API protocol router used by interactive chat and background voice actions. */
class ConfigurableApiAiProvider(
    private val configSource: () -> AiRuntimeConfig,
    apiKeySource: suspend () -> String?,
    transport: AiHttpTransport
) : AiProvider {
    private val openAiProvider = OpenAiCompatibleAiProvider(
        configSource = configSource,
        apiKeySource = apiKeySource,
        transport = transport
    )
    private val customJsonProvider = CustomJsonAiProvider(
        configSource = configSource,
        apiKeySource = apiKeySource,
        transport = transport
    )

    override suspend fun complete(request: AiRequest): AiCompletion =
        complete(request, configSource())

    suspend fun complete(request: AiRequest, config: AiRuntimeConfig): AiCompletion {
        if (config.mode != AiRuntimeMode.API) {
            throw AiProviderException.InvalidConfiguration(
                "This API adapter requires API/online mode. Select an API provider in AI settings."
            )
        }
        return when (config.apiProtocol) {
            AiApiProtocol.OPENAI_CHAT -> openAiProvider.complete(request)
            AiApiProtocol.CUSTOM_JSON -> customJsonProvider.complete(request)
        }
    }
}
