package com.khayom1.missminutes.ai

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalModelFormatTest {
    @Test
    fun recognisesLiteRtAndGgufExtensionsWithoutCaseSensitivity() {
        assertEquals(LocalModelFormat.LITERT_LM, File("qwen3.litertlm").localModelFormat())
        assertEquals(LocalModelFormat.GGUF, File("qwen3.Q4_K_M.GGUF").localModelFormat())
    }

    @Test
    fun rejectsUnsupportedOrMissingExtensions() {
        assertNull(File("model.onnx").localModelFormat())
        assertNull(File("model").localModelFormat())
    }

    @Test
    fun exposesDifferentMinimumSizesForSupportedFormats() {
        assertEquals(100L * 1024L * 1024L, LocalModelFormat.LITERT_LM.minimumFileBytes)
        assertEquals(1L * 1024L * 1024L, LocalModelFormat.GGUF.minimumFileBytes)
    }
}
