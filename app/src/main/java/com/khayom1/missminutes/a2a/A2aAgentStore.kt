package com.khayom1.missminutes.a2a

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

data class A2aAgentConfig(
    val id: String,
    val name: String,
    val endpointUrl: String,
    val enabled: Boolean = true
)

data class A2aAgentHealth(
    val agentId: String,
    val status: String,
    val connected: Boolean,
    val skillCount: Int = 0
)

data class RemoteA2aDiscovery(val agents: List<A2aAgentHealth>)

/** Stores only user-entered endpoint metadata. No A2A bearer token is persisted. */
class AndroidA2aAgentStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "remote_a2a_agents",
        Context.MODE_PRIVATE
    )
    private val json = Json {}

    @Volatile
    var hasStorageError: Boolean = false
        private set

    @Synchronized
    fun load(): List<A2aAgentConfig> = readAgents() ?: emptyList()

    @Synchronized
    fun add(name: String, endpoint: String): Boolean {
        val safeName = sanitizeAgentName(name)
        val safeEndpoint = normalizeA2aEndpoint(endpoint) ?: return false
        if (safeName.isBlank()) return false
        val current = readAgents() ?: return false
        if (current.size >= MAX_AGENTS ||
            current.any {
                it.name.equals(safeName, ignoreCase = true) || it.endpointUrl == safeEndpoint
            }
        ) return false
        val updated = current + A2aAgentConfig(
            id = UUID.randomUUID().toString().replace("-", "").take(12),
            name = safeName,
            endpointUrl = safeEndpoint
        )
        return persist(updated)
    }

    @Synchronized
    fun setEnabled(agentId: String, enabled: Boolean): Boolean {
        if (!agentId.matches(ID_PATTERN)) return false
        val current = readAgents() ?: return false
        if (current.none { it.id == agentId }) return false
        return persist(current.map { if (it.id == agentId) it.copy(enabled = enabled) else it })
    }

    @Synchronized
    fun remove(agentId: String): Boolean {
        if (!agentId.matches(ID_PATTERN)) return false
        val current = readAgents() ?: return false
        val updated = current.filterNot { it.id == agentId }
        return updated.size != current.size && persist(updated)
    }

    /**
     * Returns null for unreadable or structurally invalid persisted state. Callers
     * must not interpret that as an empty writable store: all mutations fail closed.
     */
    private fun readAgents(): List<A2aAgentConfig>? {
        val raw = try {
            preferences.getString(KEY_AGENTS, null)
        } catch (_: Exception) {
            hasStorageError = true
            return null
        }
        if (raw == null) {
            hasStorageError = false
            return emptyList()
        }

        return try {
            val entries = json.parseToJsonElement(raw) as? JsonArray
                ?: throw IllegalArgumentException("A2A metadata root must be an array.")
            if (entries.size > MAX_AGENTS) {
                throw IllegalArgumentException("A2A metadata exceeds the configured agent limit.")
            }
            val agents = entries.map { item ->
                val value = item as? JsonObject
                    ?: throw IllegalArgumentException("A2A metadata entry must be an object.")
                if (value.keys != REQUIRED_FIELDS) {
                    throw IllegalArgumentException("A2A metadata entry has missing or unsupported fields.")
                }
                val id = requiredString(value, "id")
                val storedName = requiredString(value, "name")
                val endpoint = requiredString(value, "endpoint")
                val enabled = (value["enabled"] as? JsonPrimitive)?.booleanOrNull
                    ?: throw IllegalArgumentException("A2A enabled flag must be a boolean.")
                val safeName = sanitizeAgentName(storedName)
                val normalizedEndpoint = normalizeA2aEndpoint(endpoint)
                    ?: throw IllegalArgumentException("A2A endpoint metadata is invalid.")
                if (!id.matches(ID_PATTERN) || safeName.isBlank()) {
                    throw IllegalArgumentException("A2A identity metadata is invalid.")
                }
                A2aAgentConfig(id, safeName, normalizedEndpoint, enabled)
            }
            if (agents.map { it.id }.distinct().size != agents.size ||
                agents.map { it.name.lowercase(Locale.ROOT) }.distinct().size != agents.size ||
                agents.map { it.endpointUrl }.distinct().size != agents.size
            ) {
                throw IllegalArgumentException("A2A metadata contains duplicate identities or endpoints.")
            }
            hasStorageError = false
            agents
        } catch (_: Exception) {
            hasStorageError = true
            null
        }
    }

    private fun requiredString(value: JsonObject, key: String): String =
        (value[key] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            ?: throw IllegalArgumentException("A2A metadata field is invalid.")

    /** Removes control and Unicode format characters (including bidi overrides) before display/storage. */
    private fun sanitizeAgentName(raw: String): String {
        val normalized = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC)
        val safe = buildString {
            var offset = 0
            while (offset < normalized.length) {
                val codePoint = normalized.codePointAt(offset)
                val type = Character.getType(codePoint)
                if (!Character.isISOControl(codePoint) && type != Character.FORMAT.toInt()) {
                    appendCodePoint(codePoint)
                }
                offset += Character.charCount(codePoint)
            }
        }
        val count = safe.codePointCount(0, safe.length)
        return safe.substring(0, safe.offsetByCodePoints(0, minOf(count, MAX_NAME_CHARS)))
    }

    private fun persist(agents: List<A2aAgentConfig>): Boolean {
        val payload = buildJsonArray {
            agents.forEach { agent ->
                add(buildJsonObject {
                    put("id", agent.id)
                    put("name", agent.name)
                    put("endpoint", agent.endpointUrl)
                    put("enabled", agent.enabled)
                })
            }
        }
        val saved = preferences.edit().putString(KEY_AGENTS, payload.toString()).commit()
        hasStorageError = !saved
        return saved
    }

    private companion object {
        const val KEY_AGENTS = "agents_v1"
        const val MAX_AGENTS = 4
        const val MAX_NAME_CHARS = 48
        val ID_PATTERN = Regex("^[a-f0-9]{12}$")
        val REQUIRED_FIELDS = setOf("id", "name", "endpoint", "enabled")
    }
}

