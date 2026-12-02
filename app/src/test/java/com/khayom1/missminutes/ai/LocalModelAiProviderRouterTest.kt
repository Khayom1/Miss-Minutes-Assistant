package com.khayom1.missminutes.ai

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelAiProviderRouterTest {
    private class RecordingProvider(private val resultModel: String) : ReleasableLocalAiProvider {
        var calls = 0
        var closed = false
        var releases = 0
        override suspend fun releaseForModelSwitch() { releases++ }
        override suspend fun complete(request: AiRequest): AiCompletion {
            calls++
            return AiCompletion(content = "ok", model = resultModel)
        }
        override fun close() {
            closed = true
        }
    }

    private fun temporaryModel(extension: String): File =
        File.createTempFile("model-", ".$extension").apply {
            writeText("test file")
            deleteOnExit()
        }

    private val request = AiRequest(listOf(AiMessage(AiRole.USER, "Hello")))

    @Test
    fun routesEachLocalFileFormatToItsOwnInferenceEngine() = runBlocking {
        val litertFile = temporaryModel("litertlm")
        val ggufFile = temporaryModel("gguf")
        try {
            var selected: File? = litertFile
            val liteRt = RecordingProvider("LiteRT")
            val gguf = RecordingProvider("GGUF")
            val router = LocalModelAiProviderRouter({ selected }, liteRt, gguf)

            assertEquals("LiteRT", router.complete(request).model)
            selected = ggufFile
            assertEquals("GGUF", router.complete(request).model)
            assertEquals(1, liteRt.calls)
            assertEquals(1, gguf.calls)
        } finally {
            litertFile.delete()
            ggufFile.delete()
        }
    }

    @Test
    fun releasesInactiveModelEngineBeforeSwitchingLocalFormats() = runBlocking {
        val litertFile = temporaryModel("litertlm")
        val ggufFile = temporaryModel("gguf")
        try {
            var selected: File? = litertFile
            val liteRt = RecordingProvider("LiteRT")
            val gguf = RecordingProvider("GGUF")
            val router = LocalModelAiProviderRouter({ selected }, liteRt, gguf)

            router.complete(request)
            assertEquals(0, liteRt.releases)
            selected = ggufFile
            router.complete(request)
            assertEquals(1, liteRt.releases)
            assertEquals(0, gguf.releases)

            router.complete(request)
            assertEquals(1, liteRt.releases)
            selected = litertFile
            router.complete(request)
            assertEquals(1, gguf.releases)
            assertEquals(2, liteRt.calls)
            assertEquals(2, gguf.calls)
        } finally {
            litertFile.delete()
            ggufFile.delete()
        }
    }

    @Test
    fun rejectsMissingOrUnsupportedLocalModels() = runBlocking {
        val unsupported = temporaryModel("onnx")
        try {
            val provider = RecordingProvider("unused")
            val router = LocalModelAiProviderRouter({ null }, provider, provider)
            val missing = runCatching { router.complete(request) }.exceptionOrNull()
            assertTrue(missing is AiProviderException.LocalModelMissing)

            val unsupportedRouter = LocalModelAiProviderRouter({ unsupported }, provider, provider)
            val invalid = runCatching { unsupportedRouter.complete(request) }.exceptionOrNull()
            assertTrue(invalid is AiProviderException.UnsupportedLocalModel)
        } finally {
            unsupported.delete()
        }
    }

    @Test
    fun closesBothRuntimeProviders() {
        val liteRt = RecordingProvider("LiteRT")
        val gguf = RecordingProvider("GGUF")
        LocalModelAiProviderRouter({ null }, liteRt, gguf).close()
        assertTrue(liteRt.closed)
        assertTrue(gguf.closed)
    }
}

class ConfigurableAiProviderLocalSettingsTest {
    private class RecordingProvider : AiProvider {
        var receivedMaxTokens: Int? = null
        override suspend fun complete(request: AiRequest): AiCompletion {
            receivedMaxTokens = request.maxOutputTokens
            return AiCompletion(content = "local", model = "recording")
        }
    }

    private object NoNetworkTransport : AiHttpTransport {
        override suspend fun post(url: String, headers: Map<String, String>, body: String): AiHttpResponse {
            error("The local runtime must not send a network request.")
        }
    }

    @Test
    fun appliesConfiguredOutputTokenLimitToTheSelectedLocalRuntime() = runBlocking {
        val local = RecordingProvider()
        val config = AiRuntimeConfig(
            mode = AiRuntimeMode.LOCAL,
            localMaxOutputTokens = 512
        )
        val provider = ConfigurableAiProvider(
            configSource = { config },
            apiKeySource = { null },
            transport = NoNetworkTransport,
            localProvider = local
        )
        provider.complete(AiRequest(listOf(AiMessage(AiRole.USER, "Hello"))))
        assertEquals(512, local.receivedMaxTokens ?: -1)
    }
}
