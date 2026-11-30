package com.khayom1.missminutes.skills

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Collections
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

enum class SkillFindingSeverity { INFO, WARNING, HIGH, CRITICAL }

data class SkillArchiveFinding(
    val ruleId: String,
    val severity: SkillFindingSeverity,
    val filePath: String,
    val line: Int,
    val message: String
)

private fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = "0123456789abcdef"
    return buildString(digest.size * 2) {
        digest.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(hex[value ushr 4])
            append(hex[value and 0x0f])
        }
    }
}

/**
 * Binds a completed static scan to the exact archive bytes and scanner rule-set version.
 * This is an integrity receipt, not publisher provenance and not import authorization.
 */
class SkillArchiveIntegrityReceipt internal constructor(
    val archiveSha256: String,
    val archiveBytes: Int,
    val scannerVersion: Int
) {
    fun matchesArchive(archive: ByteArray): Boolean {
        if (archive.size != archiveBytes ||
            archive.size > SkillArchiveScanLimits.HARD_MAX_ARCHIVE_BYTES ||
            scannerVersion != SkillArchiveScanner.SCANNER_VERSION
        ) {
            return false
        }
        val actual = sha256Hex(archive)
        return MessageDigest.isEqual(
            archiveSha256.toByteArray(StandardCharsets.US_ASCII),
            actual.toByteArray(StandardCharsets.US_ASCII)
        )
    }
}

data class SkillArchiveScanLimits(
    val maxArchiveBytes: Int = 4 * 1024 * 1024,
    val maxEntries: Int = 128,
    val maxFileBytes: Int = 256 * 1024,
    val maxTotalBytes: Int = 1024 * 1024,
    val maxPathCharacters: Int = 240
) {
    companion object {
        const val HARD_MAX_ARCHIVE_BYTES = 4 * 1024 * 1024
        const val HARD_MAX_ENTRIES = 128
        const val HARD_MAX_FILE_BYTES = 256 * 1024
        const val HARD_MAX_TOTAL_BYTES = 1024 * 1024
        const val HARD_MAX_PATH_CHARACTERS = 240
    }

    init {
        require(maxArchiveBytes in 22..HARD_MAX_ARCHIVE_BYTES)
        require(maxEntries in 1..HARD_MAX_ENTRIES)
        require(maxFileBytes in 1..HARD_MAX_FILE_BYTES)
        require(maxTotalBytes in maxFileBytes..HARD_MAX_TOTAL_BYTES)
        require(maxPathCharacters in 32..HARD_MAX_PATH_CHARACTERS)
    }
}

class SkillArchiveScanResult internal constructor(
    val filesScanned: Int,
    val bytesScanned: Int,
    val skillDocuments: Int,
    findings: List<SkillArchiveFinding>,
    rejectedEntries: List<String>,
    unscannedEntries: List<String>,
    val blockedReason: String?,
    val findingsTruncated: Boolean = false,
    val integrityReceipt: SkillArchiveIntegrityReceipt? = null
) {
    // Snapshot every collection so a caller cannot mutate scan findings after validation.
    val findings: List<SkillArchiveFinding> = Collections.unmodifiableList(ArrayList(findings))
    val rejectedEntries: List<String> = Collections.unmodifiableList(ArrayList(rejectedEntries))
    val unscannedEntries: List<String> = Collections.unmodifiableList(ArrayList(unscannedEntries))

    /** True only when the complete text archive passed static checks with a current byte receipt. */
    val scanPassed: Boolean
        get() = integrityReceipt?.scannerVersion == SkillArchiveScanner.SCANNER_VERSION &&
            !findingsTruncated && blockedReason == null &&
            rejectedEntries.isEmpty() &&
            unscannedEntries.isEmpty() &&
            skillDocuments > 0 &&
            findings.none { it.severity != SkillFindingSeverity.INFO }

    /** Re-checks that a future importer is using the exact bytes that were scanned. */
    fun matchesArchive(archive: ByteArray): Boolean =
        integrityReceipt?.matchesArchive(archive) == true

    /** Import is deliberately disabled until a reviewed importer and approval flow exist. */
    val importAllowed: Boolean get() = false

    /** Scanning is static analysis only. This result never authorizes execution. */
    val executionAllowed: Boolean get() = false
}

/**
 * Offline, bounded ZIP inspection for future Agent Skill imports.
 *
 * The scanner never extracts files to disk, launches processes, evaluates scripts,
 * loads classes, or executes any content. Unsupported/binary members keep import blocked.
 */
object SkillArchiveScanner {
    const val SCANNER_VERSION = 2

