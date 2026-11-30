package com.khayom1.missminutes.a2a

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class A2aStoredTask(
    val agentId: String,
    val agentName: String,
    val taskId: String,
    val state: String,
    val updatedAtEpochMillis: Long
)

/** Stores bounded task identifiers/status metadata only; remote response text is never persisted. */
class AndroidA2aTaskStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("remote_a2a_tasks_v1", Context.MODE_PRIVATE)
    private val json = Json {}

    @Volatile var hasStorageError: Boolean = false
        private set

    @Synchronized fun load(): List<A2aStoredTask> = readTasks() ?: emptyList()

    @Synchronized
    fun record(agentId: String, agentName: String, taskId: String, state: String?): Boolean {
        if (!agentId.matches(AGENT_ID) || agentName.isBlank() || agentName.length > 48 ||
            taskId.isBlank() || taskId.length > 128 || taskId.any { Character.isISOControl(it) }
        ) return false
        val safeState = state.orEmpty().take(48).filterNot { Character.isISOControl(it) }.ifBlank { "unknown" }
        val current = readTasks() ?: return false
        val next = current.filterNot { it.agentId == agentId && it.taskId == taskId } +
            A2aStoredTask(agentId, agentName.take(48), taskId, safeState, System.currentTimeMillis())
        return persist(next.takeLast(MAX_TASKS))
    }

    @Synchronized
    fun removeForAgent(agentId: String): Boolean {
        if (!agentId.matches(AGENT_ID)) return false
        val current = readTasks() ?: return false
        return persist(current.filterNot { it.agentId == agentId })
    }

    private fun readTasks(): List<A2aStoredTask>? {
        val raw = try { preferences.getString(KEY_TASKS, null) } catch (_: Exception) {
            hasStorageError = true
            return null
        }
        if (raw == null) { hasStorageError = false; return emptyList() }
        return try {
            val entries = json.parseToJsonElement(raw) as? JsonArray
                ?: throw IllegalArgumentException("Task metadata root must be an array.")
            if (entries.size > MAX_TASKS) throw IllegalArgumentException("Task metadata exceeds its limit.")
            val tasks = entries.map { item ->
                val value = item as? JsonObject ?: throw IllegalArgumentException("Task record must be an object.")
                if (value.keys != REQUIRED_FIELDS) throw IllegalArgumentException("Task record has unsupported fields.")
                fun string(key: String): String = (value[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: throw IllegalArgumentException("Task metadata field is invalid.")
                val agentId = string("agent_id")
                val agentName = string("agent_name")
                val taskId = string("task_id")
                val state = string("state")
                val updated = (value["updated_at"] as? JsonPrimitive)?.longOrNull
                    ?: throw IllegalArgumentException("Task timestamp is invalid.")
                if (!agentId.matches(AGENT_ID) || agentName.isBlank() || agentName.length > 48 ||
                    taskId.isBlank() || taskId.length > 128 || taskId.any { Character.isISOControl(it) } ||
                    state.isBlank() || state.length > 48 || updated <= 0
                ) throw IllegalArgumentException("Task metadata failed validation.")
                A2aStoredTask(agentId, agentName, taskId, state, updated)
            }
            if (tasks.map { it.agentId to it.taskId }.distinct().size != tasks.size) {
                throw IllegalArgumentException("Task metadata contains duplicate task identifiers.")
            }
            hasStorageError = false
            tasks
        } catch (_: Exception) {
            hasStorageError = true
            null
        }
    }

    private fun persist(tasks: List<A2aStoredTask>): Boolean {
        val payload = buildJsonArray {
            tasks.forEach { task -> add(buildJsonObject {
                put("agent_id", task.agentId)
                put("agent_name", task.agentName)
                put("task_id", task.taskId)
                put("state", task.state)
                put("updated_at", task.updatedAtEpochMillis)
            }) }
        }
        val saved = preferences.edit().putString(KEY_TASKS, payload.toString()).commit()
        hasStorageError = !saved
        return saved
    }

    private companion object {
        const val KEY_TASKS = "tasks_v1"
        const val MAX_TASKS = 32
        val AGENT_ID = Regex("^[a-f0-9]{12}$")
        val REQUIRED_FIELDS = setOf("agent_id", "agent_name", "task_id", "state", "updated_at")
    }
}
