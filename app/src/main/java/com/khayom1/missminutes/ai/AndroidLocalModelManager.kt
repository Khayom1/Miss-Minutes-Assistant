package com.khayom1.missminutes.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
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
 * Owns user-selected .litertlm files. Model weights live in app-private files,
 * never in the APK or assets. A downloaded catalog item is verified by SHA-256.
 */
class AndroidLocalModelManager(private val context: Context) {
    private val modelsDirectory = File(context.filesDir, "ai-models")
    private val modelFile = File(modelsDirectory, STARTER_FILE_NAME)

    fun installedModel(): File? = modelFile.takeIf { it.isFile && it.length() > MIN_MODEL_BYTES }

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
                require(connection.responseCode in 200..299) {
                    "Model download failed (HTTP ${connection.responseCode})."
                }
                val finalUrl = connection.url.toURI()
                require(finalUrl.scheme == "https") { "Model download did not remain on HTTPS." }
                val declaredLength = connection.contentLengthLong
                require(declaredLength in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
                    "The model server returned an unexpected file size."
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
                            require(downloaded <= MAX_MODEL_BYTES && downloaded <= declaredLength) {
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
                val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                require(actualHash.equals(STARTER_SHA256, ignoreCase = true)) {
                    "The downloaded model failed its SHA-256 integrity check."
                }
                if (modelFile.exists() && !modelFile.delete()) {
                    throw IllegalStateException("Could not replace the previous model file.")
                }
                check(temporary.renameTo(modelFile)) { "Could not finalize the model file." }
                onProgress(downloaded, declaredLength)
                modelFile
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
        require(displayName.endsWith(".litertlm", ignoreCase = true)) {
            "Choose a LiteRT-LM model file with the .litertlm extension."
        }
        require(!modelsDirectory.exists() || modelsDirectory.isDirectory || modelsDirectory.delete()) {
            "The private AI model location is unavailable."
        }
        if (!modelsDirectory.exists() && !modelsDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private AI model directory.")
        }
        val destination = File(modelsDirectory, "imported-model.litertlm")
        val temporary = File(modelsDirectory, "imported-model.litertlm.part")
        val free = StatFs(context.filesDir.absolutePath).availableBytes
        require(free >= REQUIRED_FREE_STORAGE) { "Not enough free storage to import a local model." }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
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
                        require(size <= MAX_MODEL_BYTES && size + REQUIRED_STORAGE_MARGIN <= free) {
                            "The selected model is too large for the available storage."
                        }
                        digest.update(buffer, 0, count)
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
            require(digest.digest().isNotEmpty()) // Consume the streaming digest for the imported model.\n            require(size in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
                "The selected file is too small or too large to be a supported text model."
            }
            if (destination.exists()) require(destination.delete()) { "Could not replace the previous imported model." }
            check(temporary.renameTo(destination)) { "Could not finish importing the model." }
            destination
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    fun removeModel() {
        installedModel()?.let { file ->
            check(file.delete()) { "Could not remove the local model." }
        }
        File(modelsDirectory, "imported-model.litertlm").takeIf { it.exists() }?.let {
            check(it.delete()) { "Could not remove the imported model." }
        }
    }

    fun activeModel(): File? = installedModel()
        ?: File(modelsDirectory, "imported-model.litertlm").takeIf { it.isFile && it.length() > MIN_MODEL_BYTES }

    companion object {
        const val STARTER_MODEL_NAME = "Qwen3 0.6B (LiteRT-LM)"
        private const val STARTER_FILE_NAME = "Qwen3-0.6B.litertlm"
        private const val STARTER_DOWNLOAD_URL =
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm"
        private const val STARTER_SHA256 =
            "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108"
        private const val MIN_MODEL_BYTES = 100L * 1024L * 1024L
        private const val MAX_MODEL_BYTES = 1_500L * 1024L * 1024L
        private const val REQUIRED_FREE_STORAGE = 750L * 1024L * 1024L
        private const val REQUIRED_STORAGE_MARGIN = 64L * 1024L * 1024L
        private const val MIN_RECOMMENDED_RAM = 5L * 1024L * 1024L * 1024L
        private const val MIN_RECOMMENDED_AVAILABLE_RAM = 1_500L * 1024L * 1024L
        private const val PROGRESS_UPDATE_BYTES = 1L * 1024L * 1024L
    }
}
