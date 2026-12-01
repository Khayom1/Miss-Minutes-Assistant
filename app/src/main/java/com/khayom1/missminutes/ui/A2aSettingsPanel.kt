package com.khayom1.missminutes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.khayom1.missminutes.a2a.A2aAgentConfig
import com.khayom1.missminutes.a2a.A2aAgentHealth
import com.khayom1.missminutes.a2a.A2aStoredTask

@Composable
internal fun A2aSettingsPanel(
    language: AppLanguage,
    agents: List<A2aAgentConfig>,
    health: List<A2aAgentHealth>,
    tasks: List<A2aStoredTask> = emptyList(),
    storageError: Boolean,
    onAddAgent: (String, String) -> Boolean,
    onToggleAgent: (String, Boolean) -> Unit,
    onRemoveAgent: (String) -> Unit,
    onRefresh: () -> Unit
) {
    val tajik = language == AppLanguage.Tajik
    val russian = language == AppLanguage.Russian
    var name by rememberSaveable { mutableStateOf("") }
    var endpoint by rememberSaveable { mutableStateOf("") }
    var addError by rememberSaveable { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                tajik -> "A2A — агентҳои дурдаст"
                russian -> "A2A — удалённые агенты"
                else -> "A2A — remote agents"
            },
            fontWeight = FontWeight.SemiBold
        )
        Text(
            when {
                tajik -> "Агентҳои A2A-ро илова кунед. Miss Minutes танҳо баъди кашфи корти агент метавонад ба он паём фиристад; ҳар фиристодан тасдиқи шуморо талаб мекунад. Танҳо HTTPS ё HTTP-и маҳаллӣ. Дар ин версия агентҳои бе аутентификатсия дастгирӣ мешаванд."
                russian -> "Добавьте A2A-агентов. Miss Minutes сможет отправить сообщение только после обнаружения карточки агента; каждая отправка требует подтверждения. Только HTTPS или локальный HTTP. В этой версии поддерживаются агенты без аутентификации."
                else -> "Add A2A agents. Miss Minutes can send a message only after discovering the agent card; every invocation requires your approval. HTTPS or loopback HTTP only. This build supports unauthenticated agents."
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        if (storageError) {
            Text(
                when {
                    tajik -> "Маълумоти захирашудаи A2A хонда намешавад. Барои пешгирии гумшавии маълумот тағйирот баста шудааст."
                    russian -> "Сохранённые данные A2A не читаются. Изменения заблокированы, чтобы не перезаписать данные."
                    else -> "Saved A2A metadata is unreadable. Changes are disabled to avoid overwriting the stored data."
                },
                modifier = Modifier.testTag("a2a_storage_error"),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(48); addError = null },
            modifier = Modifier.fillMaxWidth().testTag("a2a_agent_name"),
            label = { Text(if (tajik) "Номи агент" else if (russian) "Имя агента" else "Agent name") },
            singleLine = true
        )
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it.take(2048); addError = null },
            modifier = Modifier.fillMaxWidth().testTag("a2a_agent_endpoint"),
            label = { Text(if (tajik) "Суроғаи A2A" else if (russian) "Адрес A2A" else "A2A endpoint URL") },
            placeholder = { Text("https://agent.example/a2a") },
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (onAddAgent(name, endpoint)) {
                        name = ""
                        endpoint = ""
                        addError = null
                    } else {
                        addError = when {
                            tajik -> "Агент илова нашуд. URL ва номро санҷед; ҳадди аксар 4 агент."
                            russian -> "Не удалось добавить агента. Проверьте URL и имя; максимум 4 агента."
                            else -> "Could not add agent. Check the name and URL; up to 4 agents are supported."
                        }
                    }
                },
                enabled = !storageError && name.isNotBlank() && endpoint.isNotBlank(),
                modifier = Modifier.testTag("a2a_agent_add")
            ) {
                Text(if (tajik) "Илова кардан" else if (russian) "Добавить" else "Add agent")
            }
            TextButton(onClick = onRefresh, modifier = Modifier.testTag("a2a_agent_refresh")) {
                Text(if (tajik) "Навсозӣ" else if (russian) "Обновить" else "Refresh")
            }
        }
        if (addError != null) {
            Text(addError.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (agents.isEmpty() && !storageError) {
            Text(
                if (tajik) "Ҳоло агент илова нашудааст."
                else if (russian) "Пока нет добавленных агентов."
                else "No A2A agents added yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (tasks.isNotEmpty()) {
            Text(
                when {
                    tajik -> "Вазифаҳои охирини дурдаст"
                    russian -> "Последние удалённые задачи"
                    else -> "Recent remote tasks"
                },
                fontWeight = FontWeight.SemiBold
            )
            tasks.takeLast(12).asReversed().forEach { task ->
                Card(modifier = Modifier.fillMaxWidth().testTag("a2a_task_" + task.taskId)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(task.agentName, fontWeight = FontWeight.Medium)
                        Text((if (tajik) "ID: " else "Task ID: ") + task.taskId, style = MaterialTheme.typography.bodySmall)
                        Text((if (tajik) "Ҳолат: " else "State: ") + task.state, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        agents.forEach { agent ->
            val state = health.firstOrNull { it.agentId == agent.id }
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(agent.name, fontWeight = FontWeight.Medium)
                        Text(
                            agent.endpointUrl,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            when {
                                !agent.enabled -> if (tajik) "Хомӯш" else if (russian) "Выключен" else "Disabled"
                                state?.connected == true -> {
                                    val count = state.skillCount
                                    if (tajik) "Пайваст · " + count + " малака"
                                    else if (russian) "Подключён · " + count + " навыков"
                                    else "Connected · " + count + " skills"
                                }
                                state != null -> when (state.status) {
                                    "Retry delayed" -> when {
                                        tajik -> "Кӯшиши навбатӣ баъдтар"
                                        russian -> "Повторная проверка позже"
                                        else -> "Retry delayed"
                                    }
                                    "Checking" -> when {
                                        tajik -> "Санҷиш идома дорад"
                                        russian -> "Проверка выполняется"
                                        else -> "Checking"
                                    }
                                    else -> if (tajik) "Пайваст нашуд" else if (russian) "Нет соединения" else "Connection failed"
                                }
                                else -> if (tajik) "Санҷида нашудааст" else if (russian) "Не проверен" else "Not checked"
                            },
                            color = if (state?.connected == true) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(
                            onClick = { onRemoveAgent(agent.id) },
                            enabled = !storageError,
                            modifier = Modifier.testTag("a2a_remove_" + agent.id)
                        ) {
                            Text(if (tajik) "Нест кардан" else if (russian) "Удалить" else "Remove")
                        }
                    }
                    Switch(
                        checked = agent.enabled,
                        onCheckedChange = { onToggleAgent(agent.id, it) },
                        enabled = !storageError,
                        modifier = Modifier.testTag("a2a_enabled_" + agent.id)
                    )
                }
            }
        }
    }
}
