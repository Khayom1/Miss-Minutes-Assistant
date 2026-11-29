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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.khayom1.missminutes.mcp.McpServerConfig
import com.khayom1.missminutes.mcp.McpServerHealth

@Composable
internal fun McpSettingsPanel(
    language: AppLanguage,
    servers: List<McpServerConfig>,
    health: List<McpServerHealth>,
    onAddServer: (String, String, String) -> Boolean,
    onToggleServer: (String, Boolean) -> Unit,
    onRemoveServer: (String) -> Unit,
    onRefresh: () -> Unit
) {
    val tajik = language == AppLanguage.Tajik
    val russian = language == AppLanguage.Russian
    var name by rememberSaveable { mutableStateOf("") }
    var endpoint by rememberSaveable { mutableStateOf("") }
    var bearerToken by remember { mutableStateOf("") }
    var addError by rememberSaveable { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                tajik -> "MCP — пайваст кардани абзорҳои AI"
                russian -> "MCP — подключение инструментов ИИ"
                else -> "MCP — connect AI tools"
            },
            fontWeight = FontWeight.SemiBold
        )
        Text(
            when {
                tajik -> "Серверҳои MCP-ро илова кунед, то Miss Minutes абзорҳои онҳоро дар гуфтугӯ истифода барад. Ҳар даъвати абзори дурдаст тасдиқи шуморо мепурсад. Танҳо HTTPS ё HTTP-и маҳаллӣ қабул мешавад."
                russian -> "Добавьте MCP-серверы, чтобы Miss Minutes мог использовать их инструменты в чате. Каждый удалённый вызов инструмента требует вашего подтверждения. Поддерживаются HTTPS и локальный HTTP."
                else -> "Add MCP servers so Miss Minutes can use their tools in chat. Every remote tool call requires your approval. HTTPS and loopback HTTP only."
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(48); addError = null },
            modifier = Modifier.fillMaxWidth().testTag("mcp_server_name"),
            label = { Text(if (tajik) "Номи сервер" else if (russian) "Имя сервера" else "Server name") },
            singleLine = true
        )
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it.take(2048); addError = null },
            modifier = Modifier.fillMaxWidth().testTag("mcp_server_endpoint"),
            label = { Text(if (tajik) "Суроғаи MCP" else if (russian) "Адрес MCP" else "MCP endpoint URL") },
            placeholder = { Text("https://example.com/mcp") },
            singleLine = true
        )
        OutlinedTextField(
            value = bearerToken,
            onValueChange = { bearerToken = it.take(2048); addError = null },
            modifier = Modifier.fillMaxWidth().testTag("mcp_server_token"),
            label = { Text(if (tajik) "Bearer token (ихтиёрӣ)" else if (russian) "Bearer token (необязательно)" else "Bearer token (optional)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val added = try {
                        onAddServer(name, endpoint, bearerToken)
                    } finally {
                        bearerToken = ""
                    }
                    if (added) {
                        name = ""
                        endpoint = ""
                        addError = null
                    } else {
                        addError = when {
                            tajik -> "Сервер илова нашуд. URL ё номи онро санҷед; ҳадди аксар 8 сервер аст."
                            russian -> "Не удалось добавить сервер. Проверьте URL и имя; максимум 8 серверов."
                            else -> "Could not add server. Check the name and URL; up to 8 servers are supported."
                        }
                    }
                },
                enabled = name.isNotBlank() && endpoint.isNotBlank(),
                modifier = Modifier.testTag("mcp_server_add")
            ) {
                Text(if (tajik) "Илова кардан" else if (russian) "Добавить" else "Add server")
            }
            TextButton(onClick = onRefresh, modifier = Modifier.testTag("mcp_server_refresh")) {
                Text(if (tajik) "Навсозӣ" else if (russian) "Обновить" else "Refresh")
            }
        }
        if (addError != null) {
            Text(addError.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (servers.isEmpty()) {
            Text(
                if (tajik) "Ҳоло ягон сервер пайваст нашудааст."
                else if (russian) "Пока нет подключённых серверов."
                else "No MCP servers added yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        servers.forEach { server ->
            val state = health.firstOrNull { it.serverId == server.id }
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(server.name, fontWeight = FontWeight.Medium)
                        Text(
                            server.endpointUrl,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            when {
                                state?.connected == true -> (if (tajik) "Пайваст · " else if (russian) "Подключён · " else "Connected · ") +
                                    state.toolCount + (if (tajik) " абзор" else if (russian) " инструментов" else " tools")
                                !server.enabled -> if (tajik) "Хомӯш" else if (russian) "Выключен" else "Disabled"
                                state != null -> if (tajik) "Пайваст нашуд" else if (russian) "Нет соединения" else "Connection failed"
                                else -> if (tajik) "Санҷида нашудааст" else if (russian) "Не проверен" else "Not checked"
                            },
                            color = if (state?.connected == true) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(
                            onClick = { onRemoveServer(server.id) },
                            modifier = Modifier.testTag("mcp_remove_" + server.id)
                        ) {
                            Text(if (tajik) "Нест кардан" else if (russian) "Удалить" else "Remove")
                        }
                    }
                    Switch(
                        checked = server.enabled,
                        onCheckedChange = { onToggleServer(server.id, it) },
                        modifier = Modifier.testTag("mcp_enabled_" + server.id)
                    )
                }
            }
        }
    }
}
