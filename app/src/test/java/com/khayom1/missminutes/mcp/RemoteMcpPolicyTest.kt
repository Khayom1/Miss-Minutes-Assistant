package com.khayom1.missminutes.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.OkHttpClient

class RemoteMcpPolicyTest {
    @Test
    fun allowsHttpsEndpoints() {
        assertEquals("https://example.com/mcp", normalizeMcpEndpoint("https://example.com/mcp"))
    }

    @Test
    fun allowsOnlyLoopbackHttpEndpoints() {
        assertEquals("http://127.0.0.1:8000/mcp", normalizeMcpEndpoint("http://127.0.0.1:8000/mcp"))
        assertEquals("http://localhost:3000/mcp", normalizeMcpEndpoint("http://localhost:3000/mcp"))
        assertNull(normalizeMcpEndpoint("http://[::1]:8000/mcp"))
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
    fun injectedHttpClientsCannotReenableAutomaticRetriesOrRedirects() {
        val callerConfigured = OkHttpClient.Builder()
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        val hardened = hardenedMcpHttpClient(callerConfigured)

        assertFalse(hardened.retryOnConnectionFailure)
        assertFalse(hardened.followRedirects)
        assertFalse(hardened.followSslRedirects)
        assertTrue(callerConfigured.retryOnConnectionFailure)
    }

    @Test
    fun remoteAnnotationsCannotBypassUserApproval() {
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
        assertTrue(readOnly.requiresConfirmation)
        assertTrue(destructive.requiresConfirmation)
        assertTrue(write.requiresConfirmation)
    }

    @Test
    fun remoteMcpApprovalPreviewRedactsSensitiveFields() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"repository":{"type":"string"},"token":{"type":"string"}},"required":["repository"],"additionalProperties":false}"""
        ).jsonObject
        val preview = remoteMcpArgumentPreview(
            """{"repository":"Khayom1/Miss-Minutes-Assistant","token":"very-secret-token"}""",
            schema
        )
        assertEquals(
            listOf("repository: \"Khayom1/Miss-Minutes-Assistant\"", "token: [redacted]"),
            preview
        )
        assertFalse(preview.orEmpty().joinToString().contains("very-secret-token"))
    }

    @Test
    fun remoteMcpApprovalPreviewRejectsUnknownAndMissingRequiredArguments() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"],"additionalProperties":false}"""
        ).jsonObject
        assertNull(remoteMcpArgumentPreview("""{"other":"value"}""", schema))
        assertNull(remoteMcpArgumentPreview("""{}""", schema))
    }


    @Test
    fun remoteMcpApprovalPreviewRedactsSecretsInsideNestedObjectsAndArrays() {
        val schema = Json.parseToJsonElement(
            """
            {
              "type": "object",
              "properties": {
                "payload": {
                  "type": "object",
                  "properties": {
                    "note": {"type": "string"},
                    "token": {"type": "string"}
                  }
                },
                "items": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "name": {"type": "string"},
                      "apiKey": {"type": "string"}
                    }
                  }
                }
              }
            }
            """.trimIndent()
        ).jsonObject
        val preview = remoteMcpArgumentPreview(
            """{"payload":{"note":"safe","token":"nested-secret"},"items":[{"name":"item","apiKey":"nested-api-key"}]}""",
            schema
        )
        val rendered = preview.orEmpty().joinToString("\n")
        assertTrue(rendered.contains("[redacted]"))
        assertFalse(rendered.contains("nested-secret"))
        assertFalse(rendered.contains("nested-api-key"))
        assertTrue(rendered.contains("safe"))
    }

    @Test
    fun remoteMcpApprovalPreviewRejectsMalformedRequiredAndOversizedNestedStructures() {
        val malformed = Json.parseToJsonElement(
            """{"type":"object","required":"path","properties":{"path":{"type":"string"}}}"""
        ).jsonObject
        assertNull(remoteMcpArgumentPreview("""{"path":"x"}""", malformed))
        val deep = """{"value":{"a":{"b":{"c":{"d":{"e":"too deep"}}}}}}"""
        assertNull(remoteMcpArgumentPreview(deep, Json.parseToJsonElement("""{"type":"object"}""").jsonObject))
    }

    @Test
    fun remoteMcpApprovalPreviewRejectsTypeMismatch() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"count":{"type":"integer"}}}"""
        ).jsonObject
        assertNull(remoteMcpArgumentPreview("""{"count":"three"}""", schema))
    }

    @Test
    fun remoteMcpApprovalPreviewRedactsCredentialLikeValuesInOrdinaryNestedFields() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"payload":{"type":"object","properties":{"note":{"type":"string"}}}}}"""
        ).jsonObject
        val secret = "ghp_" + "A".repeat(36)
        val preview = remoteMcpArgumentPreview(
            """{"payload":{"note":"diagnostic value $secret"}}""",
            schema
        )
        val rendered = preview.orEmpty().joinToString(" ")
        assertTrue(rendered.contains("[redacted]"))
        assertFalse(rendered.contains(secret))
    }

    @Test
    fun remoteMcpApprovalPreviewRedactsFieldNamesWithHiddenCompatibilityAndConfusableUnicode() {
        val confusableTokenField = "tоken"
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"payload":{"type":"object","properties":{"pass\u200Bword":{"type":"string"},"ａｐｉＫｅｙ":{"type":"string"},"$confusableTokenField":{"type":"string"}}}}}"""
        ).jsonObject
        val preview = remoteMcpArgumentPreview(
            """{"payload":{"pass\u200Bword":"hidden-password-value","ａｐｉＫｅｙ":"hidden-api-key-value","$confusableTokenField":"confusable-token-value"}}""",
            schema
        )
        val rendered = preview.orEmpty().joinToString(" ")

        assertTrue(rendered.contains("[redacted]"))
        assertFalse(rendered.contains("hidden-password-value"))
        assertFalse(rendered.contains("hidden-api-key-value"))
        assertFalse(rendered.contains("confusable-token-value"))
    }

}
