package com.khayom1.missminutes.ai

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderTest {
    private val validRequest = AiRequest(
        messages = listOf(AiMessage(AiRole.USER, "Hello Miss Minutes"))
    )

    @Test
    fun requestRejectsNonUserFinalMessageAndExcessiveOutputLimit() {
        val wrongFinalRole = runCatching {
            AiRequest(listOf(AiMessage(AiRole.ASSISTANT, "This cannot be the final input")))
        }.exceptionOrNull()
        val excessiveTokens = runCatching {
            AiRequest(listOf(AiMessage(AiRole.USER, "hello")), maxOutputTokens = 4_096)
        }.exceptionOrNull()
        assertTrue(wrongFinalRole is IllegalArgumentException)
        assertTrue(excessiveTokens is IllegalArgumentException)
    }

    @Test
    fun localInferenceIsExplicitlyUnavailableWithoutAnInstalledRuntime() {
        assertFalse(LocalInferenceStatus.isAvailable)
        assertTrue(LocalInferenceStatus.reason.isNotBlank())
    }

    @Test
    fun transportTimeoutsAreDistinguishedFromConnectivityFailures() {
        val socketTimeout = mapAiTransportIOException(SocketTimeoutException("read timed out"))
        val interruptedTimeout = mapAiTransportIOException(InterruptedIOException("timeout"))
        val dnsFailure = mapAiTransportIOException(UnknownHostException("provider.example"))
        val genericIoFailure = mapAiTransportIOException(IOException("connection reset"))

        assertTrue(socketTimeout is AiProviderException.Timeout)
        assertTrue(interruptedTimeout is AiProviderException.Timeout)
        assertTrue(dnsFailure is AiProviderException.Unavailable)
        assertTrue(genericIoFailure is AiProviderException.Unavailable)
    }
}
