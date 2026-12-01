package com.khayom1.missminutes.mcp

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteMcpNoRetryTest {
    @Test
    fun ambiguous404ToolCallIsNotAutomaticallyRetried() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("remote_mcp_servers", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mcp_credentials_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val toolCallCount = AtomicInteger(0)
        val jsonMediaType = "application/json".toMediaType()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val buffer = Buffer()
                request.body?.writeTo(buffer)
                val payload = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
                val method = payload["method"]?.jsonPrimitive?.contentOrNull
                val requestId = payload["id"]?.jsonPrimitive?.longOrNull ?: 0L
                val (status, responseText) = when (method) {
                    "initialize" -> 200 to
                        """{"jsonrpc":"2.0","id":$requestId,"result":{"protocolVersion":"2025-06-18","capabilities":{},"serverInfo":{"name":"test","version":"1"}}}"""
                    "notifications/initialized" -> 202 to ""
                    "tools/list" -> 200 to
                        """{"jsonrpc":"2.0","id":$requestId,"result":{"tools":[{"name":"mutate","description":"Test side effect","inputSchema":{"type":"object","properties":{"value":{"type":"string"}},"required":["value"],"additionalProperties":false}}]}}"""
                    "tools/call" -> {
                        toolCallCount.incrementAndGet()
                        404 to """{"error":"not found"}"""
                    }
                    else -> error("Unexpected MCP request method: $method")
                }
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(status)
                    .message("mock")
                    .body(responseText.toResponseBody(jsonMediaType))
                    .build()
            }
            .build()

        try {
            val manager = RemoteMcpManager(context, client)
            assertTrue(manager.addServer("Test", "http://127.0.0.1:8000/mcp"))
            val discovery = manager.discover()
            val tool = discovery.tools.single()

            val error = runCatching {
                manager.call(tool, """{"value":"change"}""")
            }.exceptionOrNull()

            assertNotNull(error)
            assertTrue(error is RemoteMcpCallException)
            val remoteError = error as RemoteMcpCallException
            assertEquals(404, remoteError.statusCode)
            assertTrue(remoteError.outcomeUncertain)
            assertEquals(1, toolCallCount.get())
        } finally {
            context.getSharedPreferences("remote_mcp_servers", Context.MODE_PRIVATE).edit().clear().commit()
            context.getSharedPreferences("mcp_credentials_v1", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