/**
 * A bounded A2A directory around the protocol client. Discovery is parallel but
 * capped to four configured agents; only successfully discovered agents enter
 * the shared AI tool catalog. Remote results remain untrusted data.
 */
class RemoteA2aManager(
    context: Context,
    private val store: AndroidA2aAgentStore = AndroidA2aAgentStore(context),
    private val client: RemoteA2aClient = RemoteA2aClient()
) {
    @Volatile
    private var discoveredCards: Map<String, A2aAgentCard> = emptyMap()
    private val discoveryCooldown = A2aDiscoveryCooldown()
    private val taskStore = AndroidA2aTaskStore(context)

    fun agents(): List<A2aAgentConfig> = store.load()

    fun tasks(): List<A2aStoredTask> = taskStore.load()

    fun hasTaskStorageError(): Boolean = taskStore.hasStorageError

    fun hasStorageError(): Boolean = store.hasStorageError

    fun addAgent(name: String, endpoint: String): Boolean = store.add(name, endpoint)

    fun setAgentEnabled(agentId: String, enabled: Boolean): Boolean {
        val changed = store.setEnabled(agentId, enabled)
        if (changed) {
            discoveryCooldown.clear(agentId)
            if (!enabled) discoveredCards = discoveredCards - agentId
        }
        return changed
    }

    fun removeAgent(agentId: String): Boolean {
        val removed = store.remove(agentId)
        if (removed) {
            discoveryCooldown.clear(agentId)
            discoveredCards = discoveredCards - agentId
            taskStore.removeForAgent(agentId)
        }
        return removed
    }

    suspend fun discover(): RemoteA2aDiscovery {
        val configured = store.load()
        val outcomes = supervisorScope {
            configured.map { agent ->
                async {
                    if (!agent.enabled) {
                        agent to null
                    } else if (!discoveryCooldown.tryStart(agent.id)) {
                        agent to null
                    } else {
                        try {
                            val card = client.discover(agent.endpointUrl)
                            discoveryCooldown.recordSuccess(agent.id)
                            agent to card
                        } catch (error: CancellationException) {
                            discoveryCooldown.release(agent.id)
                            throw error
                        } catch (_: Exception) {
                            discoveryCooldown.recordFailure(agent.id)
                            agent to null
                        }
                    }
                }
            }.awaitAll()
        }
        discoveredCards = outcomes.mapNotNull { (agent, card) ->
            card?.let { agent.id to it }
        }.toMap()
        return RemoteA2aDiscovery(
            configured.map { agent ->
                val card = discoveredCards[agent.id]
                A2aAgentHealth(
                    agentId = agent.id,
                    status = when {
                        !agent.enabled -> "Disabled"
                        card != null -> "Connected"
                        discoveryCooldown.isCoolingDown(agent.id) -> "Retry delayed"
                        discoveryCooldown.isInFlight(agent.id) -> "Checking"
                        else -> "Connection failed"
                    },
                    connected = card != null,
                    skillCount = card?.skills?.size ?: 0
                )
            }
        )
    }

    suspend fun sendMessage(
        agentName: String,
        message: String,
        userApproved: Boolean
    ): A2aInvocationResult {
        val agent = store.load().firstOrNull { it.enabled && it.name == agentName }
            ?: throw SecurityException("The configured A2A agent is no longer available.")
        val card = discoveredCards[agent.id]
            ?: throw IOException("The A2A agent must be rediscovered before invocation.")
        val result = client.sendMessage(card, message, userApproved)
        result.taskId?.let { taskStore.record(agent.id, agent.name, it, result.state) }
        return result
    }

    suspend fun getTask(
        agentName: String,
        taskId: String,
        userApproved: Boolean
    ): A2aInvocationResult {
        val agent = store.load().firstOrNull { it.enabled && it.name == agentName }
            ?: throw SecurityException("The configured A2A agent is no longer available.")
        val card = discoveredCards[agent.id]
            ?: throw IOException("The A2A agent must be rediscovered before task lookup.")
        val result = client.getTask(card, taskId, userApproved)
        result.taskId?.let { taskStore.record(agent.id, agent.name, it, result.state) }
        return result
    }
}
