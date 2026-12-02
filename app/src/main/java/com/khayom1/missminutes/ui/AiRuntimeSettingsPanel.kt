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
import androidx.compose.material3.Switch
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
import com.khayom1.missminutes.ai.AiApiProtocol
import com.khayom1.missminutes.ai.AiCustomToolCallFormat
import com.khayom1.missminutes.ai.AndroidAiRuntimeConfigStore
import com.khayom1.missminutes.ai.AndroidLocalModelManager
import com.khayom1.missminutes.ai.LocalModelFormat
import com.khayom1.missminutes.ai.localModelFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AiProviderPreset(
    val label: String,
    val baseUrl: String,
    val model: String,
    val apiProtocol: AiApiProtocol = AiApiProtocol.OPENAI_CHAT,
    val apiPath: String = "/chat/completions",
    val apiKeyHeader: String = "Authorization",
    val apiKeyPrefix: String = "Bearer ",
    val extraHeaders: String = "{}",
    val requestTemplate: String = """{"model":{{model}},"messages":{{messages_json}},"max_tokens":{{max_tokens}}}""",
    val responsePath: String = "choices.0.message.content",
    val toolCallsPath: String = "choices.0.message.tool_calls",
    val toolCallFormat: AiCustomToolCallFormat = AiCustomToolCallFormat.OPENAI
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
    var modelDownloadUrl by remember { mutableStateOf("") }
    var modelDownloadName by remember { mutableStateOf("") }
    var modelDownloadSha256 by remember { mutableStateOf("") }
    var refreshing by remember { mutableIntStateOf(0) }
    var outputTokensText by remember { mutableStateOf(config.localMaxOutputTokens.toString()) }
    var temperatureText by remember { mutableStateOf(config.localTemperature.toString()) }
    var topKText by remember { mutableStateOf(config.localTopK.toString()) }
    var topPText by remember { mutableStateOf(config.localTopP.toString()) }
    var savedProviderProfiles by remember(context) {
        mutableStateOf(configStore.savedProviderProfiles())
    }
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
        AiProviderPreset("Anthropic Messages", "https://api.anthropic.com", "claude-sonnet-4-5",
            apiProtocol = AiApiProtocol.CUSTOM_JSON, apiPath = "/v1/messages",
            apiKeyHeader = "x-api-key", apiKeyPrefix = "",
            extraHeaders = """{"anthropic-version":"2023-06-01"}""",
            requestTemplate = """{"model":{{model}},"max_tokens":{{max_tokens}},"system":{{system_prompt}},"messages":{{anthropic_messages_json}},"tools":{{anthropic_tools_json}}}""",
            responsePath = "content", toolCallsPath = "content", toolCallFormat = AiCustomToolCallFormat.ANTHROPIC),
        AiProviderPreset("Gemini Native", "https://generativelanguage.googleapis.com", "gemini-2.5-flash",
            apiProtocol = AiApiProtocol.CUSTOM_JSON, apiPath = "/v1beta/models/{{model}}:generateContent",
            apiKeyHeader = "x-goog-api-key", apiKeyPrefix = "",
            requestTemplate = """{"systemInstruction":{"parts":[{"text":{{system_prompt}}}]},"contents":{{gemini_contents_json}},"tools":{{gemini_tools_json}},"generationConfig":{"maxOutputTokens":{{max_tokens}}}}""",
            responsePath = "candidates.0.content.parts", toolCallsPath = "candidates.0.content.parts", toolCallFormat = AiCustomToolCallFormat.GEMINI),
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
    val activeModelFormat = activeModel?.localModelFormat()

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
                        "Провайдерҳои маъмул ё сервери OpenAI-compatible-ро интихоб кунед. Барои API-и дигар ID, URL, роҳи endpoint, header, префикс ва калидро ворид кунед.",
                        "Выберите популярного провайдера или OpenAI-совместимый сервер. Для другого API укажите модель, URL, путь endpoint, заголовок, префикс и ключ.",
                        "Choose a preset or configure any OpenAI-compatible endpoint, model ID, API path, API-key header and key prefix."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    tr("Протоколи API", "Протоколы API", "API protocol"),
                    style = MaterialTheme.typography.titleSmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.apiProtocol == AiApiProtocol.OPENAI_CHAT,
                        onClick = { config = config.copy(apiProtocol = AiApiProtocol.OPENAI_CHAT, apiPath = "/chat/completions", apiKeyHeader = "Authorization", apiKeyPrefix = "Bearer ") },
                        label = { Text("OpenAI-compatible") }
                    )
                    FilterChip(
                        selected = config.apiProtocol == AiApiProtocol.CUSTOM_JSON,
                        onClick = { config = config.copy(apiProtocol = AiApiProtocol.CUSTOM_JSON) },
                        label = { Text(tr("JSON фармоишӣ", "Свой JSON", "Custom JSON")) }
                    )
                }
                Text(
                    tr("Танзимоти HTTP", "Настройки HTTP", "HTTP settings"),
                    style = MaterialTheme.typography.titleSmall
                )
                    OutlinedTextField(
                        value = config.apiExtraHeadersJson,
                        onValueChange = { config = config.copy(apiExtraHeadersJson = it.take(4_096)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                        label = { Text(tr("HTTP headers иловагӣ (JSON)", "Дополнительные HTTP-заголовки (JSON)", "Additional HTTP headers (JSON)")) },
                        supportingText = { Text("""{"anthropic-version":"2023-06-01"}""") }
                    )
                    OutlinedTextField(
                        value = config.apiKeyQueryParameter,
                        onValueChange = { config = config.copy(apiKeyQueryParameter = it.take(64)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(tr("Номи query parameter барои API key (ихтиёрӣ)", "Имя query-параметра для API key (необязательно)", "API key query parameter (optional)")) },
                        supportingText = { Text(tr("Масалан key. Калид дар URL пайдо мешавад; танҳо бо HTTPS истифода баред.", "Например key. Ключ будет в URL; используйте только HTTPS.", "Example: key. The key will appear in the URL; use HTTPS only.")) }
                    )
                if (config.apiProtocol == AiApiProtocol.CUSTOM_JSON) {
                    Text(
                        tr(
                            "Барои API-и дорои формати дигар, body ва роҳи ҷавобро худатон муайян кунед. Калидро метавонед дар header, query ё body истифода баред.",
                            "Для API с другим форматом задайте body и путь ответа. Ключ можно передать в header, query или body.",
                            "For APIs with a different schema, define the request body and response path. The key can be sent in a header, query parameter, or JSON body."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = config.customRequestTemplate,
                        onValueChange = { config = config.copy(customRequestTemplate = it.take(12_000)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 5,
                        maxLines = 10,
                        label = { Text(tr("Шаблони JSON-и дархост", "JSON-шаблон запроса", "JSON request template")) },
                        supportingText = {
                            Text("{{model}} · {{api_key}} · {{system_prompt}} · {{user_prompt}} · {{messages_json}} · {{anthropic_messages_json}} · {{gemini_contents_json}} · {{tools_json}} · {{max_tokens}}")
                        }
                    )
                    OutlinedTextField(
                        value = config.customResponsePath,
                        onValueChange = { config = config.copy(customResponsePath = it.take(256)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(tr("Роҳи матни ҷавоб", "Путь к тексту ответа", "Response text path")) },
                        supportingText = { Text("choices.0.message.content") }
                    )
                    OutlinedTextField(
                        value = config.customToolCallsPath,
                        onValueChange = { config = config.copy(customToolCallsPath = it.take(256)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(tr("Роҳи tool calls (ихтиёрӣ)", "Путь tool calls (необязательно)", "Tool calls path (optional)")) },
                        supportingText = { Text(tr("Формати OpenAI tool_calls; холӣ гузоред, агар API tool calls надошта бошад.", "Формат OpenAI tool_calls; оставьте пустым, если API не поддерживает инструменты.", "OpenAI tool_calls format; leave blank if the API has no tool calls.")) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(AiCustomToolCallFormat.OPENAI, AiCustomToolCallFormat.ANTHROPIC, AiCustomToolCallFormat.GEMINI).forEach { format ->
                            FilterChip(
                                selected = config.customToolCallFormat == format,
                                onClick = { config = config.copy(customToolCallFormat = format) },
                                label = { Text(format.name) }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = config.providerName == preset.label,
                            onClick = {
                                config = configStore.loadProfile(preset.label) ?: config.copy(
                                    providerName = preset.label,
                                    baseUrl = preset.baseUrl,
                                    model = preset.model,
                                    apiProtocol = preset.apiProtocol,
                                    apiPath = preset.apiPath,
                                    apiKeyHeader = preset.apiKeyHeader,
                                    apiKeyPrefix = preset.apiKeyPrefix,
                                    apiExtraHeadersJson = preset.extraHeaders,
                                    customRequestTemplate = preset.requestTemplate,
                                    customResponsePath = preset.responsePath,
                                    customToolCallsPath = preset.toolCallsPath,
                                    customToolCallFormat = preset.toolCallFormat,
                                    apiKeyQueryParameter = "",
                                    mode = AiRuntimeMode.API
                                )
                                onProviderNameChange(config.providerName)
                                onApiKeyInputChange("")
                                configMessage = null
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }
                if (savedProviderProfiles.isNotEmpty()) {
                    Text(
                        tr("Профилҳои захирашуда", "Сохранённые профили", "Saved provider profiles"),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        savedProviderProfiles.forEach { profileName ->
                            FilterChip(
                                selected = config.providerName.equals(profileName, ignoreCase = true),
                                onClick = {
                                    configStore.loadProfile(profileName)?.let { profile ->
                                        config = profile
                                        onProviderNameChange(profile.providerName)
                                        onApiKeyInputChange("")
                                        configMessage = null
                                    }
                                },
                                label = { Text(profileName.take(32)) }
                            )
                        }
                    }
                    Text(
                        tr(
                            "Профил тамоми танзимоти API-ро нигоҳ медорад; калиди махфӣ дар Android Keystore ҷудо мемонад.",
                            "Профиль хранит настройки API; секретный ключ отдельно хранится в Android Keystore.",
                            "Profiles keep API settings; the secret key remains stored separately in Android Keystore."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = config.providerName,
                    onValueChange = {
                        val nextName = it.take(80)
                        if (nextName != config.providerName) onApiKeyInputChange("")
                        config = config.copy(providerName = nextName)
                        onProviderNameChange(nextName)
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
                OutlinedTextField(
                    value = config.apiPath,
                    onValueChange = { config = config.copy(apiPath = it.take(256)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Роҳи API (endpoint)", "Путь API (endpoint)", "API path (endpoint)")) },
                    supportingText = { Text(tr("Барои API-и мувофиқи OpenAI, масалан /chat/completions", "Для OpenAI-совместимого API, например /chat/completions", "For OpenAI-compatible APIs, e.g. /chat/completions")) }
                )
                OutlinedTextField(
                    value = config.apiKeyHeader,
                    onValueChange = { config = config.copy(apiKeyHeader = it.take(64)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Номи HTTP header барои калид", "HTTP-заголовок для ключа", "API key HTTP header")) },
                    supportingText = { Text("Authorization, x-api-key, api-key …") }
                )
                OutlinedTextField(
                    value = config.apiKeyPrefix,
                    onValueChange = { config = config.copy(apiKeyPrefix = it.take(128)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Пешванди калид", "Префикс ключа", "API key prefix")) },
                    supportingText = { Text(tr("Bearer + калид; барои x-api-key метавонад холӣ бошад", "Bearer + ключ; для x-api-key можно оставить пустым", "Bearer + key; leave empty for plain x-api-key")) }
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
                            Text(tr("Нест кардани калиди API", "Удалить API-ключ", "Remove API key"))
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
                    assessment.availableRamBytes < 2L * 1024L * 1024L * 1024L ->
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
                        "Кӯшиши модели вазнинро иҷозат додан. Агар RAM нарасад, Android метавонад барномаро маҷбуран қатъ кунад.",
                        "Разрешить запуск тяжёлой модели. При нехватке ОЗУ Android может принудительно закрыть приложение.",
                        "Allow attempting a model above the RAM estimate. Android may terminate the app if memory is insufficient."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Switch(
                    checked = config.allowRiskyLocalModels,
                    onCheckedChange = { config = config.copy(allowRiskyLocalModels = it) }
                )
                if (activeModelFormat == LocalModelFormat.GGUF) {
                    Text(
                        tr(
                            "Модели GGUF тавассути llama.cpp дар CPU кор мекунад. Ҳадди токенҳо татбиқ мешавад; GPU ва Top-K/Top-P/ҳарорат ҳоло танзимоти муҳаррики LiteRT-LM мебошанд.",
                            "Модель GGUF работает через llama.cpp на CPU. Лимит токенов применяется; GPU и параметры Top-K/Top-P/температуры относятся к движку LiteRT-LM.",
                            "GGUF models currently run through llama.cpp on CPU. The output-token limit applies; GPU, Top-K, Top-P and temperature controls below are LiteRT-LM settings."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        tr(
                            "Барои LiteRT-LM Auto аввал GPU-ро месанҷад ва дар сурати номувофиқ будан ба CPU мегузарад.",
                            "Для LiteRT-LM режим Auto сначала пробует GPU и при несовместимости переключается на CPU.",
                            "For LiteRT-LM, Auto tries GPU first and falls back to CPU if unsupported."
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
                }
                OutlinedTextField(
                    value = outputTokensText,
                    onValueChange = { value ->
                        outputTokensText = value.filter(Char::isDigit).take(5)
                        outputTokensText.toIntOrNull()?.takeIf { it in 1..16_384 }?.let {
                            config = config.copy(localMaxOutputTokens = it)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Ҳадди токенҳои ҷавоб (1–16384)", "Макс. токены ответа (1–16384)", "Max output tokens (1–16384)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (activeModelFormat != LocalModelFormat.GGUF) {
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
                }

                val availableModels = modelManager.availableModels()
                if (availableModels.isNotEmpty()) {
                    Text(
                        tr("Моделҳои насбшуда", "Установленные модели", "Installed models"),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableModels.forEach { model ->
                            FilterChip(
                                selected = activeModel?.canonicalPath == model.canonicalPath,
                                onClick = {
                                    if (modelManager.selectModel(model)) refreshing++
                                },
                                enabled = true,
                                label = { Text(if (modelManager.isRecommendedForDevice(model)) "✓ ${model.name.take(26)}" else "⚠ ${model.name.take(26)}") }
                            )
                        }
                    }
                    Text(
                        tr(
                            "Моделҳо аз рӯи мувофиқат ба RAM ҷобаҷо шудаанд. Ҳар моделро интихоб кардан мумкин аст; агар тахмини RAM номувофиқ бошад, барои кӯшиш гузариши болоиро фаъол кунед. Санҷиши ниҳоиро муҳаррик мекунад.",
                            "Модели отсортированы по предполагаемой совместимости с ОЗУ. Выбрать можно любую модель; для попытки запуска модели с высоким риском включите переключатель выше. Окончательную проверку выполняет движок.",
                            "Models are sorted by estimated RAM fit. Any model can be selected; enable the override above to attempt a high-risk model. The inference engine remains the final compatibility check."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (downloading) {
                    if (downloadPercent > 0) {
                        CircularProgressIndicator(progress = { downloadPercent / 100f })
                        Text(
                            tr("Зеркашӣ: $downloadPercent%", "Загрузка: $downloadPercent%", "Downloading: $downloadPercent%"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        CircularProgressIndicator()
                        Text(
                            tr("Зеркашии модел идома дорад…", "Загрузка модели…", "Downloading model…"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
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
                        Text(tr("Ворид кардани .litertlm / .gguf", "Импорт .litertlm / .gguf", "Import .litertlm / .gguf"))
                    }
                }
                Text(
                    tr(
                        "Зеркашии модели дилхоҳ аз URL-и HTTPS",
                        "Загрузка любой модели по HTTPS-ссылке",
                        "Download any supported model from an HTTPS URL"
                    ),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    tr(
                        "Пайванди мустақими файли .gguf ё .litertlm-ро гузоред. Номи файл ихтиёрӣ аст; SHA-256 низ метавонад барои санҷиши якпорчагӣ ворид шавад.",
                        "Вставьте прямую HTTPS-ссылку на файл .gguf или .litertlm. Имя файла необязательно; SHA-256 можно указать для проверки целостности.",
                        "Paste a direct HTTPS link to a .gguf or .litertlm file. A filename is optional; an SHA-256 checksum can be supplied for integrity verification."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = modelDownloadUrl,
                    onValueChange = { modelDownloadUrl = it.take(2_048) },
                    modifier = Modifier.fillMaxWidth().testTag("local_model_download_url"),
                    singleLine = true,
                    label = { Text(tr("URL-и HTTPS", "HTTPS URL", "HTTPS model URL")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(
                    value = modelDownloadName,
                    onValueChange = { modelDownloadName = it.take(160) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Номи файл (ихтиёрӣ)", "Имя файла (необязательно)", "Filename (optional)")) },
                    supportingText = { Text("model-Q4_K_M.gguf") }
                )
                OutlinedTextField(
                    value = modelDownloadSha256,
                    onValueChange = { modelDownloadSha256 = it.filter { char -> char.isDigit() || char.lowercaseChar() in 'a'..'f' }.take(64) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("SHA-256 (optional)") },
                    supportingText = { Text(tr("64 аломати hex; барои моделҳои бе hash холӣ гузоред.", "64 hex-символа; оставьте пустым, если хэш неизвестен.", "64 hexadecimal characters; leave blank when no checksum is available.")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                )
                Button(
                    onClick = {
                        if (!downloading) {
                            downloading = true
                            modelMessage = null
                            downloadPercent = 0
                            scope.launch {
                                val result = runCatching {
                                    modelManager.downloadModelFromUrl(
                                        sourceUrl = modelDownloadUrl,
                                        requestedFileName = modelDownloadName,
                                        expectedSha256 = modelDownloadSha256
                                    ) { downloaded, total ->
                                        withContext(Dispatchers.Main.immediate) {
                                            downloadPercent = if (total > 0) {
                                                ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                            } else 0
                                        }
                                    }
                                }
                                downloading = false
                                result.onSuccess { file ->
                                    modelReady = true
                                    refreshing++
                                    modelMessage = tr(
                                        "Модел зеркашӣ шуд: ${file.name}. Санҷиши формат анҷом ёфт.",
                                        "Модель загружена: ${file.name}. Проверка формата выполнена.",
                                        "Model downloaded: ${file.name}. File-format validation completed."
                                    )
                                }.onFailure {
                                    modelMessage = it.message ?: tr(
                                        "Зеркашии модели дилхоҳ ноком шуд.",
                                        "Не удалось загрузить выбранную модель.",
                                        "Custom model download failed."
                                    )
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !downloading && !isBusy && modelDownloadUrl.isNotBlank()
                ) {
                    Text(tr("Зеркашӣ ва илова кардани модел", "Скачать и добавить модель", "Download and add model"))
                }
                if (modelReady) {
                    TextButton(
                        onClick = {
                            runCatching {
                                val selected = activeModel ?: throw IllegalStateException("No local model is selected.")
                                modelManager.removeModel(selected)
                            }
                                .onSuccess {
                                    modelReady = modelManager.activeModel() != null
                                    refreshing++
                                    if (config.mode == AiRuntimeMode.LOCAL && !modelReady) config = config.copy(mode = AiRuntimeMode.API)
                                    modelMessage = tr("Модели маҳаллӣ нест карда шуд.", "Локальная модель удалена.", "Local model removed.")
                                }
                                .onFailure { modelMessage = it.message }
                        },
                        enabled = !downloading && !isBusy
                    ) {
                        Text(tr("Нест кардани модели интихобшуда", "Удалить выбранную модель", "Remove selected model"))
                    }
                }
                Text(
                    tr(
                        "Офлайн: .litertlm бо LiteRT-LM ва .gguf бо llama.cpp кор мекунанд. Ҳамаи файлҳои дастгиришавандаи насбшуда интихоб мешаванд; мувофиқати RAM тахминӣ аст ва муҳаррик ҳангоми боркунӣ формат ва меъмориро месанҷад. Барои кӯшиши модели дорои хатари баланд гузариши болоиро фаъол кунед. Идоракунии барномаҳо ва плагинҳо ҳоло ба API ниёз доранд.",
                        "Офлайн: .litertlm работает через LiteRT-LM, а .gguf — через llama.cpp. Все установленные файлы поддерживаемых форматов можно выбрать; оценка совместимости по ОЗУ приблизительная, а движок проверяет формат и архитектуру при загрузке. Для попытки запуска модели с высоким риском включите переключатель выше. Управление приложениями и плагины пока требуют API.",
                        "Offline: .litertlm runs through LiteRT-LM and .gguf through llama.cpp. Any installed model with a supported file format can be selected. RAM fit is an estimate; the runtime validates model format and architecture when loading. Enable the override above to attempt a high-risk model. Device control and plugins still require an API provider."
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
                        savedProviderProfiles = configStore.savedProviderProfiles()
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
