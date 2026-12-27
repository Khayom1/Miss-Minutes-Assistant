package com.khayom1.missminutes.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.khayom1.missminutes.BuildConfig
import com.khayom1.missminutes.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val UPDATE_FEED_URL =
    "https://github.com/Khayom1/Miss-Minutes-Assistant/releases/latest/download/latest.json"
private const val UPDATE_WORK_NAME = "miss_minutes_update_check"
private const val UPDATE_PERIODIC_WORK_NAME = "miss_minutes_update_periodic"
private const val UPDATE_PREFERENCES = "miss_minutes_updates"
private const val MAX_MANIFEST_BYTES = 64 * 1024
private const val MAX_APK_BYTES = 180L * 1024L * 1024L
private const val NOTIFICATION_CHANNEL_ID = "miss_minutes_updates"
private const val NOTIFICATION_ID = 4302
private const val INSTALL_REQUEST_CODE = 4303

@Serializable
internal data class UpdateManifest(
    val schemaVersion: Int,
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val releaseNotes: String = ""
)

internal object UpdateManifestParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parse(raw: String, expectedPackageName: String): UpdateManifest {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_MANIFEST_BYTES) {
            "The update manifest is too large."
        }
        val manifest = json.decodeFromString<UpdateManifest>(raw)
        require(manifest.schemaVersion == 1) { "Unsupported update manifest version." }
        require(manifest.packageName == expectedPackageName) { "The update belongs to another app." }
        require(manifest.versionCode > 0L) { "The update version is invalid." }
        require(manifest.versionName.isNotBlank() && manifest.versionName.length <= 64) {
            "The update version name is invalid."
        }
        require(manifest.sha256.matches(Regex("(?i)^[a-f0-9]{64}$"))) {
            "The update checksum is invalid."
        }
        require(manifest.releaseNotes.length <= 3_000) { "The release notes are too long." }

        val apkUrl = manifest.apkUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("The APK download address is invalid.")
        require(apkUrl.isHttps && apkUrl.host == "github.com") {
            "Only HTTPS downloads from the official GitHub repository are accepted."
        }
        require(apkUrl.username.isEmpty() && apkUrl.password.isEmpty() && apkUrl.port == 443) {
            "The APK download address contains unsupported URL components."
        }
        require(
            apkUrl.encodedPath.startsWith(
                "/Khayom1/Miss-Minutes-Assistant/releases/download/"
            ) && apkUrl.encodedPath.endsWith("/Miss-Minutes.apk")
        ) {
            "The APK must come from an official Miss Minutes release."
        }
        return manifest.copy(
            apkUrl = apkUrl.toString(),
            sha256 = manifest.sha256.lowercase(),
            releaseNotes = manifest.releaseNotes.trim()
        )
    }

    fun encode(manifest: UpdateManifest): String = json.encodeToString(manifest)
}

internal sealed interface UpdateCheckResult {
    data class Available(val manifest: UpdateManifest) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object NoRelease : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

internal class UpdateStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        UPDATE_PREFERENCES,
        Context.MODE_PRIVATE
    )

    fun saveAvailable(manifest: UpdateManifest) {
        preferences.edit()
            .putString("manifest", UpdateManifestParser.encode(manifest))
            .putLong("last_checked_at", System.currentTimeMillis())
            .apply()
    }

    fun available(context: Context): UpdateManifest? {
        val raw = preferences.getString("manifest", null) ?: return null
        return runCatching {
            UpdateManifestParser.parse(raw, context.packageName)
        }.getOrNull()?.takeIf { it.versionCode > BuildConfig.VERSION_CODE.toLong() }
    }

    fun clearAvailable() {
        preferences.edit()
            .remove("manifest")
            .putLong("last_checked_at", System.currentTimeMillis())
            .apply()
    }

    fun lastNotifiedVersion(): Long = preferences.getLong("last_notified_version", 0L)

    fun markNotified(versionCode: Long) {
        preferences.edit().putLong("last_notified_version", versionCode).apply()
    }
}

internal class UpdateRepository(private val context: Context) {
    private val store = UpdateStore(context)
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .followSslRedirects(false)
        .build()

