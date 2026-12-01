package com.khayom1.missminutes.ai

import java.io.File

/** On-device model containers supported by the installed inference backends. */
enum class LocalModelFormat(val minimumFileBytes: Long) {
    LITERT_LM(100L * 1024L * 1024L),
    GGUF(1L * 1024L * 1024L)
}

fun File.localModelFormat(): LocalModelFormat? = when (extension.lowercase()) {
    "litertlm" -> LocalModelFormat.LITERT_LM
    "gguf" -> LocalModelFormat.GGUF
    else -> null
}
