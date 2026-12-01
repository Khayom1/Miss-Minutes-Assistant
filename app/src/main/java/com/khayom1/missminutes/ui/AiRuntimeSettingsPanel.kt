package com.khayom1.missminutes.ui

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.khayom1.missminutes.ai.AiRuntimeMode
import com.khayom1.missminutes.ai.AndroidAiRuntimeConfigStore
import com.khayom1.missminutes.ai.AndroidLocalModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AiProviderPreset(
    val label: String,
    val baseUrl: String,
    val model: String
)

@Composable
internal fun AiRuntimeSettingsPanel(
    language: AppLanguage,
    apiKeyConfigured: Boolean,
    apiKeyInput: String,
    apiKeyMessage: String?,
    providerName: String,
    onProviderNameChange: (String) -> Unit,
    isBusy: Boolean,
    onApiKeyInputChange: (String) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configStore = remember(context) { AndroidAiRuntimeConfigStore(context) }
    val modelManager = remember(context) { AndroidLocalModelManager(context) }
    var config by remember(context) { mutableStateOf(configStore.load()) }
    var configMessage by remember { mutableStateOf<String?>(null) }
    var modelMessage by remember { mutableStateOf<String?>(null) }
    var modelReady by remember(context) { mutableStateOf(modelManager.activeModel() != null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadPercent by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableIntStateOf(0) }
    var outputTokensText by remember { mutableStateOf(config.localMaxOutputTokens.toString()) }
    var temperatureText by remember { mutableStateOf(config.localTemperature.toString()) }
    var topKText by remember { mutableStateOf(config.localTopK.toString()) }
    var topPText by remember { mutableStateOf(config.localTopP.toString()) }
    LaunchedEffect(providerName) {
        if (providerName != config.providerName) config = config.copy(providerName = providerName)
    }

    val isTg = language == AppLanguage.Tajik
    val isRu = language == AppLanguage.Russian
    fun tr(tg: String, ru: String, en: String) = when {
        isTg -> tg
        isRu -> ru
        else -> en
    }

    // These presets use the OpenAI Chat Completions protocol. Providers with a
    // proprietary protocol can be reached through an OpenAI-compatible gateway.
    val presets = listOf(
        AiProviderPreset("DeepSeek", "https://api.deepseek.com", "deepseek-chat"),
        AiProviderPreset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        AiProviderPreset("OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto"),
        AiProviderPreset("Google Gemini (OpenAI compatible)", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"),
        AiProviderPreset("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        AiProviderPreset("Mistral", "https://api.mistral.ai/v1", "mistral-small-latest"),
        AiProviderPreset("Together AI", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo"),
        AiProviderPreset("Fireworks AI", "https://api.fireworks.ai/inference/v1", "accounts/fireworks/models/llama-v3p3-70b-instruct"),
        AiProviderPreset("Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b"),
        AiProviderPreset("xAI", "https://api.x.ai/v1", "grok-3-mini"),
        AiProviderPreset("SiliconFlow", "https://api.siliconflow.com/v1", "deepseek-ai/DeepSeek-V3"),
        AiProviderPreset("NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct"),
        AiProviderPreset("Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:0.5b"),
        AiProviderPreset("Custom", "https://api.example.com/v1", "your-model")
    )

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                modelMessage = tr("Модел ворид карда мешавад…", "Импорт модели…", "Importing model…")
                val result = withContext(Dispatchers.IO) { runCatching { modelManager.importModel(uri) } }
                result.onSuccess {
                    modelReady = true
                    refreshing++
                    modelMessage = tr("Модели маҳаллӣ ворид шуд.", "Локальная модель импортирована.", "Local model imported.")
                }.onFailure {
                    modelMessage = it.message ?: tr("Модел ворид нашуд.", "Не удалось импортировать модель.", "Could not import the model.")
                }
            }
        }
    }

    val assessment = remember(context, refreshing, modelReady) { modelManager.assessDevice() }
    val activeModel = remember(context, refreshing, modelReady) { modelManager.activeModel() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                tr("Манбаи зеҳни сунъӣ", "Источник ИИ", "AI runtime"),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                tr(
                    "Модели абрӣ тавассути API ё модели маҳаллӣ дар худи телефонро интихоб кунед.",
                    "Выберите облачную модель через API или локальную модель на телефоне.",
                    "Choose a cloud model through an API or run a local model directly on this phone."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = config.mode == AiRuntimeMode.API,
                    onClick = { config = config.copy(mode = AiRuntimeMode.API); configMessage = null },
                    label = { Text(tr("API / Онлайн", "API / Онлайн", "API / Online")) }
                )
                FilterChip(
                    selected = config.mode == AiRuntimeMode.LOCAL,
                    onClick = {
                        config = config.copy(mode = AiRuntimeMode.LOCAL)
                        configMessage = null
                    },
                    label = { Text(tr("Офлайн / Маҳаллӣ", "Офлайн / Локально", "Offline / Local")) }
                )
            }

            if (config.mode == AiRuntimeMode.API) {
                Text(
                    tr(
                        "Провайдерҳои маъмул ё сервери OpenAI-compatible-ро интихоб кунед. Барои провайдери дигар номи модел, URL ва калиди худро ворид кунед.",
                        "Выберите популярного провайдера или OpenAI-совместимый сервер. Для другого провайдера укажите модель, URL и свой ключ.",
                        "Choose a popular provider or any OpenAI-compatible endpoint. For another provider, enter its model, URL and API key."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = config.providerName == preset.label,
                            onClick = {
                                config = config.copy(
                                    providerName = preset.label,
                                    baseUrl = preset.baseUrl,
                                    model = preset.model,
                                    mode = AiRuntimeMode.API
                                )
                                onProviderNameChange(preset.label)
                                configMessage = null
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = config.providerName,
                    onValueChange = {
                        config = config.copy(providerName = it.take(80))
                        onProviderNameChange(it.take(80))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Номи провайдер", "Название провайдера", "Provider name")) }
                )
                OutlinedTextField(
                    value = config.baseUrl,
                    onValueChange = { config = config.copy(baseUrl = it.take(512)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Base URL") },
                    supportingText = {
                        Text(tr(
                            "HTTPS ҳатмӣ аст. HTTP танҳо барои localhost иҷозат дода мешавад.",
                            "HTTPS обязателен. HTTP разрешён только для localhost.",
                            "HTTPS is required. HTTP is allowed only for localhost."
                        ))
                    }
                )
                OutlinedTextField(
                    value = config.model,
                    onValueChange = { config = config.copy(model = it.take(200)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("ID / номи модели API", "ID / имя модели API", "API model ID")) }
                )
                Text(
                    tr("Калиди API барои $providerName", "API-ключ для $providerName", "API key for $providerName"),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    tr(
                        "Калид бо Android Keystore рамзгузорӣ мешавад. Барои Ollama-и маҳаллӣ калид одатан лозим нест.",
                        "Ключ шифруется через Android Keystore. Для локального Ollama ключ обычно не нужен.",
                        "The key is encrypted with Android Keystore. A local Ollama server usually does not need a key."
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = onApiKeyInputChange,
                    modifier = Modifier.fillMaxWidth().testTag("provider_api_key"),
                    singleLine = true,
                    label = { Text(tr("Калиди API (махфӣ)", "API-ключ (секретный)", "API key (secret)")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                if (apiKeyConfigured) {
                    Text(
                        tr("Калиди $providerName дар телефон нигоҳ дошта шудааст.", "Ключ $providerName сохранён на устройстве.", "A key for $providerName is stored securely on this device."),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (apiKeyMessage != null) {
                    Text(apiKeyMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onSaveApiKey(config.providerName) }, enabled = apiKeyInput.isNotBlank() && !isBusy && config.providerName.isNotBlank()) {
                        Text(tr("Нигоҳ доштани калид", "Сохранить ключ", "Save API key"))
                    }
                    if (apiKeyConfigured) {
                        TextButton(onClick = { onClearApiKey(config.providerName) }, enabled = !isBusy && config.providerName.isNotBlank()) {
                            Text(tr("Пок кардан", "Удалить", "Remove"))
                        }
                    }
                }
            } else {
                Text(
                    tr(
                        "Модели маҳаллӣ дар телефон кор мекунад. Барои ҳамин режим интернет ва API key лозим нест.",
                        "Локальная модель запускается на телефоне. Для этого режима не нужны интернет и API-ключ.",
                        "The local model runs on this phone. This mode does not require internet or an API key."
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    tr(
                        "Арзёбии дастгоҳ",
                        "Оценка устройства",
                        "Device assessment"
                    ),
                    style = MaterialTheme.typography.titleSmall
                )
                val totalRam = assessment.totalRamBytes / (1024L * 1024L * 1024L)
                val freeStorageMb = assessment.freeStorageBytes / (1024L * 1024L)
                Text(
                    tr(
                        "RAM: ${totalRam} GB · хотираи холӣ: ${freeStorageMb} MB",
                        "ОЗУ: ${totalRam} ГБ · свободное хранилище: ${freeStorageMb} МБ",
                        "RAM: ${totalRam} GB · free storage: ${freeStorageMb} MB"
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                val deviceRecommendation = when {
                    assessment.totalRamBytes < 5L * 1024L * 1024L * 1024L ->
                        tr("RAM барои модели маҳаллӣ кам аст. API-ро барои ҷавобҳои зудтар истифода баред.",
                            "Недостаточно RAM для локальной модели. Для быстрых ответов используйте API.",
                            "This phone has limited RAM for local inference. Use an API provider for faster responses.")
                    assessment.freeStorageBytes < 750L * 1024L * 1024L ->
                        tr("Барои зеркашии модел камаш 750 MB хотираи холӣ кунед.",
                            "Освободите не менее 750 МБ памяти для загрузки модели.",
                            "Free at least 750 MB of storage before downloading the model.")
                    assessment.availableRamBytes < 1_500L * 1024L * 1024L ->
                        tr("Барномаҳои дигарро пӯшед, то RAM озод шавад.",
                            "Закройте другие приложения, чтобы освободить ОЗУ.",
                            "Close other apps to free up RAM before loading the model.")
                    else ->
                        tr("Телефон ба талаботи ибтидоии модели 0.6B мувофиқ аст.",
                            "Телефон соответствует базовым требованиям модели 0.6B.",
                            "The phone meets the starter baseline for a 0.6B model.")
                }
                Text(
                    deviceRecommendation,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (assessment.suitableForStarterModel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    tr(
                        "Модели пешниҳодӣ: Qwen3 0.6B · LiteRT-LM · 614 MB (~586 MiB) · CPU",
                        "Рекомендуемая модель: Qwen3 0.6B · LiteRT-LM · 614 МБ (~586 МиБ) · CPU",
                        "Suggested model: Qwen3 0.6B · LiteRT-LM · 614 MB (~586 MiB) · CPU"
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    activeModel?.let {
                        tr(
                            "Модели насбшуда: ${it.name} · ${it.length() / (1024L * 1024L)} MB",
                            "Установленная модель: ${it.name} · ${it.length() / (1024L * 1024L)} МБ",
                            "Installed model: ${it.name} · ${it.length() / (1024L * 1024L)} MB"
                        )
                    } ?: tr("Ҳоло модели маҳаллӣ насб нашудааст.", "Локальная модель ещё не установлена.", "No local model is installed yet."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    tr("Танзимоти иҷрои модели маҳаллӣ", "Параметры локальной модели", "Local inference settings"),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    tr(
                        "Backend-ро интихоб кунед. Auto аввал GPU-ро месанҷад ва дар сурати номувофиқ будан ба CPU мегузарад.",
                        "Выберите backend. Auto сначала пробует GPU и при несовместимости переключается на CPU.",
                        "Choose a backend. Auto tries GPU first and falls back to CPU if unsupported."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Auto", "CPU", "GPU").forEach { backend ->
                        val selected = config.localBackend.name.equals(backend, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                config = config.copy(localBackend = when (backend) {
                                    "GPU" -> com.khayom1.missminutes.ai.AiLocalBackend.GPU
                                    "Auto" -> com.khayom1.missminutes.ai.AiLocalBackend.AUTO
                                    else -> com.khayom1.missminutes.ai.AiLocalBackend.CPU
                                })
                            },
                            label = { Text(backend) }
                        )
                    }
                }
                OutlinedTextField(
                    value = outputTokensText,
                    onValueChange = { value ->
                        outputTokensText = value.filter(Char::isDigit).take(3)
                        outputTokensText.toIntOrNull()?.takeIf { it in 64..768 }?.let {
                            config = config.copy(localMaxOutputTokens = it)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Ҳадди токенҳои ҷавоб (64–768)", "Макс. токены ответа (64–768)", "Max output tokens (64–768)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = temperatureText,
                    onValueChange = { value ->
                        temperatureText = value.filter { it.isDigit() || it == '.' }.take(4)
                        temperatureText.toDoubleOrNull()?.takeIf { it in 0.0..2.0 }?.let {
                            config = config.copy(localTemperature = it)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Ҳарорат (0.0–2.0)", "Температура (0.0–2.0)", "Temperature (0.0–2.0)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = topKText,
                    onValueChange = { value ->
                        topKText = value.filter(Char::isDigit).take(3)
                        topKText.toIntOrNull()?.takeIf { it in 1..128 }?.let {
                            config = config.copy(localTopK = it)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Top-K (1–128)", "Top-K (1–128)", "Top-K (1–128)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = topPText,
                    onValueChange = { value ->
                        topPText = value.filter { it.isDigit() || it == '.' }.take(4)
                        topPText.toDoubleOrNull()?.takeIf { it in 0.1..1.0 }?.let {
                            config = config.copy(localTopP = it)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Top-P (0.1–1.0)", "Top-P (0.1–1.0)", "Top-P (0.1–1.0)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )

                val starterModel = modelManager.installedModel()
                val importedModel = modelManager.importedModel()
                if (starterModel != null && importedModel != null) {
                    Text(
                        tr("Модели истифодашаванда", "Выбранная модель", "Choose active model"),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = activeModel?.absolutePath == starterModel.absolutePath,
                            onClick = {
                                if (modelManager.selectStarterModel()) refreshing++
                            },
                            label = { Text("Qwen3 0.6B") }
                        )
                        FilterChip(
                            selected = activeModel?.absolutePath == importedModel.absolutePath,
                            onClick = {
                                if (modelManager.selectImportedModel()) refreshing++
                            },
                            label = { Text(tr("Модели воридшуда", "Импортированная", "Imported model")) }
                        )
                    }
                }

                if (downloading) {
                    CircularProgressIndicator(progress = { downloadPercent / 100f })
                    Text(
                        tr("Зеркашӣ: $downloadPercent%", "Загрузка: $downloadPercent%", "Downloading: $downloadPercent%"),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (!downloading) {
                                downloading = true
                                modelMessage = null
                                downloadPercent = 0
                                scope.launch {
                                    val result = runCatching {
                                        modelManager.downloadStarterModel { downloaded, total ->
                                            withContext(Dispatchers.Main.immediate) {
                                                downloadPercent = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                                            }
                                        }
                                    }
                                    downloading = false
                                    result.onSuccess {
                                        modelReady = true
                                        refreshing++
                                        modelMessage = tr("Модел зеркашӣ ва SHA-256 санҷида шуд.", "Модель скачана и SHA-256 проверен.", "Model downloaded and SHA-256 verified.")
                                    }.onFailure {
                                        modelMessage = it.message ?: tr("Зеркашии модел ноком шуд.", "Ошибка загрузки модели.", "Model download failed.")
                                    }
                                }
                            }
                        },
                        enabled = !downloading && !isBusy
                    ) {
                        Text(tr("Зеркашии модели пешниҳодӣ", "Скачать модель", "Download suggested model"))
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        enabled = !downloading && !isBusy
                    ) {
                        Text(tr("Ворид кардани .litertlm", "Импорт .litertlm", "Import .litertlm"))
                    }
                }
                if (modelReady) {
                    TextButton(
                        onClick = {
                            runCatching { modelManager.removeModel() }
                                .onSuccess {
                                    modelReady = false
                                    refreshing++
                                    if (config.mode == AiRuntimeMode.LOCAL) config = config.copy(mode = AiRuntimeMode.API)
                                    modelMessage = tr("Модели маҳаллӣ нест карда шуд.", "Локальная модель удалена.", "Local model removed.")
                                }
                                .onFailure { modelMessage = it.message }
                        },
                        enabled = !downloading && !isBusy
                    ) {
                        Text(tr("Нест кардани модели маҳаллӣ", "Удалить локальную модель", "Remove local model"))
                    }
                }
                Text(
                    tr(
                        "Эзоҳ: ин режим чатро офлайн иҷро мекунад. Идоракунии барномаҳои дигар, плагинҳо ва амалиёти агентӣ ҳоло бо модели маҳаллӣ фаъол нестанд.",
                        "Важно: этот режим поддерживает офлайн-чат. Управление другими приложениями, плагины и действия агента пока недоступны с локальной моделью.",
                        "Note: this mode provides offline chat. Cross-app automation, plugins and agent actions are not enabled with the local model yet."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (modelMessage != null) {
                Text(modelMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (configMessage != null) {
                Text(configMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = {
                    runCatching {
                        if (config.mode == AiRuntimeMode.LOCAL && !modelReady) {
                            throw IllegalStateException(tr("Аввал модели маҳаллиро насб кунед.", "Сначала установите локальную модель.", "Install a local model first."))
                        }
                        configStore.save(config)
                        configMessage = tr(
                            "Танзимоти AI нигоҳ дошта шуд.",
                            "Настройки ИИ сохранены.",
                            "AI settings saved."
                        )
                    }.onFailure {
                        configMessage = it.message ?: tr("Танзимот нигоҳ дошта нашуд.", "Не удалось сохранить настройки.", "Could not save AI settings.")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy && !downloading
            ) {
                Text(tr("Истифода бурдани ин танзимот", "Применить эти настройки", "Apply these settings"))
            }
            Text(
                tr(
                    "API-и стандартӣ: OpenAI Chat Completions-compatible. API-ҳои хусусии дигар метавонанд адаптери алоҳида талаб кунанд.",
                    "Протокол API: OpenAI Chat Completions-compatible. Для несовместимых API может потребоваться отдельный адаптер.",
                    "API protocol: OpenAI Chat Completions-compatible. Providers with proprietary APIs may need a dedicated adapter."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
