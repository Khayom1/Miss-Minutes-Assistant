package com.khayom1.missminutes.ai

import android.os.Bundle
import android.speech.SpeechRecognizer

/** Validate the complete delivered observation before any forwarding.
 * No selection, normalization or repair; no cap on Bundle/IPC allocation. */
internal fun boundedSpeechTranscriptAlternatives(alternatives: List<*>?): Boolean {
    val size = alternatives?.size ?: return false
    if (size !in 1..32) return false
    for (index in 0 until size) {
        val value = alternatives[index] as? String ?: return false
        if (value.length > 16_384) return false
        var offset = 0
        while (offset < value.length) {
            val unit = value[offset++]
            if (Character.isHighSurrogate(unit)) {
                if (offset == value.length || !Character.isLowSurrogate(value[offset++])) return false
            } else if (Character.isLowSurrogate(unit)) {
                return false
            }
        }
    }
    return alternatives.size == size
}

internal fun hasBoundedRoleTranscripts(results: Bundle): Boolean = try {
    boundedSpeechTranscriptAlternatives(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
} catch (_: RuntimeException) {
    false
}
