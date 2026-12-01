package com.khayom1.missminutes.ui

import android.app.ActivityManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.khayom1.missminutes.ai.AiDeviceCapabilities
import com.khayom1.missminutes.ai.AiModelSettingsStore
import com.khayom1.missminutes.ai.AiRequest
import com.khayom1.missminutes.ai.AiMessage
import com.khayom1.missminutes.ai.AiRole
import com.khayom1.missminutes.ai.AiProvider
import com.khayom1.missminutes.ai.AiProviderCatalog
import com.khayom1.missminutes.ai.LocalModelAdvisor
import com.khayom1.missminutes.ai.LocalModelStore
import com.khayom1.missminutes.ai.isLoopbackAiEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AiModelCenterPanel(
    language: AppLanguage,
    settingsStore: AiModelSettingsStore,
    localModelStore: LocalModelStore,
    aiProvider: AiProvider,
    onSettingsChanged: () -> Unit,
    validateLocalModel: suspend (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = remember(settingsStore) { settingsStore.load() }
    var providerId by remember { mutableStateOf(initial.providerId) }
    var endpoint by remember { mutableStateOf(initial.endpoint) }
    var model by remember { mutableStateOf(initial.model) }
    var maxOutputTokens by remember { mutableStateOf(initial.maxOutputTokens.toFloat()) }
    var apiKey by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var localModelPath by remember { mutableStateOf(localModelStore.currentModelPath()) }
    val isTajik = language == AppLanguage.Tajik
    val isRussian = language == AppLanguage.Russian
    fun tr(tg: String, ru: String, en: String) = when {
        isTajik -> tg
        isRussian -> ru
        else -> en
    }
    val memory = remember(context) {
        val manager = requireNotNull(context.getSystemService(ActivityManager::class.java))
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val totalMb = (info.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(1)
        val availableMb = (info.availMem / (1024L * 1024L)).toInt().coerceIn(0, totalMb)
        AiDeviceCapabilities(
            totalRamMb = totalMb,
            availableRamMb = availableMb,
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            isLowRamDevice = manager.isLowRamDevice,
            androidApiLevel = Build.VERSION.SDK_INT
        )
    }
    val recommendation = remember(memory) { LocalModelAdvisor.recommend(memory) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true
            status = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        localModelStore.importModel(context.contentResolver, uri) { path ->
                            validateLocalModel(path)
                        }
                    }
                }
                busy = false
                result.onSuccess {
                    localModelPath = it
                    providerId = "local"
                    endpoint = ""
                    model = ""
                    runCatching {
                        settingsStore.save("local", "", "")
                        settingsStore.saveMaxOutputTokens(maxOutputTokens.toInt())
                    }
                    onSettingsChanged()
                    status = tr("Модели маҳаллӣ ворид ва санҷида шуд.", "Локальная модель импортирована и проверена.", "Local model imported and validated.")
                }.onFailure {
                    status = tr("Ворид кардани модел ноком шуд: " + it.message, "Не удалось импортировать модель: " + it.message, "Model import failed: " + it.message)
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(tr("AI Model Center", "Центр моделей ИИ", "AI Model Center"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                tr(
                    "Муҳаррики фаъолро интихоб кунед. Тағйирот фавран барои паёми навбатӣ истифода мешавад.",
                    "Выберите активный движок. Изменения применяются к следующему сообщению.",
                    "Choose the active inference backend. Changes apply to the next message."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiProviderCatalog.descriptors.forEach { descriptor ->
                    FilterChip(
                        selected = providerId == descriptor.id,
                        onClick = {
                            providerId = descriptor.id
                            apiKey = ""
                            when (descriptor.id) {
                                "local" -> { endpoint = ""; model = "" }
                                "custom" -> { endpoint = ""; model = "your-model-id" }
                                else -> descriptor.defaultEndpoint?.let { endpoint = it }
                            }
                            model = when (descriptor.id) {
                                "deepseek" -> "deepseek-chat"
                                "openai" -> "gpt-4o-mini"
                                "openrouter" -> "openai/gpt-4o-mini"
                                "groq" -> "llama-3.1-8b-instant"
                                "together" -> "meta-llama/Llama-3.3-70B-Instruct-Turbo"
                                "mistral" -> "mistral-small-latest"
                                else -> model.ifBlank { "your-model-id" }
                            }
                            status = null
                        },
                        label = { Text(descriptor.title) }
                    )
                }
            }
            Text(
                tr("Ҳадди ҷавоб: " + maxOutputTokens.toInt() + " токен", "Лимит ответа: " + maxOutputTokens.toInt() + " токенов", "Maximum output: " + maxOutputTokens.toInt() + " tokens"),
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = maxOutputTokens,
                onValueChange = { maxOutputTokens = it },
                valueRange = 64f..768f,
                steps = 21
            )
            if (providerId == "local") {
                Text(tr("Модели маҳаллӣ", "Локальная модель", "Local model"), fontWeight = FontWeight.SemiBold)
                Text(
                    tr(
                        "Телефон: " + (memory.totalRamMb / 1024) + " GB RAM · " + memory.cpuCores + " ядрои CPU. Тавсия: " + recommendation.modelSizeLabel + "; " + recommendation.quantization + ".",
                        "Телефон: " + (memory.totalRamMb / 1024) + " ГБ ОЗУ · ядер CPU: " + memory.cpuCores + ". Рекомендация: " + recommendation.modelSizeLabel + "; " + recommendation.quantization + ".",
                        "Device: " + (memory.totalRamMb / 1024) + " GB RAM · " + memory.cpuCores + " CPU cores. Recommendation: " + recommendation.modelSizeLabel + "; " + recommendation.quantization + "."
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(recommendation.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    localModelPath?.substringAfterLast('/') ?: tr("Модел ворид нашудааст", "Модель не импортирована", "No model imported"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (localModelPath == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) }) {
                        Text(tr("Интихоби модели .litertlm", "Выбрать модель .litertlm", "Import .litertlm model"))
                    }
                    TextButton(
                        enabled = !busy && localModelPath != null,
                        onClick = {
                            scope.launch {
                                runCatching {
                                    settingsStore.save("local", "", "")
                                    settingsStore.saveMaxOutputTokens(maxOutputTokens.toInt())
                                }
                                    .onSuccess { providerId = "local"; onSettingsChanged(); status = tr("Модели маҳаллӣ фаъол шуд.", "Локальная модель включена.", "Local model selected.") }
                                    .onFailure { status = it.message }
                            }
                        }
                    ) { Text(tr("Фаъол кардан", "Включить", "Use local")) }
                }
            } else {
                Text(tr("Танзимоти пайвастшавӣ", "Параметры подключения", "Connection settings"), fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it.take(512) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API Endpoint (HTTPS)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it.take(160) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Model ID") },
                    singleLine = true
                )
                if (providerId != "deepseek") {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it.take(512) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Text(
                        tr(
                            "Калид бо Android Keystore рамзгузорӣ мешавад. Протоколи OpenAI Chat Completions истифода мешавад.",
                            "Ключ шифруется через Android Keystore. Поддерживается протокол OpenAI Chat Completions.",
                            "The key is encrypted with Android Keystore. This uses the OpenAI Chat Completions protocol."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        tr("Калиди DeepSeek дар майдони махсуси боло нигоҳ дошта мешавад.", "Ключ DeepSeek хранится в отдельном поле выше.", "The DeepSeek key is managed in the dedicated field above."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && endpoint.isNotBlank() && model.isNotBlank() &&
                            (providerId == "deepseek" || apiKey.isNotBlank() || settingsStore.hasApiKey(providerId) || providerId == "custom" && isLoopbackAiEndpoint(endpoint)),
                        onClick = {
                            busy = true
                            status = null
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        settingsStore.save(providerId, endpoint, model)
                                        settingsStore.saveMaxOutputTokens(maxOutputTokens.toInt())
                                        if (providerId != "deepseek" && apiKey.isNotBlank()) settingsStore.saveApiKey(providerId, apiKey)
                                    }
                                }
                                busy = false
                                result.onSuccess {
                                    onSettingsChanged()
                                    apiKey = ""
                                    status = tr(
                                        "Танзимот сабт шуд. Модели интихобшуда барои дархости навбатӣ фаъол аст.",
                                        "Настройки сохранены. Выбранная модель будет использоваться со следующего запроса.",
                                        "Settings saved. The selected model will handle the next request."
                                    )
                                }.onFailure {
                                    status = tr("Хато: " + it.message, "Ошибка: " + it.message, "Error: " + it.message)
                                }
                            }
                        }
                    ) { Text(tr("Сабт ва фаъол кардан", "Сохранить и включить", "Save and activate")) }
                    if (providerId != "deepseek" && settingsStore.hasApiKey(providerId)) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { settingsStore.clearApiKey(providerId) }
                                    }
                                    status = result.fold(
                                        onSuccess = { tr("API Key пок карда шуд.", "API-ключ удалён.", "API key removed.") },
                                        onFailure = { tr("Хато: " + it.message, "Ошибка: " + it.message, "Error: " + it.message) }
                                    )
                                }
                            }
                        ) { Text(tr("Пок кардан", "Удалить ключ", "Clear key")) }
                    }
                }
                OutlinedButton(
                    enabled = !busy && !testing &&
                        (providerId == "local" && localModelPath != null ||
                            providerId == "deepseek" ||
                            providerId != "local" && providerId != "deepseek" && (settingsStore.hasApiKey(providerId) || providerId == "custom" && isLoopbackAiEndpoint(endpoint))),
                    onClick = {
                        testing = true
                        status = null
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (providerId == "local") {
                                        settingsStore.save("local", "", "")
                                        settingsStore.saveMaxOutputTokens(maxOutputTokens.toInt())
                                    } else {
                                        settingsStore.save(providerId, endpoint, model)
                                        settingsStore.saveMaxOutputTokens(maxOutputTokens.toInt())
                                        if (providerId != "deepseek" && apiKey.isNotBlank()) {
                                            settingsStore.saveApiKey(providerId, apiKey)
                                        }
                                    }
                                }
                            }
                            if (saved.isFailure) {
                                status = tr(
                                    "Танзимот сабт нашуд: " + saved.exceptionOrNull()?.message,
                                    "Не удалось сохранить настройки: " + saved.exceptionOrNull()?.message,
                                    "Could not save settings: " + saved.exceptionOrNull()?.message
                                )
                            } else {
                                apiKey = ""
                                onSettingsChanged()
                                val result = runCatching {
                                    aiProvider.complete(
                                        AiRequest(
                                            messages = listOf(AiMessage(AiRole.USER, "Reply only with OK.")),
                                            maxOutputTokens = 16
                                        )
                                    )
                                }
                                status = result.fold(
                                    onSuccess = { tr("Пайвастшавӣ муваффақ шуд · модел: " + it.model, "Подключение успешно · модель: " + it.model, "Connection successful · model: " + it.model) },
                                    onFailure = { tr("Санҷиш ноком шуд: " + it.message, "Проверка не пройдена: " + it.message, "Connection test failed: " + it.message) }
                                )
                            }
                            testing = false
                        }
                    }
                ) { Text(tr("Санҷиши пайвастшавӣ", "Проверить подключение", "Test connection")) }
            }
            if (testing) Text(tr("Пайвастшавӣ санҷида мешавад…", "Проверяем подключение…", "Testing connection…"), style = MaterialTheme.typography.bodySmall)
            }
            if (status != null) Text(status!!, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            if (busy) Text(tr("Лутфан интизор шавед…", "Пожалуйста, подождите…", "Please wait…"), style = MaterialTheme.typography.bodySmall)
        }
    }
}
