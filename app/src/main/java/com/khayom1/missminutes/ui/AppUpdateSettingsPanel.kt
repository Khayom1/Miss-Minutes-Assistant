package com.khayom1.missminutes.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.khayom1.missminutes.BuildConfig
import com.khayom1.missminutes.update.UpdateCheckResult
import com.khayom1.missminutes.update.UpdateInstallPermissionRequired
import com.khayom1.missminutes.update.UpdateInstaller
import com.khayom1.missminutes.update.UpdateRepository
import com.khayom1.missminutes.update.UpdateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class UpdatePanelState {
    Checking,
    Current,
    NoRelease,
    Available,
    Downloading,
    InstallPermission,
    WaitingForAndroid,
    Failed
}

@Composable
internal fun AppUpdateSettingsPanel(language: AppLanguage) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val repository = remember(appContext) { UpdateRepository(appContext) }
    val store = remember(appContext) { UpdateStore(appContext) }

    var update by remember { mutableStateOf(store.available(appContext)) }
    var state by remember {
        mutableStateOf(if (update == null) UpdatePanelState.Checking else UpdatePanelState.Available)
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    suspend fun checkForUpdates() {
        state = UpdatePanelState.Checking
        errorMessage = null
        when (val result = withContext(Dispatchers.IO) { repository.checkLatest() }) {
            is UpdateCheckResult.Available -> {
                update = result.manifest
                state = UpdatePanelState.Available
            }
            UpdateCheckResult.UpToDate -> {
                update = null
                state = UpdatePanelState.Current
            }
            UpdateCheckResult.NoRelease -> {
                update = null
                state = UpdatePanelState.NoRelease
            }
            is UpdateCheckResult.Failed -> {
                update = store.available(appContext)
                state = if (update == null) UpdatePanelState.Failed else UpdatePanelState.Available
                errorMessage = result.message
            }
        }
    }

    suspend fun downloadAndInstall() {
        val selected = update ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            state = UpdatePanelState.InstallPermission
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return
        }

        state = UpdatePanelState.Downloading
        errorMessage = null
        try {
            val apk = withContext(Dispatchers.IO) {
                repository.downloadAndVerify(selected)
            }
            withContext(Dispatchers.IO) {
                UpdateInstaller.install(appContext, apk)
            }
            state = UpdatePanelState.WaitingForAndroid
        } catch (error: Exception) {
            state = if (error is UpdateInstallPermissionRequired) {
                UpdatePanelState.InstallPermission
            } else {
                UpdatePanelState.Failed
            }
            errorMessage = error.message
        }
    }

    LaunchedEffect(Unit) {
        update = store.available(appContext)
        checkForUpdates()
    }

    val strings = when (language) {
        AppLanguage.Tajik -> listOf(
            "Навсозиҳои Miss Minutes",
            "Нусхаи насбшуда: ${BuildConfig.VERSION_NAME}",
            "Ҳамаи навсозиҳо аз нашри расмии GitHub гирифта мешаванд. Пеш аз насб APK, SHA-256, номи баста ва имзои рақамӣ санҷида мешаванд.",
            "Санҷиши навсозиҳо",
            "Зеркашӣ ва насб",
            "Нусхаи нав дастрас аст",
            "Пеш аз тасдиқи Android, Miss Minutes номи баста, versionCode, SHA-256 ва сертификати имзоро месанҷад. Нигоҳдории маълумот ҳанӯз бо насби версияи асосии бо калиди доимии релиз имзошуда санҷида нашудааст.",
            "Барнома нав аст. Навсозии навтар ёфт нашуд.",
            "Ҳоло ягон версияи расмӣ нашр нашудааст.",
            "Санҷиши навсозиҳо…",
            "APK зеркашӣ ва санҷида шуда истодааст…",
            "Ба Miss Minutes иҷозати насби барномаҳо дода нашудааст. Дар Android иҷозат диҳед ва ба ин саҳифа баргардед.",
            "Android акнун равзанаи тасдиқи насбро нишон медиҳад. Барои анҷом додани навсозӣ Install-ро интихоб кунед.",
            "Огоҳиномаҳои навсозӣ",
            "Иҷозат додан",
            "Хатои санҷиш ё насб"
        )
        AppLanguage.Russian -> listOf(
            "Обновления Miss Minutes",
            "Установленная версия: ${BuildConfig.VERSION_NAME}",
            "Обновления загружаются только из официального GitHub-релиза. Перед установкой проверяются APK, SHA-256, имя пакета и цифровая подпись.",
            "Проверить обновления",
            "Скачать и установить",
            "Доступна новая версия",
            "До подтверждения установки Android приложение проверяет имя пакета, versionCode, SHA-256 и сертификат подписи. Сохранение данных ещё не проверено на базовой установке, подписанной постоянным ключом релиза.",
            "Приложение обновлено. Более новой версии нет.",
            "Официальные версии пока не опубликованы.",
            "Проверка обновлений…",
            "Загрузка и проверка APK…",
            "Miss Minutes не разрешена установка приложений. Разрешите установку в Android и вернитесь на эту страницу.",
            "Android откроет системное подтверждение установки. Нажмите Install, чтобы завершить обновление.",
            "Уведомления об обновлениях",
            "Разрешить",
            "Ошибка проверки или установки"
        )
        AppLanguage.English -> listOf(
            "Miss Minutes updates",
            "Installed version: ${BuildConfig.VERSION_NAME}",
            "Updates are downloaded only from official GitHub releases. The APK, SHA-256, package name and signing certificate are verified before installation.",
            "Check for updates",
            "Download and install",
            "A new version is available",
            "Before Android asks you to confirm, Miss Minutes checks the package identity, version code, SHA-256 checksum, and signing certificate. Data preservation has not yet been validated with a permanent-key release installed as the baseline.",
            "The app is up to date. No newer version was found.",
            "No official release has been published yet.",
            "Checking for updates…",
            "Downloading and verifying the APK…",
            "Miss Minutes cannot install apps yet. Allow this app to install packages in Android settings, then return here.",
            "Android will now show its installation confirmation. Select Install to complete the update.",
            "Update notifications",
            "Allow",
            "Update check or installation failed"
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth().testTag("app_update_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(strings[0], style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(strings[1], style = MaterialTheme.typography.bodyMedium)
            Text(
                strings[2],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (state) {
                UpdatePanelState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(strings[9], modifier = Modifier.padding(start = 10.dp))
                }
                UpdatePanelState.Current -> Text(strings[7], color = MaterialTheme.colorScheme.primary)
                UpdatePanelState.NoRelease -> Text(strings[8], color = MaterialTheme.colorScheme.onSurfaceVariant)
                UpdatePanelState.Available -> {
                    Text(
                        "${strings[5]} · ${update?.versionName.orEmpty()}",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!update?.releaseNotes.isNullOrBlank()) {
                        Text(update!!.releaseNotes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                UpdatePanelState.Downloading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(strings[10], modifier = Modifier.padding(start = 10.dp))
                }
                UpdatePanelState.InstallPermission -> Text(strings[11], color = MaterialTheme.colorScheme.error)
                UpdatePanelState.WaitingForAndroid -> Text(strings[12], color = MaterialTheme.colorScheme.primary)
                UpdatePanelState.Failed -> Text(
                    errorMessage ?: strings[15],
                    color = MaterialTheme.colorScheme.error
                )
            }

            Text(
                strings[6],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { scope.launch { checkForUpdates() } },
                    enabled = state != UpdatePanelState.Checking && state != UpdatePanelState.Downloading,
                    modifier = Modifier.weight(1f).testTag("update_check_now")
                ) {
                    Text(strings[3])
                }
                if (update != null) {
                    Button(
                        onClick = { scope.launch { downloadAndInstall() } },
                        enabled = state != UpdatePanelState.Checking && state != UpdatePanelState.Downloading,
                        modifier = Modifier.weight(1f).testTag("update_install")
                    ) {
                        Text(strings[4])
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(strings[13], modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(
                        onClick = {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        modifier = Modifier.testTag("update_notification_permission")
                    ) {
                        Text(strings[14])
                    }
                }
            }
        }
    }
}