    fun checkLatest(): UpdateCheckResult {
        val request = Request.Builder()
            .url(UPDATE_FEED_URL)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .get()
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    store.clearAvailable()
                    return UpdateCheckResult.NoRelease
                }
                if (!response.isSuccessful) {
                    return UpdateCheckResult.Failed("Update service returned HTTP ${response.code}.")
                }
                if (!isTrustedGithubHost(response.request.url)) {
                    return UpdateCheckResult.Failed("The update manifest came from an untrusted host.")
                }
                val body = response.body
                    ?: return UpdateCheckResult.Failed("The update manifest was empty.")
                if (body.contentLength() > MAX_MANIFEST_BYTES) {
                    return UpdateCheckResult.Failed("The update manifest exceeded the size limit.")
                }
                val raw = body.byteStream().use { readBounded(it, MAX_MANIFEST_BYTES) }
                    .toString(Charsets.UTF_8)
                val manifest = UpdateManifestParser.parse(raw, context.packageName)
                if (manifest.versionCode <= BuildConfig.VERSION_CODE.toLong()) {
                    store.clearAvailable()
                    UpdateCheckResult.UpToDate
                } else {
                    store.saveAvailable(manifest)
                    UpdateCheckResult.Available(manifest)
                }
            }
        } catch (error: Exception) {
            UpdateCheckResult.Failed(error.message?.take(240) ?: "Could not check for updates.")
        }
    }

    fun downloadAndVerify(manifest: UpdateManifest): File {
        require(manifest.packageName == context.packageName) {
            "The update belongs to another app."
        }
        require(manifest.versionCode > BuildConfig.VERSION_CODE.toLong()) {
            "This update is not newer than the installed version."
        }

        val url = manifest.apkUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("The APK download address is invalid.")
        require(url.isHttps && url.host == "github.com") {
            "The APK address is not an official HTTPS GitHub release."
        }

        val directory = File(context.cacheDir, "updates")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create the private update cache.")
        }
        val partialFile = File(directory, "miss-minutes-${manifest.versionCode}.apk.part")
        val apkFile = File(directory, "miss-minutes-${manifest.versionCode}.apk")
        partialFile.delete()

        try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("APK download failed with HTTP ${response.code}.")
                }
                if (!isTrustedGithubHost(response.request.url)) {
                    throw IOException("The APK was redirected to an untrusted host.")
                }
                val body = response.body ?: throw IOException("The APK download was empty.")
                if (body.contentLength() > MAX_APK_BYTES) {
                    throw IOException("The APK exceeds the allowed download size.")
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partialFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            totalBytes += count
                            if (totalBytes > MAX_APK_BYTES) {
                                throw IOException("The APK exceeds the allowed download size.")
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                require(totalBytes > 0L) { "The APK download was empty." }
                val actualSha256 = digest.digest().toHex()
                require(actualSha256.equals(manifest.sha256, ignoreCase = true)) {
                    "The APK checksum did not match the signed release manifest."
                }
            }

            verifyApkIdentityAndSigner(apkFile = partialFile, manifest = manifest)
            if (apkFile.exists() && !apkFile.delete()) {
                throw IOException("Could not replace the cached update file.")
            }
            if (!partialFile.renameTo(apkFile)) {
                throw IOException("Could not finalize the downloaded update.")
            }
            return apkFile
        } catch (error: Exception) {
            partialFile.delete()
            throw error
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApkIdentityAndSigner(apkFile: File, manifest: UpdateManifest) {
        val packageManager = context.packageManager
        val archive = packageManager.getPackageArchiveInfo(
            apkFile.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES
        ) ?: throw IllegalArgumentException("The downloaded file is not a valid Android APK.")
        require(archive.packageName == context.packageName) {
            "The downloaded APK has a different package identity."
        }
        require(archive.longVersionCode == manifest.versionCode) {
            "The APK version does not match the update manifest."
        }

        val installed = packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES
        )
        val installedSigners = installed.signingInfo?.apkContentsSigners
            ?.map { sha256(it.toByteArray()) }
            ?.toSet()
            .orEmpty()
        val archiveSigners = archive.signingInfo?.apkContentsSigners
            ?.map { sha256(it.toByteArray()) }
            ?.toSet()
            .orEmpty()
        require(installedSigners.isNotEmpty() && installedSigners == archiveSigners) {
            "The APK is not signed with the same certificate as the installed app. Installation was blocked to protect app data."
        }
    }
}

