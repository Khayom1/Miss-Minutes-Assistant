package com.khayom1.missminutes.a2a

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class A2aAgentSkill(
    val id: String,
    val name: String,
    val description: String
)

data class A2aAgentCard(
    val name: String,
    val description: String,
    val version: String,
    val endpointUrl: String,
    val discoveredFrom: String,
    val skills: List<A2aAgentSkill>,
    val protocolVersion: String = "0.3"
)

data class A2aInvocationResult(
    val taskId: String?,
    val state: String?,
    val text: String
)

class RemoteA2aCallException(
    val statusCode: Int?,
    val outcomeUncertain: Boolean,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * Bounded A2A JSON-RPC transport seam. It discovers an Agent Card and can send
 * one explicitly approved message; it is not a second agent runtime and never
 * retries an invocation or executes returned content.
 */
class RemoteA2aClient(
    http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {
    private val http = http.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val requestIds = AtomicLong(1)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun discover(endpoint: String, bearerToken: String? = null): A2aAgentCard =
        withContext(Dispatchers.IO) {
            val normalized = normalizeA2aEndpoint(endpoint)
                ?: throw IllegalArgumentException("A2A endpoint must use HTTPS or loopback HTTP.")
            val request = Request.Builder()
                .url(buildA2aAgentCardUrl(normalized))
                .header("Accept", "application/json")
                .apply { applyBearerToken(bearerToken) }
                .get()
                .build()
            execute(request).use { response ->
                if (!response.isSuccessful) {
                    throw IOException("A2A Agent Card request failed with HTTP ${response.code}.")
                }
                val raw = readBoundedBody(response, MAX_CARD_BYTES).toString(Charsets.UTF_8)
                val payload = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                    ?: throw IOException("A2A Agent Card is not a JSON object.")
                parseA2aAgentCard(payload, normalized)
                    ?: throw IOException("A2A Agent Card is invalid or points outside the configured origin.")
            }
        }

    /**
     * Sends one user-approved message. Network errors and ambiguous HTTP responses
     * are returned as uncertain; callers must inspect remote state instead of retrying.
     */
    suspend fun sendMessage(
        card: A2aAgentCard,
        message: String,
        userApproved: Boolean,
        bearerToken: String? = null
    ): A2aInvocationResult = withContext(Dispatchers.IO) {
        requireA2aApproval(userApproved)
        require(message.isNotBlank() && message.length <= MAX_MESSAGE_CHARS) {
            "A2A message is empty or exceeds the allowed size."
        }
        val configured = normalizeA2aEndpoint(card.discoveredFrom)
            ?: throw SecurityException("A2A discovery origin is invalid.")
        val target = normalizeA2aEndpoint(card.endpointUrl)
            ?: throw SecurityException("A2A agent endpoint is invalid.")
        if (!sameA2aOrigin(configured, target)) {
            throw SecurityException("A2A invocation endpoint differs from the discovered origin.")
        }

        val id = requestIds.getAndIncrement()
        val body = buildA2aMessageRequest(id, message, card.protocolVersion).toString()
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(target)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("A2A-Version", card.protocolVersion)
            .apply { applyBearerToken(bearerToken) }
            .post(body)
            .build()

        val response = try {
            execute(request)
        } catch (error: IOException) {
            throw RemoteA2aCallException(
                statusCode = null,
                outcomeUncertain = true,
                message = "A2A invocation ended without a trustworthy response. The task may have started; it was not retried.",
                cause = error
            )
        }
        response.use {
            if (!it.isSuccessful) {
                val uncertain = isA2aInvocationOutcomeUncertain(it.code)
                throw RemoteA2aCallException(
                    statusCode = it.code,
                    outcomeUncertain = uncertain,
                    message = if (uncertain) {
                        "A2A server returned HTTP ${it.code}; task outcome is uncertain and no retry was attempted."
                    } else {
                        "A2A server rejected the request with HTTP ${it.code}; no retry was attempted."
                    }
                )
            }
            val raw = try {
                readBoundedBody(it, MAX_RESULT_BYTES).toString(Charsets.UTF_8)
            } catch (error: Exception) {
                throw RemoteA2aCallException(
                    statusCode = it.code,
                    outcomeUncertain = true,
                    message = "A2A response could not be read safely. The task may have started; it was not retried.",
                    cause = error
                )
            }
            val payload = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: throw RemoteA2aCallException(
                    it.code, true,
                    "A2A returned an invalid response. The task may have started; it was not retried."
                )
            if (!isValidA2aJsonRpcResponse(payload, id)) {
                throw RemoteA2aCallException(
                    it.code, true,
                    "A2A response ID or protocol version did not match. The task may have started; it was not retried."
                )
            }
            if (payload["error"] != null) {
                throw RemoteA2aCallException(
                    it.code, false,
                    "A2A server returned a JSON-RPC error; no automatic retry was attempted."
                )
            }
            val result = payload["result"] as? JsonObject
                ?: throw RemoteA2aCallException(
                    it.code, true,
                    "A2A response contained no result. The task may have started; it was not retried."
                )
            val task = result["task"] as? JsonObject ?: result
            val status = task["status"] as? JsonObject
            val text = (extractA2aText(result) + extractA2aText(task))
                .distinct()
                .joinToString("\n")
                .take(MAX_RESULT_CHARS)
                .ifBlank { "Remote agent returned no text content." }
            A2aInvocationResult(
                taskId = stringValue(task["id"]) ?: stringValue(result["id"]),
                state = stringValue(status?.get("state")),
                text = text
            )
        }
    }

    /**
     * Reads one previously returned task ID. This is a single bounded JSON-RPC request;
     * no polling loop or automatic retry is performed by the transport.
     */
    suspend fun getTask(
        card: A2aAgentCard,
        taskId: String,
        userApproved: Boolean,
        bearerToken: String? = null
    ): A2aInvocationResult = withContext(Dispatchers.IO) {
        requireA2aApproval(userApproved)
        require(
            taskId.isNotBlank() && taskId.length <= MAX_A2A_TASK_ID_CHARS &&
                taskId.none { Character.isISOControl(it) }
        ) { "A2A task ID is invalid or exceeds the allowed size." }

        val configured = normalizeA2aEndpoint(card.discoveredFrom)
            ?: throw SecurityException("A2A discovery origin is invalid.")
        val target = normalizeA2aEndpoint(card.endpointUrl)
            ?: throw SecurityException("A2A agent endpoint is invalid.")
        if (!sameA2aOrigin(configured, target)) {
            throw SecurityException("A2A task endpoint differs from the discovered origin.")
        }

        val id = requestIds.getAndIncrement()
        val body = buildA2aTaskGetRequest(id, taskId, card.protocolVersion).toString()
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(target)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("A2A-Version", card.protocolVersion)
            .apply { applyBearerToken(bearerToken) }
            .post(body)
            .build()

        val response = try {
            execute(request)
        } catch (error: IOException) {
            throw RemoteA2aCallException(
                statusCode = null,
                outcomeUncertain = true,
                message = "A2A task status could not be retrieved. No retry was attempted.",
                cause = error
            )
        }
        response.use {
            if (!it.isSuccessful) {
                val uncertain = it.code == 408 || it.code == 425 || it.code == 429 || it.code >= 500
                throw RemoteA2aCallException(
                    statusCode = it.code,
                    outcomeUncertain = uncertain,
                    message = if (uncertain) {
                        "A2A task status request returned HTTP ${it.code}; no retry was attempted."
                    } else {
                        "A2A task status request was rejected with HTTP ${it.code}; no retry was attempted."
                    }
                )
            }
            val raw = try {
                readBoundedBody(it, MAX_RESULT_BYTES).toString(Charsets.UTF_8)
            } catch (error: Exception) {
                throw RemoteA2aCallException(
                    statusCode = it.code,
                    outcomeUncertain = true,
                    message = "A2A task status response could not be read safely. No retry was attempted.",
                    cause = error
                )
            }
            val payload = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: throw RemoteA2aCallException(
                    it.code, true,
                    "A2A task status response was not valid JSON. No retry was attempted."
                )
            if (!isValidA2aJsonRpcResponse(payload, id)) {
                throw RemoteA2aCallException(
                    it.code, true,
                    "A2A task status response ID or protocol version did not match. No retry was attempted."
                )
            }
            if (payload["error"] != null) {
                throw RemoteA2aCallException(
                    it.code, false,
                    "A2A server returned a task lookup error; no automatic retry was attempted."
                )
            }
            val result = payload["result"] as? JsonObject
                ?: throw RemoteA2aCallException(
                    it.code, true,
                    "A2A task status response contained no result. No retry was attempted."
                )
            val task = result["task"] as? JsonObject ?: result
            val returnedTaskId = stringValue(task["id"]) ?: stringValue(result["id"])
            if (returnedTaskId != taskId) {
                throw RemoteA2aCallException(
                    it.code, true,
                    "A2A task status response did not match the requested task ID. No retry was attempted."
                )
            }
            val status = task["status"] as? JsonObject
            val text = (extractA2aText(result) + extractA2aText(task))
                .distinct()
                .joinToString("\n")
                .take(MAX_RESULT_CHARS)
                .ifBlank { "Remote agent returned no task text content." }
            A2aInvocationResult(
                taskId = returnedTaskId,
                state = stringValue(status?.get("state")),
                text = text
            )
        }
    }

    private fun Request.Builder.applyBearerToken(token: String?): Request.Builder {
        if (token == null) return this
        val value = token.trim()
        require(value.length in 1..MAX_TOKEN_CHARS && value.none { it == '\r' || it == '\n' }) {
            "A2A bearer token is invalid."
        }
        return header("Authorization", "Bearer $value")
    }

    /** Cancelling the coroutine cancels the actual OkHttp call, not just a blocking wrapper. */
    private suspend fun execute(request: Request): Response = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    try {
                        continuation.resume(response)
                    } catch (_: IllegalStateException) {
                        response.close()
                    }
                } else {
                    response.close()
                }
            }
        })
    }

    private fun readBoundedBody(response: Response, maximumBytes: Int): ByteArray {
        val body = response.body ?: throw IOException("A2A response body is empty.")
        val source = body.source()
        source.request(maximumBytes + 1L)
        if (source.buffer.size > maximumBytes) throw IOException("A2A response exceeds its size limit.")
        return source.buffer.readByteArray()
    }

    private companion object {
        const val MAX_CARD_BYTES = 128 * 1024
        const val MAX_RESULT_BYTES = 128 * 1024
        const val MAX_MESSAGE_CHARS = 4_000
        const val MAX_RESULT_CHARS = 5_000
        const val MAX_TOKEN_CHARS = 2_048
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

internal fun normalizeA2aEndpoint(raw: String): String? = runCatching {
    require(raw.length in 1..2_048)
    val uri = URI(raw.trim())
    val scheme = uri.scheme?.lowercase()
    val host = uri.host?.lowercase() ?: throw IllegalArgumentException("A2A host is required.")
    require(uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null)
    require(uri.port in -1..65_535)
    when (scheme) {
        "https" -> Unit
        "http" -> require(host == "localhost" || host == "127.0.0.1") {
            "Plain HTTP is permitted only for loopback A2A servers."
        }
        else -> throw IllegalArgumentException("Only HTTPS or loopback HTTP is supported.")
    }
    URI(scheme, null, host, uri.port, uri.path, null, null).toASCIIString()
}.getOrNull()

internal fun buildA2aAgentCardUrl(endpoint: String): String {
    val uri = URI(normalizeA2aEndpoint(endpoint) ?: throw IllegalArgumentException("Invalid A2A endpoint."))
    val path = uri.path.orEmpty().trimEnd('/')
    val cardPath = if (path.endsWith("/.well-known/agent-card.json")) {
        path
    } else {
        "/.well-known/agent-card.json"
    }
    return URI(uri.scheme, null, uri.host, uri.port, cardPath, null, null).toASCIIString()
}

internal fun parseA2aAgentCard(payload: JsonObject, configuredEndpoint: String): A2aAgentCard? = runCatching {
    val configured = normalizeA2aEndpoint(configuredEndpoint) ?: return null
    val supportedInterfaces = payload["supportedInterfaces"] as? JsonArray
    if (supportedInterfaces != null && supportedInterfaces.size > MAX_CARD_INTERFACES) return null
    val interfaceObjects = supportedInterfaces?.mapNotNull { it as? JsonObject }.orEmpty()
    val jsonRpcInterfaces = interfaceObjects.filter {
        stringValue(it["protocolBinding"])?.equals("JSONRPC", ignoreCase = true) == true
    }
    val selectedInterface = jsonRpcInterfaces.firstOrNull {
        stringValue(it["protocolVersion"]) == "1.0"
    } ?: jsonRpcInterfaces.firstOrNull {
        stringValue(it["protocolVersion"]) == "0.3"
    }
    if (supportedInterfaces != null && supportedInterfaces.isNotEmpty() && selectedInterface == null) return null
    val protocolVersion = (
        stringValue(selectedInterface?.get("protocolVersion"))
            ?: stringValue(payload["protocolVersion"])
            ?: "0.3"
        ).take(40)
    if (protocolVersion !in SUPPORTED_A2A_PROTOCOL_VERSIONS) return null
    val rawEndpoint = stringValue(selectedInterface?.get("url")) ?: (
        if (supportedInterfaces == null || supportedInterfaces.isEmpty()) stringValue(payload["url"]) else null
    ) ?: return null
    val endpoint = normalizeA2aEndpoint(rawEndpoint) ?: return null
    if (!sameA2aOrigin(configured, endpoint)) return null

    val name = stringValue(payload["name"])?.takeIf { it.isNotBlank() && it.length <= 100 } ?: return null
    val description = stringValue(payload["description"]).orEmpty().take(512)
    val version = stringValue(payload["version"]).orEmpty().take(40).ifBlank { "unknown" }
    val skillsElement = payload["skills"]
    if (skillsElement != null && skillsElement !is JsonArray) return null
    val skillArray = skillsElement as? JsonArray ?: JsonArray(emptyList())
    if (skillArray.size > MAX_CARD_SKILLS) return null
    val skills = skillArray.mapNotNull { item ->
        val skill = item as? JsonObject ?: return@mapNotNull null
        val id = stringValue(skill["id"])?.takeIf { it.isNotBlank() && it.length <= 96 }
            ?: return@mapNotNull null
        val skillName = stringValue(skill["name"])?.take(100).orEmpty().ifBlank { id }
        val skillDescription = stringValue(skill["description"]).orEmpty().take(320)
        A2aAgentSkill(id, skillName, skillDescription)
    }
    A2aAgentCard(name, description, version, endpoint, configured, skills, protocolVersion)
}.getOrNull()

internal fun sameA2aOrigin(first: String, second: String): Boolean = runCatching {
    val left = URI(normalizeA2aEndpoint(first) ?: return false)
    val right = URI(normalizeA2aEndpoint(second) ?: return false)
    fun effectivePort(uri: URI): Int = if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
    left.scheme.equals(right.scheme, ignoreCase = true) &&
        left.host.equals(right.host, ignoreCase = true) &&
        effectivePort(left) == effectivePort(right)
}.getOrDefault(false)

internal fun buildA2aTaskGetRequest(
    id: Long,
    taskId: String,
    protocolVersion: String = "0.3"
): JsonObject {
    requireSupportedA2aProtocolVersion(protocolVersion)
    require(
        taskId.isNotBlank() && taskId.length <= MAX_A2A_TASK_ID_CHARS &&
            taskId.none { Character.isISOControl(it) }
    ) { "A2A task ID is invalid or exceeds the allowed size." }
    return buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", if (protocolVersion == "1.0") "GetTask" else "tasks/get")
        put("params", buildJsonObject { put("id", taskId) })
    }
}

