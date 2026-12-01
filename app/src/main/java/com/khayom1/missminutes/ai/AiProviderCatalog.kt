package com.khayom1.missminutes.ai

enum class AiProviderProtocol {
    DEEPSEEK_NATIVE,
    OPENAI_CHAT_COMPLETIONS,
    GEMINI_NATIVE,
    ANTHROPIC_MESSAGES,
    LOCAL
}

data class AiProviderDescriptor(
    val id: String,
    val title: String,
    val protocol: AiProviderProtocol,
    val defaultEndpoint: String?,
    val supportsTools: Boolean
)

/**
 * Providers using OpenAI Chat Completions can share one adapter. Native
 * protocols must be implemented by their own adapters; they are not silently
 * routed through an incompatible request format.
 */
object AiProviderCatalog {
    val descriptors = listOf(
        AiProviderDescriptor("deepseek", "DeepSeek", AiProviderProtocol.DEEPSEEK_NATIVE, "https://api.deepseek.com/chat/completions", true),
        AiProviderDescriptor("local", "Local model", AiProviderProtocol.LOCAL, null, false),
        AiProviderDescriptor("openai", "OpenAI", AiProviderProtocol.OPENAI_CHAT_COMPLETIONS, "https://api.openai.com/v1/chat/completions", true),
        AiProviderDescriptor("openrouter", "OpenRouter", AiProviderProtocol.OPENAI_CHAT_COMPLETIONS, "https://openrouter.ai/api/v1/chat/completions", true),
        AiProviderDescriptor("groq", "Groq", AiProviderProtocol.OPENAI_CHAT_COMPLETIONS, "https://api.groq.com/openai/v1/chat/completions", true),
        AiProviderDescriptor("together", "Together AI", AiProviderProtocol.OPENAI_CHAT_COMPLETIONS, "https://api.together.xyz/v1/chat/completions", true),
        AiProviderDescriptor("mistral", "Mistral", AiProviderProtocol.OPENAI_CHAT_COMPLETIONS, "https://api.mistral.ai/v1/chat/completions", true),
        AiProviderDescriptor("custom", "Custom endpoint", AiProviderProtocol.OPENAI_CHAT_COMPLETIONS, null, true)
    )

    fun find(id: String): AiProviderDescriptor? = descriptors.firstOrNull { it.id == id }
}

data class AiDeviceCapabilities(
    val totalRamMb: Int,
    val availableRamMb: Int,
    val cpuCores: Int,
    val isLowRamDevice: Boolean,
    val androidApiLevel: Int
) {
    init {
        require(totalRamMb > 0)
        require(availableRamMb in 0..totalRamMb)
        require(cpuCores > 0)
        require(androidApiLevel >= 26)
    }
}

data class LocalModelRecommendation(
    val available: Boolean,
    val modelSizeLabel: String,
    val maxModelFileBytes: Long,
    val quantization: String,
    val explanation: String
)

/**
 * Conservative CPU-first guidance. It is a recommendation, not a guarantee:
 * actual model compatibility and latency still depend on the model build,
 * tokenizer, context length, thermal state and free memory.
 */
object LocalModelAdvisor {
    fun recommend(device: AiDeviceCapabilities): LocalModelRecommendation {
        val usableRam = minOf(device.availableRamMb, device.totalRamMb - 1_500)
        if (device.isLowRamDevice || device.totalRamMb < 4_000 || usableRam < 1_500) {
            return LocalModelRecommendation(
                available = false,
                modelSizeLabel = "Cloud AI recommended",
                maxModelFileBytes = 0,
                quantization = "—",
                explanation = "The device should keep memory available for Android and the assistant. Use a cloud provider or a smaller model only after a measured compatibility check."
            )
        }
        return when {
            device.totalRamMb >= 7_000 && usableRam >= 3_000 ->
                LocalModelRecommendation(true, "1.5B–3B parameters", 2_000_000_000L, "4-bit quantized", "Best starting range for an 8 GB phone. Start with a 1.5B–2B model; try 3B only if memory use and temperature remain stable.")
            device.totalRamMb >= 5_500 && usableRam >= 2_200 ->
                LocalModelRecommendation(true, "1B–2B parameters", 1_300_000_000L, "4-bit quantized", "Balanced local inference range. Keep the context window modest to reduce memory pressure.")
            else ->
                LocalModelRecommendation(true, "0.5B–1B parameters", 750_000_000L, "4-bit quantized", "Use a small model and a short context window. Larger models may cause memory pressure or slow generation.")
        }
    }
}
