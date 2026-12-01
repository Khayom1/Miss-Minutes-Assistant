package com.khayom1.missminutes.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.khayom1.missminutes.github.GitHubConnectionManager
import com.khayom1.missminutes.github.GitHubConnectionSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GitHubSettingsPanel(language: AppLanguage) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { GitHubConnectionManager(context) }
    val tajik = language == AppLanguage.Tajik
    val russian = language == AppLanguage.Russian
    var token by remember { mutableStateOf("") }
    var snapshot by remember { mutableStateOf<GitHubConnectionSnapshot?>(manager.cachedSnapshot()) }
    var connected by remember { mutableStateOf(manager.isConnected()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    fun showFailure(error: Throwable) {
        messageIsError = true
        message = when {
            error is SecurityException -> when {
                tajik -> "GitHub калидро рад кард ё иҷозати кофӣ надорад. Калид ва иҷозатҳоро санҷед."
                russian -> "GitHub отклонил токен или ему не хватает разрешений. Проверьте токен и права."
                else -> "GitHub rejected the token or its permissions are insufficient. Check the token and permissions."
            }
            error is IllegalArgumentException -> when {
                tajik -> "Формати калиди GitHub нодуруст аст."
                russian -> "Неверный формат токена GitHub."
                else -> "The GitHub token format is invalid."
            }
            else -> when {
                tajik -> "Ба GitHub пайваст нашуд. Интернетро санҷед ва боз кӯшиш кунед."
                russian -> "Не удалось подключиться к GitHub. Проверьте интернет и повторите попытку."
                else -> "Could not connect to GitHub. Check your internet connection and try again."
            }
        }
    }

    LaunchedEffect(manager) {
        if (connected) {
            busy = true
            try {
                snapshot = withContext(Dispatchers.IO) { manager.refresh() }
                message = null
            } catch (error: Exception) {
                showFailure(error)
            } finally {
                busy = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("GitHub", fontWeight = FontWeight.SemiBold)
        Text(
            when {
                tajik -> "Ҳисоби GitHub-ро мустақиман ба Miss Minutes пайваст кунед. Калид танҳо дар телефон рамзгузорӣ мешавад; ба сервери дигар фиристода намешавад."
                russian -> "Подключите GitHub напрямую к Miss Minutes. Токен шифруется и хранится только на телефоне; сторонний сервер не используется."
                else -> "Connect GitHub directly to Miss Minutes. Your token is encrypted and stored on this phone; no third-party server is used."
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )

        if (connected) {
            Card(modifier = Modifier.fillMaxWidth().testTag("github_connected_card")) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        when {
                            tajik -> "Пайваст шуд"
                            russian -> "Подключено"
                            else -> "Connected"
                        },
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        snapshot?.account?.let { "@${it.login}" } ?: "GitHub",
                        style = MaterialTheme.typography.titleMedium
                    )
                    snapshot?.account?.name?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        when {
                            tajik -> "Репозиторияҳои дастрас"
                            russian -> "Доступные репозитории"
                            else -> "Available repositories"
                        },
                        fontWeight = FontWeight.Medium
                    )
                    if (snapshot?.repositories.isNullOrEmpty()) {
                        Text(
                            if (busy) {
                                if (tajik) "Бор шуда истодааст…" else if (russian) "Загрузка…" else "Loading…"
                            } else {
                                if (tajik) "Репозиторий ёфт нашуд."
                                else if (russian) "Репозитории не найдены."
                                else "No repositories found."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        snapshot?.repositories.orEmpty().take(12).forEach { repository ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(repository.fullName, fontWeight = FontWeight.Medium)
                                Text(
                                    (if (repository.isPrivate) {
                                        if (tajik) "Хусусӣ" else if (russian) "Приватный" else "Private"
                                    } else {
                                        if (tajik) "Ҷамъиятӣ" else if (russian) "Публичный" else "Public"
                                    }) + " · " + repository.defaultBranch,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                TextButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repository.htmlUrl)))
                                        }
                                    },
                                    modifier = Modifier.testTag("github_repo_${repository.fullName.replace('/', '_')}")
                                ) {
                                    Text(if (tajik) "Кушодан дар GitHub" else if (russian) "Открыть на GitHub" else "Open on GitHub")
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (!busy) scope.launch {
                                    busy = true
                                    try {
                                        snapshot = withContext(Dispatchers.IO) { manager.refresh() }
                                        message = if (tajik) "Репозиторияҳо нав шуданд." else if (russian) "Список репозиториев обновлён." else "Repositories refreshed."
                                        messageIsError = false
                                    } catch (error: Exception) {
                                        showFailure(error)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.testTag("github_refresh")
                        ) {
                            Text(if (tajik) "Навсозӣ" else if (russian) "Обновить" else "Refresh")
                        }
                        TextButton(
                            onClick = {
                                if (!busy) scope.launch {
                                    busy = true
                                    val removed = withContext(Dispatchers.IO) { manager.disconnect() }
                                    if (removed) {
                                        connected = false
                                        snapshot = null
                                        token = ""
                                        message = if (tajik) "Пайвасти GitHub қатъ карда шуд." else if (russian) "Подключение GitHub отключено." else "GitHub disconnected."
                                        messageIsError = false
                                    } else {
                                        message = if (tajik) "Калиди нигоҳдоштаро пок карда нашуд." else if (russian) "Не удалось удалить сохранённый токен." else "Could not remove the saved token."
                                        messageIsError = true
                                    }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.testTag("github_disconnect")
                        ) {
                            Text(if (tajik) "Қатъ кардан" else if (russian) "Отключить" else "Disconnect")
                        }
                    }
                }
            }
        } else {
            Text(
                when {
                    tajik -> "1. Тугмаи поёнро пахш карда, Fine-grained personal access token созед.\n2. Resource owner — ҳисоби худатон; Only select repositories — Miss-Minutes-Assistant.\n3. Repository permissions: Metadata — Read-only, Contents — Read-only.\n4. Калидро нусха карда, дар ин ҷо гузоред."
                    russian -> "1. Создайте Fine-grained personal access token.\n2. Resource owner — ваш аккаунт; Only select repositories — Miss-Minutes-Assistant.\n3. Repository permissions: Metadata — Read-only, Contents — Read-only.\n4. Скопируйте токен и вставьте его сюда."
                    else -> "1. Create a Fine-grained personal access token.\n2. Resource owner — your account; Only select repositories — Miss-Minutes-Assistant.\n3. Repository permissions: Metadata — Read-only, Contents — Read-only.\n4. Copy the token and paste it here."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/settings/personal-access-tokens/new")
                            )
                        )
                    }.onFailure {
                        messageIsError = true
                        message = if (tajik) "Саҳифаи GitHub кушода нашуд." else if (russian) "Не удалось открыть GitHub." else "Could not open GitHub."
                    }
                },
                modifier = Modifier.testTag("github_create_token")
            ) {
                Text(if (tajik) "Сохтани калиди GitHub" else if (russian) "Создать токен GitHub" else "Create GitHub token")
            }
            OutlinedTextField(
                value = token,
                onValueChange = { token = it.take(255); message = null },
                modifier = Modifier.fillMaxWidth().testTag("github_token_input"),
                label = { Text(if (tajik) "Fine-grained token" else if (russian) "Токен GitHub" else "GitHub token") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true
            )
            Button(
                onClick = {
                    if (!busy) scope.launch {
                        busy = true
                        message = null
                        try {
                            val result = withContext(Dispatchers.IO) { manager.connect(token) }
                            snapshot = result
                            connected = true
                            message = if (tajik) "GitHub бомуваффақият пайваст шуд." else if (russian) "GitHub успешно подключён." else "GitHub connected successfully."
                            messageIsError = false
                        } catch (error: Exception) {
                            showFailure(error)
                        } finally {
                            token = ""
                            busy = false
                        }
                    }
                },
                enabled = token.isNotBlank() && !busy,
                modifier = Modifier.testTag("github_connect")
            ) {
                Text(
                    when {
                        busy -> if (tajik) "Пайваст шуда истодааст…" else if (russian) "Подключение…" else "Connecting…"
                        tajik -> "Пайваст кардани GitHub"
                        russian -> "Подключить GitHub"
                        else -> "Connect GitHub"
                    }
                )
            }
        }

        if (message != null) {
            Text(
                message.orEmpty(),
                color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("github_connection_message")
            )
        }
        Text(
            when {
                tajik -> "Ин пайвастшавӣ ҳоло танҳо хондан аст: репозиторияҳоро нишон медиҳад ва файлҳоро тағйир намедиҳад. Калидро дар чат ё ба шахси дигар нафиристед."
                russian -> "Сейчас подключение работает только на чтение: показывает репозитории и не изменяет файлы. Не отправляйте токен в чат или другим людям."
                else -> "This connection is read-only for now: it lists repositories and does not modify files. Never share the token in chat or with anyone else."
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
