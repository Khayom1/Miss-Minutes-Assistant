package com.khayom1.missminutes.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteMcpPolicyTest {
    @Test
    fun allowsHttpsEndpoints() {
        assertEquals("https://example.com/mcp", normalizeMcpEndpoint("https://example.com/mcp"))
    }

    @Test
    fun allowsOnlyLoopbackHttpEndpoints() {
        assertEquals("http://127.0.0.1:8000/mcp", normalizeMcpEndpoint("http://127.0.0.1:8000/mcp"))
        assertEquals("http://localhost:3000/mcp", normalizeMcpEndpoint("http://localhost:3000/mcp"))
        assertNull(normalizeMcpEndpoint("http://example.com/mcp"))
        assertNull(normalizeMcpEndpoint("http://192.168.1.2:8000/mcp"))
    }

    @Test
    fun rejectsDangerousOrMalformedEndpointForms() {
        assertNull(normalizeMcpEndpoint("file:///etc/passwd"))
        assertNull(normalizeMcpEndpoint("https://user:pass@example.com/mcp"))
        assertNull(normalizeMcpEndpoint("https://example.com/mcp#fragment"))
        assertNull(normalizeMcpEndpoint("not a url"))
    }

    @Test
    fun unknownOrWriteAnnotationsRequireApproval() {
        val unknown = RemoteMcpTool(
            serverId = "0123456789ab",
            serverName = "Test",
            sourceName = "unknown_tool",
            callName = "mcp_01234567_unknown_tool",
            description = "unknown",
            inputSchema = buildJsonObject {},
            readOnly = null,
            destructive = null
        )
        val readOnly = unknown.copy(readOnly = true)
        val destructive = unknown.copy(readOnly = true, destructive = true)
        val write = unknown.copy(readOnly = false)
        assertTrue(unknown.requiresConfirmation)
        assertFalse(readOnly.requiresConfirmation)
        assertTrue(destructive.requiresConfirmation)
        assertTrue(write.requiresConfirmation)
    }
}
