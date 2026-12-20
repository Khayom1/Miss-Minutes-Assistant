package com.khayom1.missminutes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Test

class AiProviderTest {
    private val validRequest = AiRequest(
        messages = listOf(AiMessage(AiRole.USER, "Hello Miss Minutes"))
    )

    @Test
    fun requestRejectsNonUserFinalMessageAndAcceptsExtendedOutputLimit() {
        val wrongFinalRole = runCatching {
            AiRequest(listOf(AiMessage(AiRole.ASSISTANT, "This cannot be the final input")))
        }.exceptionOrNull()
        val excessiveTokens = runCatching {
            AiRequest(listOf(AiMessage(AiRole.USER, "hello")), maxOutputTokens = 16_385)
        }.exceptionOrNull()
        val maximumSupported = AiRequest(
            listOf(AiMessage(AiRole.USER, "hello")),
            maxOutputTokens = 16_384
        )

        assertTrue(wrongFinalRole is IllegalArgumentException)
        assertTrue(excessiveTokens is IllegalArgumentException)
        assertEquals(16_384, maximumSupported.maxOutputTokens)
    }

    @Test
    fun localInferenceRuntimeIsAvailableAndRequiresACompatibleModelFile() {
        assertTrue(LocalInferenceStatus.isAvailable)
        assertTrue(LocalInferenceStatus.reason.contains(".litertlm"))
    }

    @Test
    fun deviceIncompatibleModelExplainsRecoveryPath() {
        val error = AiProviderException.DeviceIncompatibleModel()
        assertEquals(
            "This model is too large for the phone’s currently available memory. Select a lighter model or use an API provider.",
            error.message
        )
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