internal fun buildA2aMessageRequest(
    id: Long,
    message: String,
    protocolVersion: String = "0.3"
): JsonObject {
    requireSupportedA2aProtocolVersion(protocolVersion)
    require(message.isNotBlank() && message.length <= 4_000)
    return buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", if (protocolVersion == "1.0") "SendMessage" else "message/send")
        put("params", buildJsonObject {
            put("message", buildJsonObject {
                put("messageId", UUID.randomUUID().toString())
                put("role", if (protocolVersion == "1.0") "ROLE_USER" else "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject {
                        if (protocolVersion == "0.3") put("kind", "text")
                        put("text", message)
                    })
                })
            })
        })
    }
}

internal fun requireSupportedA2aProtocolVersion(protocolVersion: String) {
    require(protocolVersion in SUPPORTED_A2A_PROTOCOL_VERSIONS) {
        "Unsupported A2A JSON-RPC protocol version."
    }
}

private val SUPPORTED_A2A_PROTOCOL_VERSIONS = setOf("0.3", "1.0")

internal fun isValidA2aJsonRpcResponse(payload: JsonObject, expectedId: Long): Boolean =
    runCatching {
        payload["jsonrpc"]?.let(::stringValue) == "2.0" &&
            (payload["id"] as? JsonPrimitive)?.longOrNull == expectedId &&
            (payload["result"] is JsonObject || payload["error"] is JsonObject)
    }.getOrDefault(false)

