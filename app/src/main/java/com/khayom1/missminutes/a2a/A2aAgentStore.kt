package com.khayom1.missminutes.a2a

import android.content.Context
import com.khayom1.missminutes.ai.sanitizeApprovalDisplayText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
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
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile
    private var readFailed = false

    @Synchronized
    fun load(): List<A2aAgentConfig> {
        val raw = runCatching { preferences.getString(KEY_AGENTS, null) }.getOrElse {
            readFailed = true
            return emptyList()
        } ?: return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray.mapNotNull { item ->
                val value = item.jsonObject
                val id = value["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = value["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val endpoint = value["endpoint"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val enabled = value["enabled"]?.jsonPrimitive?.booleanOrNull ?: false
                val safeName = sanitizeApprovalDisplayText(name, MAX_NAME_CHARS)
                val normalized = normalizeA2aEndpoint(endpoint)
                if (!id.matches(ID_PATTERN) || safeName.isBlank() || normalized == null) {
                    null
                } else {
                    A2aAgentConfig(id, safeName, normalized, enabled)
                }
            }.take(MAX_AGENTS)
        }.getOrElse {
            readFailed = true
            emptyList()
        }
    }

    @Synchronized
    fun add(name: String, endpoint: String): Boolean {
        if (readFailed) return false
        val safeName = sanitizeApprovalDisplayText(name, MAX_NAME_CHARS)
        val safeEndpoint = normalizeA2aEndpoint(endpoint) ?: return false
        if (safeName.isBlank()) return false
        val current = load()
        if (current.size >= MAX_AGENTS ||
            current.any { it.name.equals(safeName, ignoreCase = true) || it.endpointUrl == safeEndpoint }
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
        if (readFailed || !agentId.matches(ID_PATTERN)) return false
        val current = load()
        if (current.none { it.id == agentId }) return false
        return persist(current.map { if (it.id == agentId) it.copy(enabled = enabled) else it })
    }

    @Synchronized
    fun remove(agentId: String): Boolean {
        if (readFailed || !agentId.matches(ID_PATTERN)) return false
        val current = load()
        val updated = current.filterNot { it.id == agentId }
        return updated.size != current.size && persist(updated)
    }

    private fun persist(agents: List<A2aAgentConfig>): Boolean {
        if (readFailed) return false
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
        return preferences.edit().putString(KEY_AGENTS, payload.toString()).commit()
    }

    private companion object {
        const val KEY_AGENTS = "agents_v1"
        const val MAX_AGENTS = 4
        const val MAX_NAME_CHARS = 48
        val ID_PATTERN = Regex("^[a-f0-9]{12}$")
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

    fun agents(): List<A2aAgentConfig> = store.load()

    fun addAgent(name: String, endpoint: String): Boolean = store.add(name, endpoint)

    fun setAgentEnabled(agentId: String, enabled: Boolean): Boolean {
        val changed = store.setEnabled(agentId, enabled)
        if (changed && !enabled) discoveredCards = discoveredCards - agentId
        return changed
    }

    fun removeAgent(agentId: String): Boolean {
        val removed = store.remove(agentId)
        if (removed) discoveredCards = discoveredCards - agentId
        return removed
    }

    suspend fun discover(): RemoteA2aDiscovery {
        val configured = store.load()
        val outcomes = supervisorScope {
            configured.map { agent ->
                async {
                    if (!agent.enabled) {
                        agent to null
                    } else {
                        try {
                            agent to client.discover(agent.endpointUrl)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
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
        return client.sendMessage(card, message, userApproved)
    }
}
