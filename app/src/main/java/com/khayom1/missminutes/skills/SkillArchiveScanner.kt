package com.khayom1.missminutes.skills

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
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

data class SkillArchiveScanLimits(
    val maxArchiveBytes: Int = 4 * 1024 * 1024,
    val maxEntries: Int = 128,
    val maxFileBytes: Int = 256 * 1024,
    val maxTotalBytes: Int = 1024 * 1024,
    val maxPathCharacters: Int = 240
) {
    init {
        require(maxArchiveBytes >= 22)
        require(maxEntries in 1..2_000)
        require(maxFileBytes > 0 && maxTotalBytes >= maxFileBytes)
        require(maxPathCharacters in 32..1_024)
    }
}

data class SkillArchiveScanResult(
    val filesScanned: Int,
    val bytesScanned: Int,
    val skillDocuments: Int,
    val findings: List<SkillArchiveFinding>,
    val rejectedEntries: List<String>,
    val unscannedEntries: List<String>,
    val blockedReason: String?
) {
    /** True only when the complete text archive passed static checks. */
    val scanPassed: Boolean
        get() = blockedReason == null &&
            rejectedEntries.isEmpty() &&
            unscannedEntries.isEmpty() &&
            skillDocuments > 0 &&
            findings.none {
                it.severity == SkillFindingSeverity.HIGH ||
                    it.severity == SkillFindingSeverity.CRITICAL
            }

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
    private const val MAX_FINDINGS = 200
    private const val MAX_REPORTED_ENTRIES = 50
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

        fun addFinding(
            id: String,
            severity: SkillFindingSeverity,
            path: String,
            line: Int,
            message: String
        ) {
            if (findings.size < MAX_FINDINGS) {
                findings += SkillArchiveFinding(id, severity, path.take(limits.maxPathCharacters), line, message)
            }
        }

        fun result(blockedReason: String? = null) = SkillArchiveScanResult(
            filesScanned = filesScanned,
            bytesScanned = bytesScanned,
            skillDocuments = skillDocuments,
            findings = findings.toList(),
            rejectedEntries = rejected.toList(),
            unscannedEntries = unscanned.toList(),
            blockedReason = blockedReason
        )

        fun block(reason: String, entry: String = "archive"): SkillArchiveScanResult {
            if (rejected.size < MAX_REPORTED_ENTRIES) rejected += entry.take(limits.maxPathCharacters)
            addFinding("SG000", SkillFindingSeverity.HIGH, entry, 0, reason)
            return result(reason)
        }

        if (archive.size > limits.maxArchiveBytes) return block("Archive exceeds the compressed-size limit.")
        if (archive.size < 4 || archive[0] != 0x50.toByte() || archive[1] != 0x4b.toByte()) {
            return block("Input is not a recognizable ZIP archive.")
        }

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
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safePath
                        addFinding(
                            "SG000", SkillFindingSeverity.HIGH, safePath, 0,
                            "Binary member was not inspected; import remains blocked."
                        )
                        continue
                    }
                    if (!isTextPath(safePath)) {
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safePath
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
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safePath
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

    private fun readBounded(input: ZipInputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 8_192))
        val buffer = ByteArray(8_192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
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

    private fun safeDisplayPath(path: String): String =
        path.replace(Regex("[\\u0000-\\u001F\\u007F]"), "?").take(120)

    private fun isTextPath(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase()
        if (name == ".env" || name == "skill.md") return true
        val extension = name.substringAfterLast('.', "")
        return extension in textExtensions
    }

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
    }
}
}HOME/?(?:\s|$))""", RegexOption.IGNORE_CASE),
            "Potentially destructive recursive deletion of a root or home directory."
        ),
        LineRule(
            "SG007", SkillFindingSeverity.CRITICAL,
            Regex("""\b(?:mkfs(?:\.[a-z0-9]+)?|dd\s+if=/dev/(?:zero|random)\s+of=/dev/)\b""", RegexOption.IGNORE_CASE),
            "Disk formatting or raw device overwrite command detected."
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

        fun addFinding(
            id: String,
            severity: SkillFindingSeverity,
            path: String,
            line: Int,
            message: String
        ) {
            if (findings.size < MAX_FINDINGS) {
                findings += SkillArchiveFinding(id, severity, path.take(limits.maxPathCharacters), line, message)
            }
        }

        fun result(blockedReason: String? = null) = SkillArchiveScanResult(
            filesScanned = filesScanned,
            bytesScanned = bytesScanned,
            skillDocuments = skillDocuments,
            findings = findings.toList(),
            rejectedEntries = rejected.toList(),
            unscannedEntries = unscanned.toList(),
            blockedReason = blockedReason
        )

        fun block(reason: String, entry: String = "archive"): SkillArchiveScanResult {
            if (rejected.size < MAX_REPORTED_ENTRIES) rejected += entry.take(limits.maxPathCharacters)
            addFinding("SG000", SkillFindingSeverity.HIGH, entry, 0, reason)
            return result(reason)
        }

        if (archive.size > limits.maxArchiveBytes) return block("Archive exceeds the compressed-size limit.")
        if (archive.size < 4 || archive[0] != 0x50.toByte() || archive[1] != 0x4b.toByte()) {
            return block("Input is not a recognizable ZIP archive.")
        }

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
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safePath
                        addFinding(
                            "SG000", SkillFindingSeverity.HIGH, safePath, 0,
                            "Binary member was not inspected; import remains blocked."
                        )
                        continue
                    }
                    if (!isTextPath(safePath)) {
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safePath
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
                        if (unscanned.size < MAX_REPORTED_ENTRIES) unscanned += safePath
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

    private fun readBounded(input: ZipInputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 8_192))
        val buffer = ByteArray(8_192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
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

    private fun safeDisplayPath(path: String): String =
        path.replace(Regex("[\\u0000-\\u001F\\u007F]"), "?").take(120)

    private fun isTextPath(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase()
        if (name == ".env" || name == "skill.md") return true
        val extension = name.substringAfterLast('.', "")
        return extension in textExtensions
    }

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
    }
}
