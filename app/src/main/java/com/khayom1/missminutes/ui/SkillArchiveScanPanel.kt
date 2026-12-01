package com.khayom1.missminutes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.khayom1.missminutes.skills.SkillArchiveScanResult
import com.khayom1.missminutes.skills.SkillArchiveScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SkillArchiveScanPanel(language: AppLanguage) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<SkillArchiveScanResult?>(null) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var readError by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedName = uri.lastPathSegment?.take(96) ?: "Selected ZIP"
            result = null
            readError = null
            scanning = true
            scope.launch {
                val scanned = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { SkillArchiveScanner.scan(it) }
                            ?: throw IllegalStateException("The selected archive could not be opened.")
                    }
                }
                scanned.onSuccess { result = it }
                    .onFailure { readError = "The selected archive could not be scanned safely." }
                scanning = false
            }
        }
    }
    val tajik = language == AppLanguage.Tajik
    val russian = language == AppLanguage.Russian
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                tajik -> "Санҷиши бехатарии Skill ZIP"
                russian -> "Проверка безопасности Skill ZIP"
                else -> "Skill ZIP security scan"
            },
            fontWeight = FontWeight.SemiBold
        )
        Text(
            when {
                tajik -> "Бойгонии ZIP танҳо дар худи телефон ва бо маҳдудияти ҳаҷм санҷида мешавад. Файлҳо кушода ё иҷро намешаванд."
                russian -> "ZIP проверяется локально с ограничениями размера. Файлы не извлекаются и не выполняются."
                else -> "ZIP archives are scanned locally with strict size limits. Files are not extracted or executed."
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Button(
            onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            enabled = !scanning,
            modifier = Modifier.testTag("skill_scan_choose")
        ) {
            Text(
                when {
                    scanning && tajik -> "Санҷиш идома дорад…"
                    scanning && russian -> "Проверка…"
                    scanning -> "Scanning…"
                    tajik -> "Интихоби ZIP ва санҷиш"
                    russian -> "Выбрать ZIP и проверить"
                    else -> "Choose ZIP and scan"
                }
            )
        }
        selectedName?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        readError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { scan ->
            Card(modifier = Modifier.fillMaxWidth().testTag("skill_scan_result")) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (scan.scanPassed) {
                            when {
                                tajik -> "Сканкунӣ гузашт"
                                russian -> "Сканирование пройдено"
                                else -> "Scan passed"
                            }
                        } else {
                            when {
                                tajik -> "Хатар ё файли санҷиданашуда ёфт шуд"
                                russian -> "Обнаружены риски или непроверенные файлы"
                                else -> "Risks or unscanned files found"
                            }
                        },
                        color = if (scan.scanPassed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("Files: ${scan.filesScanned} · Findings: ${scan.findings.size} · Unscanned: ${scan.unscannedEntries.size}")
                    scan.blockedReason?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    scan.findings.take(20).forEach { finding ->
                        Text("${finding.severity} · ${finding.ruleId} · ${finding.filePath}:${finding.line}", style = MaterialTheme.typography.bodySmall)
                        Text(finding.message, style = MaterialTheme.typography.bodySmall)
                    }
                    if (scan.findings.size > 20) Text("Additional findings omitted from this preview.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(
            when {
                tajik -> "Воридот ҳоло ғайрифаъол аст. Пеш аз фаъолсозӣ санҷиши provenance, integrity ва иҷозатҳои алоҳида лозим аст. Мундариҷаи сканшуда ҳеҷ гоҳ иҷро намешавад."
                russian -> "Импорт пока отключён. До включения необходимы проверки происхождения, целостности и отдельное подтверждение разрешений. Просканированное содержимое никогда не выполняется."
                else -> "Import remains disabled. Provenance, integrity and a separate permission review are required before enabling it. Scanned content is never executed."
            },
            modifier = Modifier.testTag("skill_import_disabled"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
