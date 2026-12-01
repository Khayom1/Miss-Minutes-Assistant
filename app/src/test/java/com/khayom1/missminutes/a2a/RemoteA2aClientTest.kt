package com.khayom1.missminutes.a2a

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteA2aClientTest {
    @Test
    fun endpointPolicyAllowsHttpsAndLoopbackOnlyHttp() {
        assertEquals("https://agent.example/a2a", normalizeA2aEndpoint("https://agent.example/a2a"))
        assertEquals("http://localhost:8080", normalizeA2aEndpoint("http://localhost:8080"))
        assertEquals("http://127.0.0.1:8000/a2a", normalizeA2aEndpoint("http://127.0.0.1:8000/a2a"))
        assertNull(normalizeA2aEndpoint("http://10.0.0.2:8000/a2a"))
        assertNull(normalizeA2aEndpoint("http://[::1]:8000/a2a"))
        assertNull(normalizeA2aEndpoint("https://user:pass@agent.example/a2a"))
        assertNull(normalizeA2aEndpoint("https://agent.example/a2a?token=secret"))
    }

    @Test
    fun discoveryUsesTheWellKnownAgentCardPath() {
        assertEquals(
            "https://agent.example/.well-known/agent-card.json",
            buildA2aAgentCardUrl("https://agent.example/a2a")
        )
        assertEquals(
            "https://agent.example/.well-known/agent-card.json",
            buildA2aAgentCardUrl("https://agent.example/.well-known/agent-card.json")
        )
    }

    @Test
    fun parsesBoundedAgentCardAndSkillsFromSameOrigin() {
        val payload = Json.parseToJsonElement(
            """
            {
              "name": "Research Agent",
              "description": "Provides bounded research summaries.",
              "version": "1.0",
              "url": "https://agent.example/a2a",
              "skills": [
                {"id": "summarize", "name": "Summarize", "description": "Summarize text."}
              ]
            }
            """.trimIndent()
        ).jsonObject

        val card = parseA2aAgentCard(payload, "https://agent.example")

        assertNotNull(card)
        assertEquals("Research Agent", card?.name)
        assertEquals("https://agent.example/a2a", card?.endpointUrl)
        assertEquals("summarize", card?.skills?.single()?.id)
    }

    @Test
    fun supportsJsonRpcInterfaceAndRejectsCrossOriginOrUnsupportedBinding() {
        val valid = Json.parseToJsonElement(
            """
            {
              "name": "Agent",
              "supportedInterfaces": [
                {
                  "url": "https://agent.example/http",
                  "protocolBinding": "HTTP+JSON",
                  "protocolVersion": "1.0"
                },
                {
                  "url": "https://agent.example/rpc",
                  "protocolBinding": "JSONRPC",
                  "protocolVersion": "1.0"
                }
              ]
            }
            """.trimIndent()
        ).jsonObject
        val crossOrigin = Json.parseToJsonElement(
            """{"name":"Agent","url":"https://other.example/rpc"}"""
        ).jsonObject
        val unsupported = Json.parseToJsonElement(
            """
            {
              "name": "Agent",
              "supportedInterfaces": [
                {"url":"https://agent.example/rpc","protocolBinding":"HTTP+JSON"}
              ]
            }
            """.trimIndent()
        ).jsonObject

        assertEquals("https://agent.example/rpc", parseA2aAgentCard(valid, "https://agent.example")?.endpointUrl)
        assertEquals("1.0", parseA2aAgentCard(valid, "https://agent.example")?.protocolVersion)
        assertNull(parseA2aAgentCard(crossOrigin, "https://agent.example"))
        assertNull(parseA2aAgentCard(unsupported, "https://agent.example"))
    }

    @Test
    fun invocationRequestUsesBoundedUserMessageAndJsonRpcMethod() {
        val request = buildA2aMessageRequest(42, "Summarize this document.")

        assertEquals("2.0", request["jsonrpc"]?.toString()?.trim('"'))
        assertEquals("42", request["id"]?.toString())
        assertEquals("message/send", request["method"]?.toString()?.trim('"'))
        val message = request["params"]!!.jsonObject["message"]!!.jsonObject
        assertEquals("user", message["role"]?.toString()?.trim('"'))
        assertEquals(
            "Summarize this document.",
            message["parts"]!!.let { (it as kotlinx.serialization.json.JsonArray).single().jsonObject["text"]?.toString()?.trim('"') }
        )
    }

    @Test
    fun a2a10UsesPascalCaseMethodsAndRoleEnum() {
        val message = buildA2aMessageRequest(43, "Hello Gimi.", "1.0")
        assertEquals("SendMessage", message["method"]?.toString()?.trim('"'))
        val userMessage = message["params"]!!.jsonObject["message"]!!.jsonObject
        assertEquals("ROLE_USER", userMessage["role"]?.toString()?.trim('"'))
        assertEquals(
            "Hello Gimi.",
            userMessage["parts"]!!.let { (it as JsonArray).single().jsonObject["text"]?.toString()?.trim('"') }
        )
        assertNull(userMessage["parts"]!!.let { (it as JsonArray).single().jsonObject["kind"] })

        val task = buildA2aTaskGetRequest(44, "task-123", "1.0")
        assertEquals("GetTask", task["method"]?.toString()?.trim('"'))
        assertEquals("task-123", task["params"]!!.jsonObject["id"]?.toString()?.trim('"'))
    }

    @Test
    fun unsupportedA2aProtocolVersionsAreRejected() {
        assertTrue(runCatching { buildA2aMessageRequest(1, "hello", "2.0") }.isFailure)
        assertTrue(runCatching { buildA2aTaskGetRequest(1, "task-1", "2.0") }.isFailure)
    }

    @Test
    fun jsonRpcResponseMustMatchTheInvocationId() {
        val valid = Json.parseToJsonElement(
            """{"jsonrpc":"2.0","id":42,"result":{"message":{"parts":[{"text":"done"}]}}}"""
        ).jsonObject
        val stale = Json.parseToJsonElement(
            """{"jsonrpc":"2.0","id":41,"result":{}}"""
        ).jsonObject
        val wrongVersion = Json.parseToJsonElement(
            """{"jsonrpc":"1.0","id":42,"result":{}}"""
        ).jsonObject

        assertTrue(isValidA2aJsonRpcResponse(valid, 42))
        assertFalse(isValidA2aJsonRpcResponse(stale, 42))
        assertFalse(isValidA2aJsonRpcResponse(wrongVersion, 42))
    }

    @Test
    fun invocationRequiresExplicitApproval() {
        try {
            requireA2aApproval(false)
            throw AssertionError("Expected explicit approval to be required.")
        } catch (_: SecurityException) {
            // expected
        }
        requireA2aApproval(true)
    }

    @Test
    fun ambiguousA2aInvocationResponsesAreNotRetryable() {
        assertTrue(isA2aInvocationOutcomeUncertain(null))
        assertTrue(isA2aInvocationOutcomeUncertain(404))
        assertTrue(isA2aInvocationOutcomeUncertain(408))
        assertTrue(isA2aInvocationOutcomeUncertain(425))
        assertTrue(isA2aInvocationOutcomeUncertain(429))
        assertTrue(isA2aInvocationOutcomeUncertain(500))
        assertFalse(isA2aInvocationOutcomeUncertain(401))
        assertFalse(isA2aInvocationOutcomeUncertain(400))
    }

    @Test
    fun discoveryUsesBoundedWellKnownRequestAndTransientBearerHeader() = runBlocking {
        var captured: Request? = null
        val http = OkHttpClient.Builder()
            .followRedirects(true)
            .addInterceptor { chain ->
                captured = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"name":"Agent","url":"https://agent.example/a2a"}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val card = RemoteA2aClient(http).discover("https://agent.example", "fixture-token")

        assertEquals("/.well-known/agent-card.json", captured?.url?.encodedPath)
        assertEquals("Bearer fixture-token", captured?.header("Authorization"))
        assertEquals("Agent", card.name)
    }

    @Test
    fun approvedInvocationSendsOneJsonRpcMessageAndReturnsUntrustedText() = runBlocking {
        var capturedBody: String? = null
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = Buffer()
            chain.request().body?.writeTo(buffer)
            capturedBody = buffer.readUtf8()
            val request = Json.parseToJsonElement(capturedBody!!).jsonObject
            val id = request["id"]!!.toString()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"jsonrpc":"2.0","id":$id,"result":{"task":{"id":"task-1","status":{"state":"completed","message":{"parts":[{"text":"remote result"}]}}}}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val result = RemoteA2aClient(http).sendMessage(card, "Summarize this.", userApproved = true)

        assertEquals("task-1", result.taskId)
        assertEquals("completed", result.state)
        assertEquals("remote result", result.text)
        val request = Json.parseToJsonElement(capturedBody!!).jsonObject
        assertEquals("message/send", request["method"]?.toString()?.trim('"'))
    }

    @Test
    fun a2a10SendAndTaskLookupUseAdvertisedJsonRpcVersion() = runBlocking {
        val requests = mutableListOf<Pair<Request, String>>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val buffer = Buffer()
            request.body?.writeTo(buffer)
            val raw = buffer.readUtf8()
            requests += request to raw
            val id = Json.parseToJsonElement(raw).jsonObject["id"]!!.toString()
            val body = when (Json.parseToJsonElement(raw).jsonObject["method"]?.toString()?.trim('"')) {
                "SendMessage" ->
                    """{"jsonrpc":"2.0","id":$id,"result":{"task":{"id":"task-v1","status":{"state":"TASK_STATE_WORKING"}}}}"""
                "GetTask" ->
                    """{"jsonrpc":"2.0","id":$id,"result":{"id":"task-v1","status":{"state":"TASK_STATE_COMPLETED"},"artifacts":[{"parts":[{"text":"finished"}]}]}}"""
                else -> throw AssertionError("Unexpected A2A 1.0 method.")
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement(
                """
                {
                  "name":"Gimi sample",
                  "version":"1.0.0",
                  "supportedInterfaces":[
                    {
                      "url":"https://agent.example/a2a/jsonrpc",
                      "protocolBinding":"JSONRPC",
                      "protocolVersion":"1.0"
                    }
                  ]
                }
                """.trimIndent()
            ).jsonObject,
            "https://agent.example"
        )!!
        val client = RemoteA2aClient(http)

        val sent = client.sendMessage(card, "Hello Gimi.", userApproved = true)
        val fetched = client.getTask(card, "task-v1", userApproved = true)

        assertEquals("task-v1", sent.taskId)
        assertEquals("TASK_STATE_WORKING", sent.state)
        assertEquals("task-v1", fetched.taskId)
        assertEquals("TASK_STATE_COMPLETED", fetched.state)
        assertEquals("finished", fetched.text)
        assertEquals(2, requests.size)
        val sendRequest = Json.parseToJsonElement(requests[0].second).jsonObject
        val taskRequest = Json.parseToJsonElement(requests[1].second).jsonObject
        assertEquals("1.0", requests[0].first.header("A2A-Version"))
        assertEquals("SendMessage", sendRequest["method"]?.toString()?.trim('"'))
        assertEquals("ROLE_USER", sendRequest["params"]!!.jsonObject["message"]!!.jsonObject["role"]?.toString()?.trim('"'))
        assertEquals("1.0", requests[1].first.header("A2A-Version"))
        assertEquals("GetTask", taskRequest["method"]?.toString()?.trim('"'))
    }

    @Test
    fun unapprovedInvocationDoesNotDispatchAnyRequest() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { calls++; throw IOException("must not dispatch") }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val error = runCatching {
            RemoteA2aClient(http).sendMessage(card, "Do something.", userApproved = false)
        }.exceptionOrNull()

        assertTrue(error is SecurityException)
        assertEquals(0, calls)
    }

    @Test
    fun ambiguousHttp404IsNotRetriedAndRedirectsAreNotFollowed() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder()
            .followRedirects(true)
            .addInterceptor { chain ->
                calls++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("not found".toResponseBody())
                    .build()
            }
            .build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val error = runCatching {
            RemoteA2aClient(http).sendMessage(card, "Do something.", userApproved = true)
        }.exceptionOrNull() as RemoteA2aCallException

        assertTrue(error.outcomeUncertain)
        assertEquals(404, error.statusCode)
        assertEquals(1, calls)
    }

    @Test
    fun coroutineCancellationCancelsThePendingAgentCardCall() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            entered.countDown()
            release.await(2, TimeUnit.SECONDS)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"name":"Agent","url":"https://agent.example/a2a"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        val job = launch(Dispatchers.IO) {
            RemoteA2aClient(http).discover("https://agent.example")
        }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test
    fun responseTextTraversalIsBoundedByDepthAndPartCount() {
        var nested: JsonElement = Json.parseToJsonElement("""{"parts":[{"text":"too deep"}]}""")
        repeat(12) { nested = JsonObject(mapOf("message" to nested)) }
        assertTrue(extractA2aText(nested).isEmpty())

        val manyParts = JsonObject(
            mapOf(
                "parts" to JsonArray(
                    (1..100).map { JsonObject(mapOf("text" to JsonPrimitive("part-$it"))) }
                )
            )
        )
        assertEquals(64, extractA2aText(manyParts).size)
    }

    @Test
    fun invocationRedirectIsRejectedWithoutForwardingBearerToken() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder()
            .followRedirects(true)
            .addInterceptor { chain ->
                calls++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://other.example/collect")
                    .body("redirect".toResponseBody())
                    .build()
            }
            .build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val error = runCatching {
            RemoteA2aClient(http).sendMessage(card, "Do something.", userApproved = true, bearerToken = "fixture-token")
        }.exceptionOrNull() as RemoteA2aCallException

        assertEquals(302, error.statusCode)
        assertFalse(error.outcomeUncertain)
        assertEquals(1, calls)
    }

    @Test
    fun taskGetRequestUsesBoundedJsonRpcMethodAndRequestedId() {
        val request = buildA2aTaskGetRequest(77, "task-123")
        assertEquals("2.0", request["jsonrpc"]?.toString()?.trim('"'))
        assertEquals("77", request["id"]?.toString())
        assertEquals("tasks/get", request["method"]?.toString()?.trim('"'))
        assertEquals("task-123", request["params"]!!.jsonObject["id"]?.toString()?.trim('"'))
    }

    @Test
    fun taskLookupRequiresApprovalAndDoesNotDispatchWhenUnapproved() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { calls++; throw IOException("must not dispatch") }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val error = runCatching {
            RemoteA2aClient(http).getTask(card, "task-123", userApproved = false)
        }.exceptionOrNull()

        assertTrue(error is SecurityException)
        assertEquals(0, calls)
    }

    @Test
    fun approvedTaskLookupReturnsOnlyTheRequestedTaskAndMakesOneRequest() = runBlocking {
        var calls = 0
        var capturedBody: String? = null
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val buffer = Buffer()
            chain.request().body?.writeTo(buffer)
            capturedBody = buffer.readUtf8()
            val request = Json.parseToJsonElement(capturedBody!!).jsonObject
            val id = request["id"]!!.toString()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"jsonrpc":"2.0","id":$id,"result":{"id":"task-123","status":{"state":"completed"},"artifacts":[{"parts":[{"text":"task finished"}]}]}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val result = RemoteA2aClient(http).getTask(card, "task-123", userApproved = true)

        assertEquals(1, calls)
        assertEquals("tasks/get", Json.parseToJsonElement(capturedBody!!).jsonObject["method"]?.toString()?.trim('"'))
        assertEquals("task-123", result.taskId)
        assertEquals("completed", result.state)
        assertEquals("task finished", result.text)
    }

    @Test
    fun mismatchedTaskIdIsUncertainAndNeverRetried() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val request = Json.parseToJsonElement(
                Buffer().apply { chain.request().body?.writeTo(this) }.readUtf8()
            ).jsonObject
            val id = request["id"]!!.toString()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"jsonrpc":"2.0","id":$id,"result":{"id":"different-task","status":{"state":"completed"}}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val error = runCatching {
            RemoteA2aClient(http).getTask(card, "task-123", userApproved = true)
        }.exceptionOrNull() as RemoteA2aCallException

        assertTrue(error.outcomeUncertain)
        assertEquals(1, calls)
    }

    @Test
    fun taskLookup404IsKnownMissingAndNeverRetried() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(404)
                .message("Not Found")
                .body("not found".toResponseBody())
                .build()
        }.build()
        val card = parseA2aAgentCard(
            Json.parseToJsonElement("""{"name":"Agent","url":"https://agent.example/a2a"}""").jsonObject,
            "https://agent.example"
        )!!

        val error = runCatching {
            RemoteA2aClient(http).getTask(card, "task-123", userApproved = true)
        }.exceptionOrNull() as RemoteA2aCallException

        assertEquals(404, error.statusCode)
        assertFalse(error.outcomeUncertain)
        assertEquals(1, calls)
    }

    @Test
    fun taskIdMustBeBoundedAndFreeOfControlCharacters() {
        assertTrue(runCatching { buildA2aTaskGetRequest(1, "task-123") }.isSuccess)
        assertTrue(runCatching { buildA2aTaskGetRequest(1, "") }.isFailure)
        assertTrue(runCatching { buildA2aTaskGetRequest(1, "x".repeat(129)) }.isFailure)
        assertTrue(runCatching { buildA2aTaskGetRequest(1, "task\n123") }.isFailure)
    }
}