internal fun isA2aInvocationOutcomeUncertain(statusCode: Int?): Boolean =
    statusCode == null || statusCode == 404 || statusCode == 408 || statusCode == 425 ||
        statusCode == 429 || statusCode >= 500

internal fun requireA2aApproval(userApproved: Boolean) {
    if (!userApproved) throw SecurityException("Remote A2A invocation requires explicit user approval.")
}

private fun stringValue(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

internal fun extractA2aText(element: JsonElement?): List<String> {
    if (element == null) return emptyList()
    val pending = ArrayDeque<Pair<JsonElement, Int>>()
    pending.addLast(element to 0)
    var scheduled = 1
    val output = mutableListOf<String>()

    fun enqueue(child: JsonElement, depth: Int) {
        if (depth <= MAX_A2A_RESULT_DEPTH && scheduled < MAX_A2A_RESULT_NODES) {
            pending.addLast(child to depth)
            scheduled++
        }
    }

    while (pending.isNotEmpty() && output.size < MAX_A2A_RESULT_PARTS) {
        val (current, depth) = pending.removeFirst()
        when (current) {
            is JsonObject -> {
                (current["parts"] as? JsonArray).orEmpty().forEach { part ->
                    if (output.size >= MAX_A2A_RESULT_PARTS) return@forEach
                    val value = stringValue((part as? JsonObject)?.get("text"))
                        ?.takeIf { it.isNotBlank() }
                    if (value != null) output += value.take(MAX_A2A_TEXT_PART_CHARS)
                }
                if (depth < MAX_A2A_RESULT_DEPTH) {
                    listOf("message", "status", "artifacts").forEach { key ->
                        current[key]?.let { enqueue(it, depth + 1) }
                    }
                }
            }
            is JsonArray -> {
                if (depth < MAX_A2A_RESULT_DEPTH) {
                    for (child in current) {
                        if (scheduled >= MAX_A2A_RESULT_NODES) break
                        enqueue(child, depth + 1)
                    }
                }
            }
            else -> Unit
        }
    }
    return output
}

private const val MAX_A2A_TASK_ID_CHARS = 128
private const val MAX_CARD_INTERFACES = 8
private const val MAX_CARD_SKILLS = 32
private const val MAX_A2A_RESULT_NODES = 256
private const val MAX_A2A_RESULT_DEPTH = 8
private const val MAX_A2A_RESULT_PARTS = 64
private const val MAX_A2A_TEXT_PART_CHARS = 5_000
