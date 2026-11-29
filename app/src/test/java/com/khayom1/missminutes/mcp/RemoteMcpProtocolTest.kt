package com.khayom1.missminutes.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteMcpProtocolTest {
    @Test
    fun responseMustMatchJsonRpcVersionAndRequestId() {
        val valid = Json.parseToJsonElement("""{"jsonrpc":"2.0","id":17,"result":{}}""").jsonObject
        val stale = Json.parseToJsonElement("""{"jsonrpc":"2.0","id":16,"result":{}}""").jsonObject
        val wrongVersion = Json.parseToJsonElement("""{"jsonrpc":"1.0","id":17,"result":{}}""").jsonObject
        val missingResult = Json.parseToJsonElement("""{"jsonrpc":"2.0","id":17}""").jsonObject

        assertTrue(isValidMcpRpcResponse(valid, 17))
        assertFalse(isValidMcpRpcResponse(stale, 17))
        assertFalse(isValidMcpRpcResponse(wrongVersion, 17))
        assertFalse(isValidMcpRpcResponse(missingResult, 17))
    }

    @Test
    fun validJsonRpcErrorEnvelopeIsStillRecognizedAsAResponse() {
        val error = Json.parseToJsonElement(
            """{"jsonrpc":"2.0","id":9,"error":{"code":-32601,"message":"Method not found"}}"""
        ).jsonObject
        assertTrue(isValidMcpRpcResponse(error, 9))
    }

    @Test
    fun ambiguousMcpCallFailuresAreNeverEligibleForAutomaticRetry() {
        assertTrue(isMcpCallOutcomeUncertain(null))
        assertTrue(isMcpCallOutcomeUncertain(404))
        assertTrue(isMcpCallOutcomeUncertain(408))
        assertTrue(isMcpCallOutcomeUncertain(425))
        assertTrue(isMcpCallOutcomeUncertain(429))
        assertTrue(isMcpCallOutcomeUncertain(500))
        assertFalse(isMcpCallOutcomeUncertain(401))
        assertFalse(isMcpCallOutcomeUncertain(403))
    }
}