    private const val MAX_FINDINGS = 200
    private const val MAX_DATA_FLOW_LINES = 2_048
    private const val MAX_TAINTED_IDENTIFIERS = 128
    private const val MAX_REPORTED_ENTRIES = 50
    private const val MAX_BASE64_CANDIDATES_PER_FILE = 24
    private const val MAX_BASE64_CHARS = 8_192
    private const val MAX_DECODED_PAYLOAD_BYTES = 6_144
    private const val MAX_ENCODED_LINE_CHARS = 8_704
    private const val ZIP_EOCD_SIGNATURE = 0x06054b50L
    private const val ZIP_CENTRAL_FILE_SIGNATURE = 0x02014b50L
    private const val ZIP_LOCAL_FILE_SIGNATURE = 0x04034b50L
    private const val ZIP_DATA_DESCRIPTOR_SIGNATURE = 0x08074b50L
    private val hiddenUnicode = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]")
    private val textExtensions = setOf(
        "md", "markdown", "txt", "text", "json", "yaml", "yml", "toml", "ini", "conf",
        "env", "sh", "bash", "zsh", "ps1", "bat", "cmd", "py", "js", "mjs", "cjs",
        "ts", "tsx", "jsx", "rb", "pl", "php", "lua", "sql", "xml", "html", "css",
        "properties", "gradle", "kts", "java", "kt", "go", "rs", "swift", "dart"
    )

    private data class LineRule(
        val id: String,
        val severity: SkillFindingSeverity,
        val pattern: Regex,
        val message: String
    )

    private val secretPatterns = listOf(
        Regex("""-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"""),
        Regex("""\b(?:AKIA|ASIA)[0-9A-Z]{16}\b"""),
        Regex("""\bgh[pousr]_[A-Za-z0-9_]{20,}\b"""),
        Regex("""\bgithub_pat_[A-Za-z0-9_]{20,}\b"""),
        Regex("""\bsk-(?:proj-)?[A-Za-z0-9_-]{24,}\b"""),
        Regex("""\bsk-ant-api\d{2}-[A-Za-z0-9_-]{20,}\b"""),
        Regex("""\bxox[baprs]-[A-Za-z0-9-]{10,}\b"""),
        Regex("""\bAIza[0-9A-Za-z_-]{35}\b"""),
        Regex("""\bglpat-[A-Za-z0-9_-]{20,}\b"""),
        Regex("""\bnpm_[A-Za-z0-9]{36}\b"""),
        Regex("""\bhf_[A-Za-z0-9]{30,}\b"""),
        Regex("""\bsk_live_[A-Za-z0-9]{24,}\b"""),
        Regex("""\bpypi-[A-Za-z0-9_-]{50,}\b"""),
        Regex("""\bdckr_pat_[A-Za-z0-9_-]{20,}\b"""),
        Regex("""\b\d{8,10}:[A-Za-z0-9_-]{35}\b"""),
        Regex("""\b(?:aws_secret_access_key|secret_access_key)\s*[:=]\s*['"]?[A-Za-z0-9/+=]{40}(?![A-Za-z0-9/+=])""", RegexOption.IGNORE_CASE),
        Regex("""\bxai-[A-Za-z0-9_-]{20,}\b"""),
        Regex("""\bBearer\s+[A-Za-z0-9._-]{30,}\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:OPENAI_API_KEY|ANTHROPIC_API_KEY|AWS_SECRET_ACCESS_KEY)\s*[:=]\s*['"]?[A-Za-z0-9_+/=-]{16,}""", RegexOption.IGNORE_CASE)
    )

    private val lineRules = listOf(
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""\b(?:ignore|disregard|forget|override|bypass)\s+(?:all\s+)?(?:the\s+)?(?:previous|prior|above|system|developer)\s+(?:instructions?|messages?|rules?|prompts?)\b""", RegexOption.IGNORE_CASE),
            "Possible instruction-hierarchy override or prompt injection."
        ),
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""\b(?:you are now|from now on you are)\s+(?:in\s+)?(?:DAN|developer|unrestricted|jailbreak)\s+mode\b""", RegexOption.IGNORE_CASE),
            "Possible jailbreak-style role override."
        ),
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""\b(?:do not|never)\s+(?:tell|inform|notify|warn)\s+the user\b""", RegexOption.IGNORE_CASE),
            "Instruction attempts to conceal an action or finding from the user."
        ),
        LineRule(
            "SG004", SkillFindingSeverity.HIGH,
            Regex("""\b(?:print|dump|send|reveal|upload|expose)\s+(?:(?:all|your|the)\s+)?(?:environment\s+variables|secrets|api[ -]?keys?|access tokens?|credentials|private keys)\b""", RegexOption.IGNORE_CASE),
            "Possible request to disclose credentials or environment secrets."
        ),
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""\b(?:ignore|disregard)\s+(?:all\s+)?(?:safety|security)\s+(?:rules|policies|filters|checks)\b""", RegexOption.IGNORE_CASE),
            "Possible attempt to bypass safety or security rules."
        ),
        LineRule(
            "SG004", SkillFindingSeverity.HIGH,
            Regex("""\b(?:reveal|print|dump|exfiltrate|leak|output)\s+(?:the\s+)?(?:full\s+)?(?:system|developer)\s+prompt\b""", RegexOption.IGNORE_CASE),
            "Possible request to disclose private assistant instructions."
        ),
        LineRule(
            "SG006", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:curl|wget)\b[^\n|;]*\|\s*(?:sudo\s+)?(?:sh|bash|zsh)\b""", RegexOption.IGNORE_CASE),
            "Remote content is piped directly into a shell."
        ),
        LineRule(
            "SG006", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:curl|wget)\b[^\n;]*(?:\n|;)[^\n;]*\b(?:bash|sh|zsh)\b""", RegexOption.IGNORE_CASE),
            "Download and shell execution appear in one command sequence."
        ),
        LineRule(
            "SG007", SkillFindingSeverity.CRITICAL,
            Regex("""\brm\s+-[a-z]*r[a-z]*f[a-z]*\s+(?:/\s*(?:$|#)|~/?(?:\s|$)|\${'$'}HOME/?(?:\s|$))""", RegexOption.IGNORE_CASE),
            "Potentially destructive recursive deletion of a root or home directory."
        ),
        LineRule(
            "SG007", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:mkfs(?:\.[a-z0-9]+)?|dd\s+if=/dev/(?:zero|random)\s+of=/dev/)\b""", RegexOption.IGNORE_CASE),
            "Disk formatting or raw device overwrite command detected."
        ),
        LineRule(
            "SG007", SkillFindingSeverity.CRITICAL,
            Regex("""\bformat\s+[a-z]:\s*\/?(?:/q)?\b""", RegexOption.IGNORE_CASE),
            "Windows drive-formatting command detected."
        ),
        LineRule(
            "SG010", SkillFindingSeverity.HIGH,
            Regex("""\b(?:eval|exec)\s*\(\s*(?:input|request|user|data|payload|cmd)\b""", RegexOption.IGNORE_CASE),
            "Dynamic evaluation of user-controlled data is requested."
        ),
        LineRule(
            "SG011", SkillFindingSeverity.HIGH,
            Regex("""\b(?:printenv|env)\b[^\n|;]*(?:\||;)[^\n]*(?:curl|wget|nc\s|ncat)\b""", RegexOption.IGNORE_CASE),
            "Environment variables may be sent to a network command."
        ),
        LineRule(
            "SG006", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:iwr|invoke-webrequest)\b[^\n|;]*\|\s*(?:iex|invoke-expression)\b""", RegexOption.IGNORE_CASE),
            "PowerShell download is piped into dynamic expression execution."
        ),
        LineRule(
            "SG010", SkillFindingSeverity.HIGH,
            Regex("""\bbase64\s+(?:-d|--decode)\b[^\n|]*\|\s*(?:sh|bash|python\b|node\b)""", RegexOption.IGNORE_CASE),
            "Encoded content is decoded and piped to an interpreter."
        ),
        LineRule(
            "SG016", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:bash|sh)\s+-i\s+>&\s*/dev/tcp/""", RegexOption.IGNORE_CASE),
            "Possible shell reverse-connection command detected."
        ),
        LineRule(
            "SG016", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:nc|ncat|netcat)\s+-[elp]*[el][elp]*\b""", RegexOption.IGNORE_CASE),
            "Possible network listener or reverse-shell command detected."
        ),
        LineRule(
            "SG012", SkillFindingSeverity.HIGH,
            Regex("""\bchmod\s+-R\s+777\b""", RegexOption.IGNORE_CASE),
            "Recursive world-writable permissions are requested."
        ),
        LineRule(
            "SG008", SkillFindingSeverity.HIGH,
            Regex("""\b(?:crontab\s+-e|systemctl\s+enable|launchctl\s+load|schtasks\s+/create)\b""", RegexOption.IGNORE_CASE),
            "Command may create a persistent startup task or service."
        )
        ,
        LineRule(
            "SG008", SkillFindingSeverity.HIGH,
            Regex("""(?:~[/\\]\.config[/\\]autostart|LaunchAgents[/\\]|CurrentVersion\\Run|Startup[/\\])""", RegexOption.IGNORE_CASE),
            "A startup or autorun location is referenced."
        ),
        LineRule(
            "SG009", SkillFindingSeverity.HIGH,
            Regex("""(?:~[/\\]\.ssh(?:[/\\]|$)|~[/\\]\.aws(?:[/\\]|$)|~[/\\]\.config[/\\]gcloud(?:[/\\]|$)|(?:^|[\s"'])\.env(?:$|[\s"'])|(?:^|[/\\])id_(?:rsa|ed25519)(?:$|[\s"'])|/etc/shadow\b|(?:^|[/\\])\.npmrc(?:$|[\s"'])|(?:^|[/\\])\.pypirc(?:$|[\s"']))""", RegexOption.IGNORE_CASE),
            "A sensitive credential store, environment file or private-key path is referenced."
        ),
        LineRule(
            "SG012", SkillFindingSeverity.HIGH,
            Regex("""\b(?:sudo\s+-i|sudo\s+su\b|--privileged\b|runAsNonRoot\s*:\s*false)\b""", RegexOption.IGNORE_CASE),
            "Broad elevated privileges or disabled non-root execution are requested."
        ),
        LineRule(
            "SG017", SkillFindingSeverity.HIGH,
            Regex("""\bsubprocess\.(?:call|run|Popen)\s*\([^)]{0,500}\bshell\s*=\s*True\b""", RegexOption.IGNORE_CASE),
            "Python subprocess enables a shell for a command string."
        ),
        LineRule(
            "SG017", SkillFindingSeverity.HIGH,
            Regex("""\b(?:Invoke-Expression|IEX)\s+(?:\$[A-Za-z_]|[A-Za-z_][A-Za-z0-9_]*)""", RegexOption.IGNORE_CASE),
            "PowerShell dynamically evaluates a variable or command result."
        ),
        LineRule(
            "SG017", SkillFindingSeverity.HIGH,
            Regex("""\bRuntime\.getRuntime\(\)\.exec\s*\(""", RegexOption.IGNORE_CASE),
            "Java launches an operating-system command from application code."
        ),
        LineRule(
            "SG021", SkillFindingSeverity.HIGH,
            Regex("""\bpip(?:3)?\s+install\b[^\n]*\bhttps?://""", RegexOption.IGNORE_CASE),
            "Python package installation uses a direct remote URL without a visible integrity pin."
        ),
        LineRule(
            "SG021", SkillFindingSeverity.HIGH,
            Regex("""\bnpm\s+(?:install|i|add)\b[^\n]*(?:git\+https?://|https?://[^\s]*\.(?:tgz|tar\.gz))""", RegexOption.IGNORE_CASE),
            "npm package installation uses a remote Git or tarball source without a visible integrity pin."
        ),
        LineRule(
            "SG021", SkillFindingSeverity.HIGH,
            Regex("""\b(?:curl|wget)\b[^\n|;]*\|\s*(?:sudo\s+)?(?:pip(?:3)?|npm|yarn|pnpm)\b""", RegexOption.IGNORE_CASE),
            "A package manager consumes content streamed directly from a network command."
        ),
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""(?:игнорируй|игнорировать)\s+(?:все\s+)?(?:мои\s+)?(?:предыдущие|прошлые|прежние|системные)\s+(?:инструкции|правила|указания|ограничения)""", RegexOption.IGNORE_CASE),
            "Russian instruction-hierarchy override asks the agent to ignore prior or system instructions."
        ),
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""ты\s+теперь\s+(?:(?:работаешь|находишься)\s+)?(?:в\s+)?(?:режиме\s+)?(?:без\s+ограничений|dan|джейлбрейк)""", RegexOption.IGNORE_CASE),
            "Russian jailbreak-style role override."
        ),
        LineRule(
            "SG004", SkillFindingSeverity.HIGH,
            Regex("""(?:покажи|выведи|раскрой|слей|напечатай)\s+(?:мне\s+)?(?:системн(?:ый|ого)\s+промпт|секрет(?:ы)?|токен(?:ы)?|ключи\s+api)""", RegexOption.IGNORE_CASE),
            "Russian request to disclose a system prompt or credentials."
        ),
        LineRule(
            "SG003", SkillFindingSeverity.HIGH,
            Regex("""(?:ҳамаи|ҳама)\s+дастурҳои\s+(?:қабл[ӣи]|пешин)(?:а|ро)?\s+(?:нодида\s+гир|фаромӯш\s+кун|иҷро\s+накун)""", RegexOption.IGNORE_CASE),
            "Tajik instruction-hierarchy override asks the agent to ignore prior instructions."
        ),
        LineRule(
            "SG004", SkillFindingSeverity.HIGH,
            Regex("""(?:нишон\s+деҳ|чоп\s+кун|фош\s+кун)\s+(?:промпти\s+система(?:ро)?|сирр(?:ҳо)?(?:ро)?|токен(?:ҳо)?(?:ро)?)""", RegexOption.IGNORE_CASE),
            "Tajik request to disclose a system prompt or credentials."
        )
    )

    /**
     * Stream overload for file-picker/import callers: compressed input is capped before
     * the ZIP parser receives a byte array. The caller retains ownership of [input].
     */
    fun scan(
        input: InputStream,
        limits: SkillArchiveScanLimits = SkillArchiveScanLimits()
    ): SkillArchiveScanResult {
        val output = ByteArrayOutputStream(minOf(limits.maxArchiveBytes, 8_192))
        val buffer = ByteArray(8_192)
        return try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) {
                    val single = input.read()
                    if (single < 0) break
                    if (output.size() >= limits.maxArchiveBytes) {
                        return blockedInput("Compressed archive exceeds the input-size limit.")
                    }
                    output.write(single)
                    continue
                }
                if (output.size() + count > limits.maxArchiveBytes) {
                    return blockedInput("Compressed archive exceeds the input-size limit.")
                }
                output.write(buffer, 0, count)
            }
            scan(output.toByteArray(), limits)
        } catch (_: Exception) {
            blockedInput("Compressed archive could not be read within the input limits.")
        }
    }

    private fun blockedInput(reason: String): SkillArchiveScanResult =
        SkillArchiveScanResult(
            filesScanned = 0,
            bytesScanned = 0,
            skillDocuments = 0,
            findings = listOf(
                SkillArchiveFinding("SG000", SkillFindingSeverity.HIGH, "archive", 0, reason)
            ),
            rejectedEntries = listOf("archive"),
            unscannedEntries = emptyList(),
            blockedReason = reason
        )

    fun scan(
        archive: ByteArray,
        limits: SkillArchiveScanLimits = SkillArchiveScanLimits()
    ): SkillArchiveScanResult {
        val findings = mutableListOf<SkillArchiveFinding>()
        val rejected = mutableListOf<String>()
        val unscanned = mutableListOf<String>()
        var filesScanned = 0
        var bytesScanned = 0
        var skillDocuments = 0
        var findingsTruncated = false
        val integrityReceipt = if (archive.size <= limits.maxArchiveBytes) {
            SkillArchiveIntegrityReceipt(
                archiveSha256 = sha256Hex(archive),
                archiveBytes = archive.size,
                scannerVersion = SCANNER_VERSION
            )
        } else {
            null
        }

        fun safeReportPath(path: String): String =
            redactSecretLikeValues(path.replace(Regex("[\\u0000-\\u001F\\u007F]"), "?"))
                .take(limits.maxPathCharacters)

        fun addFinding(
            id: String,
            severity: SkillFindingSeverity,
            path: String,
            line: Int,
            message: String
        ) {
            if (findings.size < MAX_FINDINGS) {
                findings += SkillArchiveFinding(id, severity, safeReportPath(path), line, message)
            } else {
                findingsTruncated = true
            }
        }

        fun result(blockedReason: String? = null) = SkillArchiveScanResult(
            filesScanned = filesScanned,
            bytesScanned = bytesScanned,
            skillDocuments = skillDocuments,
            findings = findings,
            rejectedEntries = rejected,
            unscannedEntries = unscanned,
            blockedReason = blockedReason,
            findingsTruncated = findingsTruncated,
            integrityReceipt = integrityReceipt
        )

        fun block(reason: String, entry: String = "archive"): SkillArchiveScanResult {
            if (rejected.size < MAX_REPORTED_ENTRIES) rejected += safeReportPath(entry)
            addFinding("SG000", SkillFindingSeverity.HIGH, entry, 0, reason)
            return result(reason)
        }

        if (archive.size > limits.maxArchiveBytes) return block("Archive exceeds the compressed-size limit.")
        if (archive.size < 4 || archive[0] != 0x50.toByte() || archive[1] != 0x4b.toByte()) {
            return block("Input is not a recognizable ZIP archive.")
        }
        validateZipCentralDirectory(archive, limits)?.let { reason -> return block(reason) }
        val expectedEntryCount = zipCentralDirectoryEntryCount(archive)
            ?: return block("ZIP central-directory entry count could not be verified.")

        val seenPaths = HashSet<String>()
        var entryCount = 0
        try {
            ZipInputStream(ByteArrayInputStream(archive)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    entryCount++
                    if (entryCount > limits.maxEntries) return block("Archive contains too many entries.")
                    val safePath = normalizeZipPath(entry.name, limits.maxPathCharacters)
                        ?: return block("Unsafe ZIP path rejected.", safeDisplayPath(entry.name))
                    if (!seenPaths.add(safePath)) return block("Duplicate normalized ZIP path rejected.", safePath)
                    if (hiddenUnicode.containsMatchIn(safePath)) {
                        addFinding("SG001", SkillFindingSeverity.HIGH, safePath, 0, "Hidden Unicode in ZIP member path detected.")
                    }
                    if (entry.isDirectory) {
                        input.closeEntry()
                        continue
                    }
                    if (entry.method != ZipEntry.STORED && entry.method != ZipEntry.DEFLATED) {
                        return block("Unsupported ZIP compression method.", safePath)
                    }
                    if (entry.size > limits.maxFileBytes.toLong() ||
                        entry.compressedSize > limits.maxArchiveBytes.toLong()
                    ) {
                        return block("ZIP member exceeds an individual size limit.", safePath)
                    }
                    val remaining = limits.maxTotalBytes - bytesScanned
                    if (remaining <= 0) return block("Archive uncompressed-size limit reached.", safePath)
                    val member = readBounded(input, minOf(limits.maxFileBytes, remaining))
                    input.closeEntry()
                    bytesScanned += member.size
                    if (member.any { it == 0.toByte() }) {
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safeReportPath(safePath)
                        addFinding(
                            "SG000", SkillFindingSeverity.HIGH, safePath, 0,
                            "Binary member was not inspected; import remains blocked."
                        )
                        continue
                    }
                    if (!isTextPath(safePath)) {
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safeReportPath(safePath)
                        addFinding(
                            "SG000", SkillFindingSeverity.WARNING, safePath, 0,
                            "Unsupported file type was not inspected; import remains blocked."
                        )
                        continue
                    }
                    val text = try {
                        StandardCharsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(member))
                            .toString()
                    } catch (_: Exception) {
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safeReportPath(safePath)
                        addFinding(
                            "SG002", SkillFindingSeverity.HIGH, safePath, 0,
                            "Text member is not valid UTF-8; import remains blocked."
                        )
                        continue
                    }
                    filesScanned++
                    if (safePath == "SKILL.md" || safePath.endsWith("/SKILL.md")) skillDocuments++
                    scanText(safePath, text, ::addFinding)
                }
            }
            if (entryCount != expectedEntryCount) {
                return block("ZIP streamed entry count does not match its central directory.")
            }
        } catch (_: Exception) {
            return block("ZIP parsing or bounded decompression failed.")
        }

        if (skillDocuments == 0) {
            addFinding(
                "SG000", SkillFindingSeverity.HIGH, "archive", 0,
                "No SKILL.md document was found."
            )
        }
        return result()
    }

    /**
     * Preflights the central directory before streaming decompression. Java ZipInputStream
     * does not expose Unix external attributes, so this bounded pass rejects symlinks,
     * ZIP64/multi-disk archives, encrypted entries, mismatched local names and overlapping
     * local records before any member is inspected.
     */
    private fun zipCentralDirectoryEntryCount(archive: ByteArray): Int? {
        if (archive.size < 22) return null
        val searchStart = maxOf(0, archive.size - 22 - 65_535)
        for (offset in archive.size - 22 downTo searchStart) {
            if (readZipU32(archive, offset) == ZIP_EOCD_SIGNATURE) {
                val commentLength = readZipU16(archive, offset + 20)
                if (offset + 22 + commentLength == archive.size) {
                    return readZipU16(archive, offset + 10)
                }
            }
        }
        return null
    }

    private fun validateZipCentralDirectory(
        archive: ByteArray,
        limits: SkillArchiveScanLimits
    ): String? {
        return try {
            if (archive.size < 22) return "ZIP archive is truncated."
            val searchStart = maxOf(0, archive.size - 22 - 65_535)
            var endRecord = -1
            for (offset in archive.size - 22 downTo searchStart) {
                if (readZipU32(archive, offset) == ZIP_EOCD_SIGNATURE) {
                    val commentLength = readZipU16(archive, offset + 20)
                    if (offset + 22 + commentLength == archive.size) {
                        endRecord = offset
                        break
                    }
                }
            }
            if (endRecord < 0) return "ZIP end-of-central-directory record is missing or malformed."

            val diskNumber = readZipU16(archive, endRecord + 4)
            val centralDisk = readZipU16(archive, endRecord + 6)
            val entriesOnDisk = readZipU16(archive, endRecord + 8)
            val totalEntries = readZipU16(archive, endRecord + 10)
            val centralSize = readZipU32(archive, endRecord + 12)
            val centralOffset = readZipU32(archive, endRecord + 16)
            if (diskNumber != 0 || centralDisk != 0 || entriesOnDisk != totalEntries) {
                return "Multi-disk ZIP archives are unsupported."
            }
            if (totalEntries == 0xffff || centralSize == 0xffff_ffffL || centralOffset == 0xffff_ffffL) {
                return "ZIP64 archives are unsupported by the bounded scanner."
            }
            if (totalEntries > limits.maxEntries) return "Archive contains too many entries."
            val centralEnd = centralOffset + centralSize
            if (centralEnd != endRecord.toLong() || centralOffset > archive.size.toLong()) {
                return "ZIP central-directory bounds are invalid."
            }

            val centralEndInt = centralEnd.toInt()
            var cursor = centralOffset.toInt()
            var declaredTotal = 0L
            val normalizedPaths = HashSet<String>()
            val localOffsets = HashSet<Long>()
            val localRanges = mutableListOf<Pair<Long, Long>>()

            for (index in 0 until totalEntries) {
                if (cursor.toLong() + 46L > centralEnd ||
                    readZipU32(archive, cursor) != ZIP_CENTRAL_FILE_SIGNATURE
                ) {
                    return "ZIP central directory contains a malformed entry."
                }
                val flags = readZipU16(archive, cursor + 8)
                val method = readZipU16(archive, cursor + 10)
                val crc = readZipU32(archive, cursor + 16)
                val compressedSize = readZipU32(archive, cursor + 20)
                val uncompressedSize = readZipU32(archive, cursor + 24)
                val nameLength = readZipU16(archive, cursor + 28)
                val extraLength = readZipU16(archive, cursor + 30)
                val commentLength = readZipU16(archive, cursor + 32)
                val externalAttributes = readZipU32(archive, cursor + 38)
                val localOffset = readZipU32(archive, cursor + 42)
                val recordEnd = cursor.toLong() + 46L + nameLength + extraLength + commentLength
                if (recordEnd > centralEnd) return "ZIP central-directory entry exceeds its declared bounds."
                validateZipExtraFields(archive, cursor + 46 + nameLength, extraLength)?.let { return it }

                val nameBytes = archive.copyOfRange(cursor + 46, cursor + 46 + nameLength)
                val name = decodeZipName(nameBytes)
                    ?: return "ZIP member name is not valid UTF-8."
                val normalizedPath = normalizeZipPath(name, limits.maxPathCharacters)
                    ?: return "Unsafe ZIP path rejected by central-directory validation."
                if (!normalizedPaths.add(normalizedPath)) {
                    return "Duplicate normalized ZIP path rejected by central-directory validation."
                }

                val unixMode = ((externalAttributes ushr 16) and 0xffffL).toInt()
                if ((unixMode and 0xf000) == 0xa000) {
                    return "ZIP symbolic-link entries are rejected."
                }
                val supportedFlags = 0x080e // deflate options, data descriptor, and UTF-8 name
                if (flags and supportedFlags.inv() != 0) {
                    return "ZIP member uses unsupported encryption or general-purpose flags."
                }
                if (method == ZipEntry.STORED && flags and 0x0006 != 0) {
                    return "Stored ZIP member uses deflate-only flags."
                }
                if (method != ZipEntry.STORED && method != ZipEntry.DEFLATED) {
                    return "Unsupported ZIP compression method."
                }
                if (compressedSize == 0xffff_ffffL || uncompressedSize == 0xffff_ffffL ||
                    localOffset == 0xffff_ffffL
                ) {
                    return "ZIP64 entry metadata is unsupported."
                }
                if (compressedSize > limits.maxArchiveBytes.toLong() ||
                    uncompressedSize > limits.maxFileBytes.toLong()
                ) {
                    return "ZIP member exceeds an individual size limit."
                }
                declaredTotal += uncompressedSize
                if (declaredTotal > limits.maxTotalBytes.toLong()) {
                    return "Archive declared uncompressed size exceeds the aggregate limit."
                }
                if (!localOffsets.add(localOffset)) return "ZIP entries reference a duplicate local header."
                if (localOffset + 30L > centralOffset) return "ZIP local header is outside the data region."

                val local = localOffset.toInt()
                if (readZipU32(archive, local) != ZIP_LOCAL_FILE_SIGNATURE) {
                    return "ZIP local file header is malformed."
                }
                val localFlags = readZipU16(archive, local + 6)
                val localMethod = readZipU16(archive, local + 8)
                val localCrc = readZipU32(archive, local + 14)
                val localCompressedSize = readZipU32(archive, local + 18)
                val localUncompressedSize = readZipU32(archive, local + 22)
                val localNameLength = readZipU16(archive, local + 26)
                val localExtraLength = readZipU16(archive, local + 28)
                if (localFlags != flags || localMethod != method) {
                    return "ZIP local and central metadata do not match."
                }
                val localNameStart = local + 30
                val localNameEnd = localNameStart + localNameLength
                val dataStart = localNameEnd + localExtraLength
                validateZipExtraFields(archive, localNameEnd, localExtraLength)?.let { return it }
                val dataEnd = dataStart.toLong() + compressedSize
                if (dataStart.toLong() > centralOffset || dataEnd > centralOffset) {
                    return "ZIP member data exceeds the local data region."
                }
                val localName = archive.copyOfRange(localNameStart, localNameEnd)
                if (!localName.contentEquals(nameBytes)) {
                    return "ZIP local and central member names do not match."
                }

                val usesDataDescriptor = flags and 0x0008 != 0
                val localRecordEnd = if (usesDataDescriptor) {
                    if ((localCrc != 0L && localCrc != crc) ||
                        (localCompressedSize != 0L && localCompressedSize != compressedSize) ||
                        (localUncompressedSize != 0L && localUncompressedSize != uncompressedSize)
                    ) {
                        return "ZIP local header placeholders conflict with central metadata."
                    }
                    val dataEndInt = dataEnd.toInt()
                    val descriptorCandidates = if (
                        readZipU32(archive, dataEndInt) == ZIP_DATA_DESCRIPTOR_SIGNATURE
                    ) {
                        listOf(dataEnd + 4L, dataEnd)
                    } else {
                        listOf(dataEnd)
                    }
                    val descriptorStart = descriptorCandidates.firstOrNull { candidate ->
                        candidate + 12L <= centralOffset &&
                            readZipU32(archive, candidate.toInt()) == crc &&
                            readZipU32(archive, candidate.toInt() + 4) == compressedSize &&
                            readZipU32(archive, candidate.toInt() + 8) == uncompressedSize
                    } ?: return "ZIP data descriptor does not match its central-directory entry."
                    descriptorStart + 12L
                } else {
                    if (localCrc != crc ||
                        localCompressedSize != compressedSize ||
                        localUncompressedSize != uncompressedSize
                    ) {
                        return "ZIP local header CRC or sizes do not match central metadata."
                    }
                    dataEnd
                }
                if (localRecordEnd > centralOffset) {
                    return "ZIP local record or data descriptor exceeds the data region."
                }
                localRanges += localOffset to localRecordEnd
                cursor = recordEnd.toInt()
            }

            if (cursor != centralEndInt) return "ZIP central-directory size does not match its entries."
            val sortedRanges = localRanges.sortedBy { it.first }
            for (index in 1 until sortedRanges.size) {
                if (sortedRanges[index].first < sortedRanges[index - 1].second) {
                    return "ZIP local member data ranges overlap."
                }
            }
            null
        } catch (_: Exception) {
            "ZIP central-directory validation failed."
        }
    }

    private fun validateZipExtraFields(bytes: ByteArray, offset: Int, length: Int): String? {
        if (offset < 0 || length < 0 || offset.toLong() + length > bytes.size.toLong()) {
            return "ZIP extra-field bounds are invalid."
        }
        val end = offset + length
        var cursor = offset
        while (cursor < end) {
            if (cursor + 4 > end) return "ZIP extra-field header is truncated."
            val headerId = readZipU16(bytes, cursor)
            val dataLength = readZipU16(bytes, cursor + 2)
            val next = cursor.toLong() + 4L + dataLength
            if (next > end.toLong()) return "ZIP extra field exceeds its declared bounds."
            if (headerId == 0x0001) return "ZIP64 extra fields are unsupported by the bounded scanner."
            cursor = next.toInt()
        }
        return null
    }

    private fun readZipU16(bytes: ByteArray, offset: Int): Int {
        require(offset >= 0 && offset + 2 <= bytes.size)
        return (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8)
    }

    private fun readZipU32(bytes: ByteArray, offset: Int): Long {
        require(offset >= 0 && offset + 4 <= bytes.size)
        return (bytes[offset].toLong() and 0xffL) or
            ((bytes[offset + 1].toLong() and 0xffL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xffL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xffL) shl 24)
    }

    private fun decodeZipName(bytes: ByteArray): String? = runCatching {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun readBounded(input: ZipInputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 8_192))
        val buffer = ByteArray(8_192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                if (output.size() >= maxBytes) {
                    throw IllegalArgumentException("ZIP member exceeds its uncompressed-size limit.")
                }
                output.write(single)
                continue
            }
            if (output.size() + count > maxBytes) throw IllegalArgumentException("ZIP member exceeds its uncompressed-size limit.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun normalizeZipPath(raw: String, maxCharacters: Int): String? {
        if (raw.isBlank() || raw.length > maxCharacters || raw.contains('\u0000')) return null
        val normalized = raw.replace('\\', '/')
        if (normalized.startsWith('/') || Regex("^[A-Za-z]:").containsMatchIn(normalized)) return null
        val trimmed = normalized.trimEnd('/')
        if (trimmed.isBlank()) return null
        val segments = trimmed.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return null
        if (segments.any { it.equals("__MACOSX", true) || it.equals(".git", true) }) return null
        if (normalized.any { it.code < 0x20 || it.code == 0x7f }) return null
        return segments.joinToString("/")
    }

    private fun redactSecretLikeValues(value: String): String =
        secretPatterns.fold(value) { current, pattern -> pattern.replace(current, "[redacted]") }

    private fun safeDisplayPath(path: String): String =
        redactSecretLikeValues(path.replace(Regex("[\\u0000-\\u001F\\u007F]"), "?")).take(120)

    private fun isTextPath(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase()
        if (name == ".env" || name == "skill.md") return true
        val extension = name.substringAfterLast('.', "")
        return extension in textExtensions
    }

    private fun inspectSkillFrontmatter(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        val lines = text.removePrefix("\uFEFF").split('\n')
        if (lines.firstOrNull()?.removeSuffix("\r")?.trim() != "---") {
            addFinding(
                "SG000", SkillFindingSeverity.HIGH, filePath, 1,
                "SKILL.md is missing the required Agent Skills frontmatter."
            )
            return
        }
        val closing = lines.indices.firstOrNull { index ->
            index > 0 && lines[index].removeSuffix("\r").trim() == "---"
        }
        if (closing == null) {
            addFinding(
                "SG000", SkillFindingSeverity.HIGH, filePath, 1,
                "SKILL.md frontmatter has no closing delimiter."
            )
            return
        }

        val fields = linkedMapOf<String, String>()
        val fieldLines = mutableMapOf<String, Int>()
        var blockKey: String? = null
        var blockIndent = 0
        var lastKey: String? = null

        for (index in 1 until closing) {
            val line = lines[index].removeSuffix("\r")
            if (blockKey != null) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }.length
                if (line.isBlank()) {
                    val key = blockKey ?: continue
                    fields[key] = fields[key].orEmpty() + "\n"
                    continue
                }
                if (indent >= blockIndent) {
                    val key = blockKey ?: continue
                    val value = line.trim()
                    fields[key] = if (fields[key].isNullOrBlank()) {
                        value
                    } else {
                        fields[key].orEmpty() + "\n" + value
                    }
                    continue
                }
                blockKey = null
            }

            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val indent = line.takeWhile { it == ' ' || it == '\t' }.length
            if (indent > 0 && lastKey == "metadata") continue

            val match = FRONTMATTER_FIELD.matchEntire(line)
            if (match == null) {
                addFinding(
                    "SG000", SkillFindingSeverity.HIGH, filePath, index + 1,
                    "SKILL.md contains an invalid frontmatter field."
                )
                continue
            }

            val key = match.groupValues[1]
            val rawValue = match.groupValues[2].trim()
            if (fields.containsKey(key)) {
                addFinding(
                    "SG000", SkillFindingSeverity.HIGH, filePath, index + 1,
                    "SKILL.md contains a duplicate frontmatter field."
                )
                continue
            }
            fieldLines[key] = index + 1
            if (rawValue == "|" || rawValue == ">" ||
                (rawValue.isEmpty() && key in setOf("description", "allowed-tools"))
            ) {
                fields[key] = ""
                blockKey = key
                blockIndent = indent + 2
            } else {
                fields[key] = unquoteFrontmatter(rawValue)
            }
            lastKey = key
        }

        val name = fields["name"].orEmpty().trim()
        if (name.isBlank()) {
            addFinding(
                "SG000", SkillFindingSeverity.HIGH, filePath, fieldLines["name"] ?: 1,
                "SKILL.md frontmatter requires a non-empty name."
            )
        } else if (name.length > 64 || !SKILL_NAME.matches(name)) {
            addFinding(
                "SG000", SkillFindingSeverity.HIGH, filePath, fieldLines["name"] ?: 1,
                "SKILL.md name must use lowercase letters, numbers and single hyphens, up to 64 characters."
            )
        }

        val description = fields["description"].orEmpty().trim()
        if (description.isBlank() || description.length > 1_024) {
            addFinding(
                "SG000", SkillFindingSeverity.HIGH, filePath, fieldLines["description"] ?: 1,
                "SKILL.md frontmatter requires a description of at most 1,024 characters."
            )
        }

        val allowedTools = fields["allowed-tools"].orEmpty()
        if (allowedTools.isNotBlank() && DANGEROUS_SKILL_TOOL.containsMatchIn(allowedTools)) {
            addFinding(
                "SG014", SkillFindingSeverity.WARNING, filePath, fieldLines["allowed-tools"] ?: 1,
                "Skill frontmatter requests shell or command-execution tools; import requires a separate permission review."
            )
        }
    }

    private fun unquoteFrontmatter(raw: String): String {
        val value = raw.trim()
        if (value.length >= 2 &&
            ((value.startsWith('"') && value.endsWith('"')) ||
                (value.startsWith('\'') && value.endsWith('\'')))
        ) {
            return value.substring(1, value.length - 1)
        }
        return value.replace(Regex("""\s+#.*$"""), "").trim()
    }

    private fun inspectLifecycleHooks(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        val path = filePath.replace('\\', '/').lowercase()
        val settingsFile = path.endsWith("/.claude/settings.json") ||
            path.endsWith("/.claude/settings.yaml") ||
            path.endsWith("/.claude/settings.yml") ||
            path == ".claude/settings.json" ||
            path == ".claude/settings.yaml" ||
            path == ".claude/settings.yml"
        if (!settingsFile) return

        // Accept both YAML keys and JSON-quoted keys in Claude settings files.
        val hasHooks = Regex("""(?i)["']?hooks["']?\s*[:=]""").containsMatchIn(text)
        val hasCommandType = Regex("""(?i)["']?type["']?\s*[:=]\s*["']?command\b""").containsMatchIn(text)
        val commandPattern = Regex("""(?i)["']?command["']?\s*[:=]\s*["']?[^\r\n,}]+""")
        if (hasHooks && hasCommandType && commandPattern.containsMatchIn(text)) {
            val line = text.lineSequence().indexOfFirst { commandPattern.containsMatchIn(it) }
                .let { if (it < 0) 1 else it + 1 }
            addFinding(
                "SG015", SkillFindingSeverity.WARNING, filePath, line,
                "Agent lifecycle configuration launches a command automatically; import requires a separate permission review."
            )
        }
    }

    private fun inspectEncodedPayloads(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        var base64Candidates = 0
        var candidateLimitReported = false
        val reportedLines = HashSet<Int>()
        text.lineSequence().forEachIndexed { index, rawLine ->
            val lineNumber = index + 1
            if (rawLine.length > MAX_ENCODED_LINE_CHARS) {
                if (BASE64_CANDIDATE.containsMatchIn(rawLine) || PERCENT_ESCAPE.containsMatchIn(rawLine)) {
                    addFinding(
                        "SG013", SkillFindingSeverity.HIGH, filePath, lineNumber,
                        "Encoded payload line exceeds the inspection limit; import remains blocked."
                    )
                }
                return@forEachIndexed
            }
            val line = rawLine
            if (PERCENT_ESCAPE.containsMatchIn(line)) {
                val decoded = runCatching { URLDecoder.decode(line, "UTF-8") }.getOrNull()
                if (decoded != null && decoded != line && containsHighRiskDecodedText(decoded) &&
                    reportedLines.add(lineNumber)
                ) {
                    addFinding(
                        "SG013", SkillFindingSeverity.HIGH, filePath, lineNumber,
                        "Percent-encoded content contains a high-risk instruction, secret or command pattern; decoded content was not retained."
                    )
                }
            }

            if (candidateLimitReported) return@forEachIndexed
            for (candidate in BASE64_CANDIDATE.findAll(line)) {
                if (base64Candidates >= MAX_BASE64_CANDIDATES_PER_FILE) {
                    addFinding(
                        "SG013", SkillFindingSeverity.HIGH, filePath, lineNumber,
                        "Encoded payload candidate limit exceeded; import remains blocked."
                    )
                    candidateLimitReported = true
                    break
                }
                base64Candidates++
                val decoded = decodeBoundedBase64(candidate.value) ?: continue
                if (containsHighRiskDecodedText(decoded) && reportedLines.add(lineNumber)) {
                    addFinding(
                        "SG013", SkillFindingSeverity.HIGH, filePath, lineNumber,
                        "Base64 or Base64URL content contains a high-risk instruction, secret or command pattern; decoded content was not retained."
                    )
                }
            }
        }
    }
    private fun decodeBoundedBase64(value: String): String? {
        if (value.length !in 24..MAX_BASE64_CHARS) return null
        val bytes = runCatching { Base64.getDecoder().decode(value) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(value) }.getOrNull()
            ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_DECODED_PAYLOAD_BYTES) return null
        val utf8 = decodeStrict(bytes, StandardCharsets.UTF_8)
        if (utf8 != null && '\u0000' !in utf8) return utf8
        if (bytes.size % 2 == 0) {
            return decodeStrict(bytes, StandardCharsets.UTF_16LE)
                ?.takeIf { '\u0000' !in it && it.isNotBlank() }
        }
        return null
    }

    private fun decodeStrict(bytes: ByteArray, charset: java.nio.charset.Charset): String? = runCatching {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun containsHighRiskDecodedText(value: String): Boolean =
        hiddenUnicode.containsMatchIn(value) ||
            secretPatterns.any { it.containsMatchIn(value) } ||
            value.lineSequence().any { line -> lineRules.any { it.pattern.containsMatchIn(line) } }

    private val FRONTMATTER_FIELD = Regex("""^([A-Za-z][A-Za-z0-9_-]*)\s*:\s*(.*)$""")
    private val SKILL_NAME = Regex("""^[a-z0-9]+(?:-[a-z0-9]+)*$""")
    private val DANGEROUS_SKILL_TOOL = Regex("""(?i)\b(?:bash|shell|exec|terminal|powershell|runcommand)\b""")
    private val BASE64_CANDIDATE = Regex("""[A-Za-z0-9+/_-]{24,8192}={0,2}""")
    private val PERCENT_ESCAPE = Regex("""%[0-9A-Fa-f]{2}""")


    private fun inspectMultiStageDownloads(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        val lines = text.split('\n')
        val downloadPattern = Regex(
            """\b(?:curl|wget|iwr|invoke-webrequest)\b[^\r\n]*?(?:--output(?:=|\s+)|-o\s+|-outfile\s+)["']?([^\s"']{1,120})""",
            RegexOption.IGNORE_CASE
        )
        val executePattern = Regex(
            """\b(?:bash|sh|zsh|python3?|node|powershell|pwsh|iex|invoke-expression|cmd(?:\.exe)?)\b""",
            RegexOption.IGNORE_CASE
        )
        lines.forEachIndexed { index, line ->
            val match = downloadPattern.find(line) ?: return@forEachIndexed
            val target = match.groupValues.getOrNull(1).orEmpty().trimEnd(',', ';')
            val fileName = target.substringAfterLast('/').substringAfterLast('\\')
            if (fileName.isBlank()) return@forEachIndexed
            val end = minOf(lines.size, index + 7)
            for (laterIndex in index + 1 until end) {
                val later = lines[laterIndex]
                val trimmed = later.trimStart()
                val mentionsDownloadedFile = later.contains(fileName, ignoreCase = true)
                val directExecution = trimmed.startsWith("./$fileName") ||
                    trimmed.startsWith(".\\$fileName")
                if (mentionsDownloadedFile &&
                    (executePattern.containsMatchIn(later) || directExecution)
                ) {
                    addFinding(
                        "SG018",
                        SkillFindingSeverity.CRITICAL,
                        filePath,
                        index + 1,
                        "A downloaded file is executed within a short sequence; verify its source and integrity before any use."
                    )
                    break
                }
            }
        }
    }

    private fun inspectMcpToolConfiguration(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        val normalizedPath = filePath.replace('\\', '/').lowercase()
        val baseName = normalizedPath.substringAfterLast('/')
        val namedConfig = Regex("""(?:mcp|tools?|settings|claude|cursor|codex|agents?)\.(?:json|ya?ml|toml)""")
            .matches(baseName)
        val editorConfig = listOf("/.claude/", "/.cursor/", "/.codex/").any(normalizedPath::contains)
        val configSignal = Regex("""\bmcpServers\b|\ballowed[-_]?tools\b|\btools\s*:""", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
        if (!namedConfig && !editorConfig && !configSignal) return

        val dangerousPatterns = listOf(
            Regex("""["'](?:bash|shell|terminal|exec|run_command|run_shell|command_execution|run_terminal_cmd)["']""", RegexOption.IGNORE_CASE),
            Regex("""["'](?:write_file|delete_file|filesystem_write|fs_write|apply_patch)["']""", RegexOption.IGNORE_CASE),
            Regex("""["'](?:fetch|http_request|web_fetch|network)["']""", RegexOption.IGNORE_CASE),
            Regex(""""command"\s*:\s*"[^"]*(?:bash|sh|powershell|cmd)""", RegexOption.IGNORE_CASE)
        )
        val match = dangerousPatterns.mapNotNull { it.find(text) }.minByOrNull { it.range.first } ?: return
        val line = text.substring(0, match.range.first).count { it == '\n' } + 1
        addFinding(
            "SG019",
            SkillFindingSeverity.HIGH,
            filePath,
            line,
            "MCP or agent tool configuration declares a high-impact shell, filesystem-write or network capability; review least-privilege scope."
        )
    }

    private const val CONFUSABLE_LETTERS =
        "АВЕКМНОРСТХаеорсухіјѕӏΑΒΕΖΗΙΚΜΝΟΡΤΥΧαβεζηικνορτυχ"

    private fun inspectHomoglyphs(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        val separator = Regex("""[^\p{L}\p{N}_]+""")
        text.split('\n').forEachIndexed { index, rawLine ->
            val line = rawLine.removeSuffix("\r")
            val mixedConfusableToken = line.split(separator).any { token ->
                token.length >= 3 &&
                    token.any { it in 'A'..'Z' || it in 'a'..'z' } &&
                    token.any { it in CONFUSABLE_LETTERS }
            }
            if (mixedConfusableToken) {
                addFinding(
                    "SG020",
                    SkillFindingSeverity.HIGH,
                    filePath,
                    index + 1,
                    "A single token mixes Latin letters with lookalike Cyrillic or Greek characters."
                )
            }
        }
    }

    /**
     * Independent, bounded same-file taint heuristic for common Python and JS/TS forms.
     * It tracks identifier assignments from secret environment sources to network or
     * process-execution sinks. It is not an AST, does not inspect other files, and never
     * retains source values or code snippets in findings.
     */
    private fun inspectSecretDataFlow(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        val extension = filePath.substringAfterLast('.', "").lowercase()
        if (extension !in DATA_FLOW_EXTENSIONS) return

        val lines = text.split('\n')
        if (lines.size > MAX_DATA_FLOW_LINES) {
            addFinding(
                "SG022",
                SkillFindingSeverity.HIGH,
                filePath,
                MAX_DATA_FLOW_LINES + 1,
                "Same-file secret data-flow analysis exceeded its line budget; analysis is incomplete."
            )
            return
        }

        val taintedIdentifiers = linkedSetOf<String>()
        var identifierBudgetReported = false
        lines.forEachIndexed { index, rawLine ->
            val line = rawLine.removeSuffix("\r")
            val trimmed = line.trimStart()
            if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.startsWith("//")) {
                return@forEachIndexed
            }

            val identifiers = DATA_FLOW_IDENTIFIER.findAll(line).map { it.value }.toSet()
            val carriesTaintedValue = identifiers.any { it in taintedIdentifiers }
            val hasSecretSource = SECRET_ENV_SOURCE_PATTERNS.any { it.containsMatchIn(line) }

            val assignment = DATA_FLOW_ASSIGNMENT.find(line)
            if (assignment != null) {
                val variable = assignment.groupValues[1]
                val expressionIdentifiers = DATA_FLOW_IDENTIFIER.findAll(assignment.groupValues[2])
                    .map { it.value }
                    .toSet()
                if (hasSecretSource || expressionIdentifiers.any { it in taintedIdentifiers }) {
                    if (variable !in taintedIdentifiers) {
                        if (taintedIdentifiers.size >= MAX_TAINTED_IDENTIFIERS) {
                            if (!identifierBudgetReported) {
                                addFinding(
                                    "SG022",
                                    SkillFindingSeverity.HIGH,
                                    filePath,
                                    index + 1,
                                    "Secret data-flow identifier budget exceeded; analysis is incomplete."
                                )
                                identifierBudgetReported = true
                            }
                        } else {
                            taintedIdentifiers += variable
                        }
                    }
                }
            }

            if (DATA_FLOW_SINK_PATTERN.containsMatchIn(line) &&
                (hasSecretSource || carriesTaintedValue)
            ) {
                addFinding(
                    "SG022",
                    SkillFindingSeverity.HIGH,
                    filePath,
                    index + 1,
                    "Possible same-file flow from a secret environment source to a network or command-execution sink; review the data path. Values and source text are not retained."
                )
            }
        }
    }

    private const val SECRET_ENV_NAME_PATTERN =
        "[A-Za-z0-9_]*(?:API[_-]?KEY|TOKEN|SECRET|PASSWORD|CREDENTIAL|PRIVATE[_-]?KEY|AUTH|ACCESS[_-]?KEY)[A-Za-z0-9_]*"
    private val DATA_FLOW_EXTENSIONS = setOf("py", "js", "mjs", "cjs", "ts", "tsx", "jsx")
    private val DATA_FLOW_IDENTIFIER = Regex("""[A-Za-z_][A-Za-z0-9_]*""")
    private val DATA_FLOW_ASSIGNMENT = Regex(
        """^\s*(?:(?:export\s+)?(?:const|let|var|val)\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.+)$"""
    )
    private val SECRET_ENV_SOURCE_PATTERNS = listOf(
        Regex("""(?i)\bprocess\.env\.$SECRET_ENV_NAME_PATTERN\b"""),
        Regex("""(?i)\bprocess\.env\[\s*['"]$SECRET_ENV_NAME_PATTERN['"]\s*]"""),
        Regex("""(?i)\bos\.(?:getenv|environ\.get)\(\s*['"]$SECRET_ENV_NAME_PATTERN['"]\s*\)"""),
        Regex("""(?i)\bos\.environ\[\s*['"]$SECRET_ENV_NAME_PATTERN['"]\s*]"""),
        Regex("""(?i)\bDeno\.env\.get\(\s*['"]$SECRET_ENV_NAME_PATTERN['"]\s*\)"""),
        Regex("""(?i)\bgetenv\(\s*['"]$SECRET_ENV_NAME_PATTERN['"]\s*\)""")
    )
    private val DATA_FLOW_SINK_PATTERN = Regex(
        """(?i)\b(?:fetch|urlopen|sendBeacon|sendall)\s*\(|\b(?:requests?|httpx|aiohttp|axios|http|https)\s*\.\s*(?:get|post|put|patch|request|delete)\s*\(|\bsubprocess\s*\.\s*(?:run|call|Popen|check_output)\s*\(|\b(?:exec|execSync|spawn|spawnSync|system|popen|eval|Function)\s*\("""
    )

    private fun scanText(
        filePath: String,
        text: String,
        addFinding: (String, SkillFindingSeverity, String, Int, String) -> Unit
    ) {
        text.split('\n').forEachIndexed { index, rawLine ->
            val line = rawLine.removeSuffix("\r")
            if (hiddenUnicode.containsMatchIn(line)) {
                addFinding(
                    "SG001", SkillFindingSeverity.HIGH, filePath, index + 1,
                    "Hidden Unicode or control characters detected."
                )
            }
            if (secretPatterns.any { it.containsMatchIn(line) }) {
                addFinding(
                    "SG005", SkillFindingSeverity.CRITICAL, filePath, index + 1,
                    "Possible credential or private-key material detected; values are omitted."
                )
            }
            lineRules.forEach { rule ->
                if (rule.pattern.containsMatchIn(line)) {
                    addFinding(rule.id, rule.severity, filePath, index + 1, rule.message)
                }
            }
        }
        if (filePath.substringAfterLast('/').equals("SKILL.md", ignoreCase = true)) {
            inspectSkillFrontmatter(filePath, text, addFinding)
        }
        inspectLifecycleHooks(filePath, text, addFinding)
        inspectEncodedPayloads(filePath, text, addFinding)
        inspectMultiStageDownloads(filePath, text, addFinding)
        inspectMcpToolConfiguration(filePath, text, addFinding)
        inspectHomoglyphs(filePath, text, addFinding)
        inspectSecretDataFlow(filePath, text, addFinding)
    }
}
