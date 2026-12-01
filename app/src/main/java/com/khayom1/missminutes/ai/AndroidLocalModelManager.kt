package com.khayom1.missminutes.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.os.StatFs
import com.arm.aichat.gguf.GgufMetadataReader
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalModelDeviceAssessment(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val freeStorageBytes: Long,
    val suitableForStarterModel: Boolean,
    val recommendation: String
)

/**
 * Owns user-selected LiteRT-LM and GGUF files. Model weights live in app-private files,
 * never in the APK or assets. The starter catalog download is verified by SHA-256;
 * imported files are size-checked and then validated by the LiteRT-LM engine.
 */
class AndroidLocalModelManager(private val context: Context) {
    private val modelsDirectory = File(context.filesDir, "ai-models")
    private val modelFile = File(modelsDirectory, STARTER_FILE_NAME)
    private val importedModelFile = File(modelsDirectory, IMPORTED_FILE_NAME)
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun installedModel(): File? = modelFile.takeIf { it.isFile && it.length() > MIN_MODEL_BYTES }

    fun importedModel(): File? = importedModelFile.takeIf { it.isFile && it.length() > MIN_MODEL_BYTES }

    /** Imported LiteRT-LM and GGUF models are retained independently in app-private storage. */
    fun importedModels(): List<File> = modelsDirectory.listFiles()
        .orEmpty()
        .filter { file ->
            val format = file.localModelFormat()
            file.isFile && format != null && file.name != STARTER_FILE_NAME &&
                file.length() >= format.minimumFileBytes
        }
        .sortedBy { it.name.lowercase() }

    /**
     * Order local models by a conservative device-fit estimate: models likely to
     * fit this phone's RAM come first, then smaller models before larger ones.
     * File size is only a heuristic; the runtime remains the final compatibility check.
     */
    fun availableModels(): List<File> =
        (listOfNotNull(installedModel()) + importedModels())
            .sortedWith(compareBy<File> { !isRecommendedForDevice(it) }.thenBy { it.length() }.thenBy { it.name.lowercase() })