internal class UpdateInstallPermissionRequired : IllegalStateException(
    "Allow Miss Minutes to install its own updates in Android settings, then return to this screen."
)

internal object UpdateInstaller {
    fun install(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            throw UpdateInstallPermissionRequired()
        }
        require(apkFile.isFile && apkFile.length() > 0L) {
            "The verified update file is no longer available."
        }
        val updateVersionCode = UpdateCache.versionCodeOf(apkFile)
            ?: throw IllegalArgumentException("The verified update file name is invalid.")
        val updateDirectory = File(context.cacheDir, "updates").canonicalFile
        require(apkFile.canonicalFile.parentFile == updateDirectory) {
            "The verified update file is outside the private update cache."
        }

        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
            }
        val sessionId = packageInstaller.createSession(params)
        try {
            packageInstaller.openSession(sessionId).use { session ->
                FileInputStream(apkFile).use { input ->
                    session.openWrite("base.apk", 0L, apkFile.length()).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                        session.fsync(output)
                    }
                }
                val callback = Intent(context, com.khayom1.missminutes.update.UpdateInstallReceiver::class.java)
                    .setAction(UpdateInstallReceiver.ACTION_INSTALL_STATUS)
                    .setPackage(context.packageName)
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    INSTALL_REQUEST_CODE,
                    callback,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pendingIntent.intentSender)
                // PackageInstaller now owns the fsynced session copy. Remove the
                // app-private APK staging file so each update does not accumulate
                // another large archive in the cache.
                runCatching {
                    UpdateCache.removeVerifiedApk(updateDirectory, updateVersionCode)
                }
            }
        } catch (error: Exception) {
            runCatching { packageInstaller.abandonSession(sessionId) }
            throw error
        }
    }
}

internal object UpdateScheduler {
    fun schedule(context: Context) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val connected = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val periodic = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS)
            .setConstraints(connected)
            .build()
        workManager.enqueueUniquePeriodicWork(
            UPDATE_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )

        val initial = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
            .setConstraints(connected)
            .build()
        workManager.enqueueUniqueWork(
            UPDATE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            initial
        )
    }
}

internal class UpdateCheckWorker(
    appContext: Context,
    parameters: WorkerParameters
) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        when (val check = UpdateRepository(applicationContext).checkLatest()) {
            is UpdateCheckResult.Available -> {
                val store = UpdateStore(applicationContext)
                if (store.lastNotifiedVersion() != check.manifest.versionCode &&
                    UpdateNotifier.showUpdateAvailable(applicationContext, check.manifest)
                ) {
                    store.markNotified(check.manifest.versionCode)
                }
                Result.success()
            }
            UpdateCheckResult.NoRelease,
            UpdateCheckResult.UpToDate -> Result.success()
            is UpdateCheckResult.Failed -> Result.retry()
        }
    }
}

private object UpdateNotifier {
    fun showUpdateAvailable(context: Context, manifest: UpdateManifest): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

        val notificationManager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "App updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications when a new Miss Minutes version is available."
                }
            )
        }
        val openApp = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Miss Minutes · update available")
            .setContentText("Version ${manifest.versionName} is ready. Open Settings → Updates to install it.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Miss Minutes ${manifest.versionName} is ready. Open Settings → Updates. Your chats and app data stay in place when Android installs a compatible signed update."
                )
            )
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        return true
    }
}

private fun isTrustedGithubHost(url: HttpUrl): Boolean =
    url.isHttps && url.host in setOf(
        "github.com",
        "release-assets.githubusercontent.com"
    )

private fun readBounded(input: java.io.InputStream, maximumBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= maximumBytes) { "The response exceeded the size limit." }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private fun sha256(value: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(value).toHex()

private fun ByteArray.toHex(): String = joinToString("") { byte ->
    "%02x".format(byte.toInt() and 0xff)
}
