package com.khayom1.missminutes.ai

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderTest {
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
        val nonTimeoutInterruptedIo = mapAiTransportIOException(InterruptedIOException("stream closed"))

        assertTrue(socketTimeout is AiProviderException.Timeout)
        assertTrue(interruptedTimeout is AiProviderException.Timeout)
        assertTrue(dnsFailure is AiProviderException.Unavailable)
        assertTrue(genericIoFailure is AiProviderException.Unavailable)
        assertTrue(nonTimeoutInterruptedIo is AiProviderException.Unavailable)
    }
}