    /**
     * Stable device-fit estimate based on physical RAM, not currently free RAM.
     * This prevents an already-loaded model from becoming unavailable merely
     * because its own weights now occupy the phone's available memory.
     */
    fun isRecommendedForDevice(file: File): Boolean {
        val format = file.localModelFormat() ?: return false
        if (!file.isFile || file.length() < format.minimumFileBytes) return false
        val memory = android.app.ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memory)
        val estimatedModelRam = estimateModelWorkingSetBytes(file, format)
        val systemReserve = maxOf(MIN_SYSTEM_RAM_RESERVE, (memory.totalMem * SYSTEM_RAM_RESERVE_FRACTION).toLong())
        val safeModelBudget = (memory.totalMem * MAX_MODEL_RAM_FRACTION).toLong()
        return estimatedModelRam + systemReserve <= safeModelBudget &&
            StatFs(context.filesDir.absolutePath).availableBytes >= MIN_RECOMMENDED_STORAGE
    }

    /** Dynamic pre-load guard; do not call again for a model already resident in an engine. */
    fun hasEnoughAvailableMemoryNow(file: File): Boolean {
        val format = file.localModelFormat() ?: return false
        if (!file.isFile || file.length() < format.minimumFileBytes) return false
        val memory = android.app.ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memory)
        val runtimeReserve = maxOf(MIN_RUNTIME_RAM_RESERVE, (memory.totalMem * RUNTIME_RAM_RESERVE_FRACTION).toLong())
        return memory.availMem >= estimateModelWorkingSetBytes(file, format) + runtimeReserve &&
            StatFs(context.filesDir.absolutePath).availableBytes >= MIN_RECOMMENDED_STORAGE
    }

    private fun estimateModelWorkingSetBytes(file: File, format: LocalModelFormat): Long {
        val multiplier = when (format) {
            LocalModelFormat.LITERT_LM -> LITERT_RAM_MULTIPLIER
            LocalModelFormat.GGUF -> GGUF_RAM_MULTIPLIER
        }
        return (file.length() * multiplier).toLong()
    }

    fun selectModel(file: File): Boolean {
        val candidate = availableModels().firstOrNull {
            it.canonicalFile == file.canonicalFile
        } ?: return false
        return preferences.edit()
            .putString(KEY_ACTIVE_MODEL_FILE, candidate.name)
            .remove(KEY_ACTIVE_MODEL)
            .commit()
    }

    fun selectStarterModel(): Boolean = installedModel()?.let(::selectModel) ?: false

    fun selectImportedModel(): Boolean = importedModel()?.let(::selectModel) ?: false

    fun assessDevice(): LocalModelDeviceAssessment {
        val memory = android.app.ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memory)
        val freeStorage = StatFs(context.filesDir.absolutePath).availableBytes
        val suitable = memory.totalMem >= MIN_RECOMMENDED_RAM &&
            memory.availMem >= MIN_RECOMMENDED_AVAILABLE_RAM &&
            freeStorage >= REQUIRED_FREE_STORAGE
        val recommendation = when {
            memory.totalMem < MIN_RECOMMENDED_RAM ->
                "This phone has limited RAM for local text generation. Use an API provider for faster and more reliable replies."
            freeStorage < REQUIRED_FREE_STORAGE ->
                "Free at least 750 MB of internal storage before downloading the starter model."
            memory.availMem < MIN_RECOMMENDED_AVAILABLE_RAM ->
                "Close other apps before loading the local model. The phone is currently low on available memory."
            else ->
                "The phone meets the starter-model baseline. Start with CPU mode; GPU acceleration can be tested later."
        }
        return LocalModelDeviceAssessment(memory.totalMem, memory.availMem, freeStorage, suitable, recommendation)
    }

    suspend fun downloadStarterModel(onProgress: suspend (downloaded: Long, total: Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            val assessment = assessDevice()
            require(assessment.suitableForStarterModel) {
                "This phone does not currently meet the recommended RAM and storage baseline for the starter model. Use an API model or close other apps and try again."
            }
            require(assessment.freeStorageBytes >= REQUIRED_FREE_STORAGE) {
                "Not enough free storage. At least 750 MB is required."
            }
            if (!modelsDirectory.exists() && !modelsDirectory.mkdirs()) {
                throw IllegalStateException("Could not create the private AI model directory.")
            }

            val temporary = File(modelsDirectory, "$STARTER_FILE_NAME.part")
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(STARTER_DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "MissMinutes-Android")
                    connect()
                }
                require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "Model download failed (HTTP ${connection.responseCode})."
                }
                val finalUrl = connection.url.toURI()
                require(finalUrl.scheme == "https") { "Model download did not remain on HTTPS." }
                val declaredLength = connection.contentLengthLong
                require(declaredLength >= MIN_MODEL_BYTES &&
                    declaredLength <= assessment.freeStorageBytes - REQUIRED_STORAGE_MARGIN) {
                    "The model server returned an unexpected file size or the phone lacks enough free storage."
                }
                require(declaredLength + REQUIRED_STORAGE_MARGIN <= StatFs(context.filesDir.absolutePath).availableBytes) {
                    "Not enough free storage for this model and its temporary download."
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                connection.inputStream.buffered().use { input ->
                    val fileOutput = FileOutputStream(temporary)
                    try {
                        val output = java.io.BufferedOutputStream(fileOutput)
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        var count: Int
                        while (input.read(buffer).also { count = it } >= 0) {
                            if (count == 0) continue
                            downloaded += count
                            require(downloaded <= assessment.freeStorageBytes - REQUIRED_STORAGE_MARGIN && downloaded <= declaredLength) {
                                "The model download exceeded its declared size."
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            if (downloaded % PROGRESS_UPDATE_BYTES < count) {
                                onProgress(downloaded, declaredLength)
                            }
                        }
                        output.flush()
                        fileOutput.fd.sync()
                        output.close()
                    } catch (error: Exception) {
                        runCatching { fileOutput.close() }
                        throw error
                    }
                }
                require(downloaded == declaredLength) { "The model download was incomplete." }
                val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                require(actualHash.equals(STARTER_SHA256, ignoreCase = true)) {
                    "The downloaded model failed its SHA-256 integrity check."
                }
                if (modelFile.exists() && !modelFile.delete()) {
                    throw IllegalStateException("Could not replace the previous model file.")
                }
                check(temporary.renameTo(modelFile)) { "Could not finalize the model file." }
                check(selectStarterModel()) { "The starter model was downloaded but could not be selected." }
                onProgress(downloaded, declaredLength)
                modelFile
            } catch (error: Exception) {
                temporary.delete()
                throw error
            } finally {
                connection?.disconnect()
            }
        }

    /**
     * Downloads an arbitrary user-selected LiteRT-LM or GGUF file over HTTPS.
     * Redirects must remain HTTPS, the file is size-bounded, the optional SHA-256
     * is checked before promotion, and GGUF magic is validated before indexing.
     */
    suspend fun downloadModelFromUrl(
        sourceUrl: String,
        requestedFileName: String = "",
        expectedSha256: String = "",
        onProgress: suspend (downloaded: Long, total: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val parsed = try {
            URI(sourceUrl.trim())
        } catch (error: Exception) {
            throw IllegalArgumentException("Enter a valid HTTPS model URL.", error)
        }
        require(sourceUrl.length in 8..2_048 && parsed.scheme?.equals("https", ignoreCase = true) == true) {
            "Model downloads require an HTTPS URL."
        }
        require(parsed.host != null && parsed.userInfo == null && parsed.fragment == null) {
            "The model URL must have a host and must not contain credentials or a fragment."
        }

        val urlFileName = parsed.path.orEmpty().substringAfterLast('/').takeIf { it.contains('.') }.orEmpty()
        val displayName = requestedFileName.trim().ifBlank { urlFileName }
        require(displayName.isNotBlank() && displayName.length <= 160) {
            "Provide a model filename ending in .gguf or .litertlm."
        }
        val extension = displayName.substringAfterLast('.', "").lowercase()
        require(extension in SUPPORTED_IMPORT_FORMATS) {
            "Only .gguf and .litertlm model downloads are supported."
        }
        val format = if (extension == "gguf") LocalModelFormat.GGUF else LocalModelFormat.LITERT_LM
        val checksum = expectedSha256.trim().lowercase()
        require(checksum.isEmpty() || checksum.matches(Regex("^[0-9a-f]{64}$"))) {
            "SHA-256 must contain exactly 64 hexadecimal characters."
        }

        if (!modelsDirectory.exists() && !modelsDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private AI model directory.")
        }
        val freeAtStart = StatFs(context.filesDir.absolutePath).availableBytes
        require(freeAtStart > REQUIRED_STORAGE_MARGIN) {
            "Not enough free storage for this model download."
        }

        val safeStem = displayName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_')
            .take(72)
            .ifBlank { "downloaded-model" }
        val suffix = ".$extension"
        val baseName = "$safeStem$suffix"
        val destinationName = if (File(modelsDirectory, baseName).exists()) {
            "$safeStem-${java.util.UUID.randomUUID().toString().take(8)}$suffix"
        } else baseName
        val destination = File(modelsDirectory, destinationName)
        val temporary = File(modelsDirectory, "$destinationName.part")
        var connection: HttpURLConnection? = null

        try {
            connection = (URL(parsed.toASCIIString()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MissMinutes-Android")
                connect()
            }
            require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Model download failed (HTTP ${connection.responseCode})."
            }
            val finalUri = connection.url.toURI()
            require(finalUri.scheme?.equals("https", ignoreCase = true) == true && finalUri.userInfo == null) {
                "The model download redirected to an insecure URL."
            }
            val declaredLength = connection.contentLengthLong
            require(declaredLength == -1L || (
                declaredLength >= format.minimumFileBytes &&
                    declaredLength <= freeAtStart - REQUIRED_STORAGE_MARGIN
            )) {
                "The model server returned an unexpected file size."
            }
            if (declaredLength > 0) {
                require(declaredLength + REQUIRED_STORAGE_MARGIN <= freeAtStart) {
                    "Not enough free storage for this model and its temporary download."
                }
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(temporary).use { fileOutput ->
                    java.io.BufferedOutputStream(fileOutput).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        var count: Int
                        while (input.read(buffer).also { count = it } >= 0) {
                            if (count == 0) continue
                            downloaded += count
                            require(
                                downloaded <= freeAtStart - REQUIRED_STORAGE_MARGIN
                            ) {
                                "The model download exceeded the allowed file or storage limit."
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            if (downloaded % PROGRESS_UPDATE_BYTES < count) {
                                onProgress(downloaded, declaredLength.coerceAtLeast(0L))
                            }
                        }
                        output.flush()
                        fileOutput.fd.sync()
                    }
                }
            }
            require(downloaded >= format.minimumFileBytes &&
                downloaded <= freeAtStart - REQUIRED_STORAGE_MARGIN) {
                "The downloaded file is too small or too large to be a supported model."
            }
            if (declaredLength > 0) {
                require(downloaded == declaredLength) { "The model download was incomplete." }
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (checksum.isNotEmpty()) {
                require(actualHash.equals(checksum, ignoreCase = true)) {
                    "The downloaded model failed its SHA-256 integrity check."
                }
            }
            if (format == LocalModelFormat.GGUF) {
                require(GgufMetadataReader.create().ensureSourceFileFormat(temporary)) {
                    "The downloaded file does not contain a valid GGUF header."
                }
            }
            check(temporary.renameTo(destination)) { "Could not finalize the downloaded model file." }
            if (isRecommendedForDevice(destination)) selectModel(destination)
            onProgress(downloaded, declaredLength.coerceAtLeast(0L))
            destination
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun importModel(uri: Uri): File = withContext(Dispatchers.IO) {
        val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            .orEmpty()
        val extension = displayName.substringAfterLast('.', "").lowercase()
        require(extension in SUPPORTED_IMPORT_FORMATS) {
            "Choose a supported .litertlm or .gguf model file."
        }
        val modelFormat = when (extension) {
            "gguf" -> LocalModelFormat.GGUF
            else -> LocalModelFormat.LITERT_LM
        }
        require(!modelsDirectory.exists() || modelsDirectory.isDirectory || modelsDirectory.delete()) {
            "The private AI model location is unavailable."
        }
        if (!modelsDirectory.exists() && !modelsDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private AI model directory.")
        }
        val safeStem = displayName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_')
            .take(72)
            .ifBlank { "imported-model" }
        val suffix = ".$extension"
        val safeName = "$safeStem$suffix"
        val destinationName = if (File(modelsDirectory, safeName).exists()) {
            "$safeStem-${java.util.UUID.randomUUID().toString().take(8)}$suffix"
        } else safeName
        val destination = File(modelsDirectory, destinationName)
        val temporary = File(modelsDirectory, "$destinationName.part")
        val free = StatFs(context.filesDir.absolutePath).availableBytes
        require(free > REQUIRED_STORAGE_MARGIN) { "Not enough free storage to import a local model." }
        try {
            var size = 0L
            val source = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Android could not open the selected model file.")
            source.buffered().use { input ->
                val fileOutput = FileOutputStream(temporary)
                try {
                    val output = java.io.BufferedOutputStream(fileOutput)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                    var count: Int
                    while (input.read(buffer).also { count = it } >= 0) {
                        if (count == 0) continue
                        size += count
                        require(size <= free - REQUIRED_STORAGE_MARGIN) {
                            "The selected model is too large for the available storage."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                    fileOutput.fd.sync()
                    output.close()
                } catch (error: Exception) {
                    runCatching { fileOutput.close() }
                    throw error
                }
            }
            require(size >= modelFormat.minimumFileBytes && size <= free - REQUIRED_STORAGE_MARGIN) {
                "The selected file is too small or too large to be a supported text model."
            }
            if (modelFormat == LocalModelFormat.GGUF) {
                val validGguf = GgufMetadataReader.create().ensureSourceFileFormat(temporary)
                require(validGguf) { "The selected file does not contain a valid GGUF header." }
            }
            check(temporary.renameTo(destination)) { "Could not finish importing the model." }
            if (isRecommendedForDevice(destination)) selectModel(destination)
            destination
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    fun removeModel(file: File) {
        val candidate = availableModels().firstOrNull { it.canonicalFile == file.canonicalFile }
            ?: throw IllegalArgumentException("The selected model is not managed by Miss Minutes.")
        check(candidate.delete()) { "Could not remove the selected local model." }
        if (preferences.getString(KEY_ACTIVE_MODEL_FILE, null) == candidate.name) {
            check(preferences.edit().remove(KEY_ACTIVE_MODEL_FILE).remove(KEY_ACTIVE_MODEL).commit()) {
                "Could not clear the selected local model."
            }
        }
    }

    /** Removes all managed local models. */
    fun removeModel() {
        availableModels().forEach { file ->
            check(file.delete()) { "Could not remove the local model." }
        }
        check(preferences.edit().remove(KEY_ACTIVE_MODEL_FILE).remove(KEY_ACTIVE_MODEL).commit()) {
            "Could not clear the selected local model."
        }
    }

    fun activeModel(): File? {
        val selectedName = preferences.getString(KEY_ACTIVE_MODEL_FILE, null)
        val models = availableModels()
        if (!selectedName.isNullOrBlank()) {
            models.firstOrNull { it.name == selectedName }?.let { return it }
        }
        val recommended = when (preferences.getString(KEY_ACTIVE_MODEL, null)) {
            MODEL_IMPORTED -> listOfNotNull(importedModel(), installedModel()).firstOrNull(::isRecommendedForDevice)
            MODEL_STARTER -> listOfNotNull(installedModel(), *importedModels().toTypedArray()).firstOrNull(::isRecommendedForDevice)
            else -> models.firstOrNull(::isRecommendedForDevice)
        }
        return recommended ?: models.firstOrNull()
    }

    companion object {
        const val STARTER_MODEL_NAME = "Qwen3 0.6B (LiteRT-LM)"
        private const val STARTER_FILE_NAME = "Qwen3-0.6B.litertlm"
        private const val IMPORTED_FILE_NAME = "imported-model.litertlm"
        private const val PREFERENCES = "miss_minutes_local_models"
        private const val KEY_ACTIVE_MODEL = "active_model"
        private const val KEY_ACTIVE_MODEL_FILE = "active_model_file"
        private const val MODEL_STARTER = "starter"
        private const val MODEL_IMPORTED = "imported"
        private const val STARTER_DOWNLOAD_URL =
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm"
        private const val STARTER_SHA256 =
            "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108"
        private const val MIN_MODEL_BYTES = 1L * 1024L * 1024L
        private val SUPPORTED_IMPORT_FORMATS = setOf("litertlm", "gguf")
        private const val REQUIRED_FREE_STORAGE = 750L * 1024L * 1024L
        private const val REQUIRED_STORAGE_MARGIN = 128L * 1024L * 1024L
        private const val MIN_RECOMMENDED_RAM = 5L * 1024L * 1024L * 1024L
        private const val MIN_RECOMMENDED_AVAILABLE_RAM = 2L * 1024L * 1024L * 1024L
        private const val MIN_RECOMMENDED_STORAGE = 128L * 1024L * 1024L
        private const val LITERT_RAM_MULTIPLIER = 1.7
        private const val GGUF_RAM_MULTIPLIER = 2.2
        private const val MIN_SYSTEM_RAM_RESERVE = 1_250L * 1024L * 1024L
        private const val SYSTEM_RAM_RESERVE_FRACTION = 0.15
        private const val MIN_RUNTIME_RAM_RESERVE = 768L * 1024L * 1024L
        private const val RUNTIME_RAM_RESERVE_FRACTION = 0.10
        private const val MAX_MODEL_RAM_FRACTION = 0.72
        private const val PROGRESS_UPDATE_BYTES = 1L * 1024L * 1024L
    }
}
