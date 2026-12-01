package com.khayom1.missminutes.github

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class GitHubAccount(
    val login: String,
    val name: String?
)

internal data class GitHubRepository(
    val fullName: String,
    val isPrivate: Boolean,
    val defaultBranch: String,
    val htmlUrl: String
)

internal data class GitHubConnectionSnapshot(
    val account: GitHubAccount,
    val repositories: List<GitHubRepository>
)

/**
 * Direct, read-only GitHub REST access. The personal access token is encrypted
 * with a non-exportable Android Keystore key and is never logged or sent elsewhere.
 */
internal class GitHubConnectionManager(context: Context) {
    private val appContext = context.applicationContext
    private val tokenVault = AndroidGitHubTokenVault(appContext)
    private val preferences = appContext.getSharedPreferences(
        "github_connection_metadata_v1",
        Context.MODE_PRIVATE
    )
    private val client = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    fun isConnected(): Boolean = tokenVault.load() != null

    fun cachedSnapshot(): GitHubConnectionSnapshot? {
        val login = preferences.getString(KEY_LOGIN, null)?.takeIf { it.matches(LOGIN_PATTERN) }
            ?: return null
        val name = preferences.getString(KEY_NAME, null)
        return GitHubConnectionSnapshot(GitHubAccount(login, name), emptyList())
    }

    suspend fun connect(rawToken: String): GitHubConnectionSnapshot = withContext(Dispatchers.IO) {
        val token = rawToken.trim()
        require(isValidTokenShape(token)) { "Invalid GitHub token format." }
        val account = fetchAccount(token)
        val repositories = fetchRepositories(token)
        check(tokenVault.save(token)) { "Could not store the GitHub token securely." }
        val saved = preferences.edit()
            .putString(KEY_LOGIN, account.login)
            .putString(KEY_NAME, account.name)
            .commit()
        if (!saved) {
            tokenVault.remove()
            throw IOException("Could not save GitHub connection metadata.")
        }
        GitHubConnectionSnapshot(account, repositories)
    }

    suspend fun refresh(): GitHubConnectionSnapshot = withContext(Dispatchers.IO) {
        val token = tokenVault.load() ?: throw SecurityException("GitHub is not connected.")
        val account = fetchAccount(token)
        val repositories = fetchRepositories(token)
        check(
            preferences.edit()
                .putString(KEY_LOGIN, account.login)
                .putString(KEY_NAME, account.name)
                .commit()
        ) { "Could not update GitHub connection metadata." }
        GitHubConnectionSnapshot(account, repositories)
    }

    fun disconnect(): Boolean {
        val tokenRemoved = tokenVault.remove()
        val metadataRemoved = preferences.edit().clear().commit()
        return tokenRemoved && metadataRemoved
    }

    private fun fetchAccount(token: String): GitHubAccount {
        val json = JSONObject(get("/user", token))
        val login = json.optString("login").takeIf { it.matches(LOGIN_PATTERN) }
            ?: throw SecurityException("GitHub returned an invalid account.")
        val name = json.optString("name").takeIf { it.isNotBlank() && it != "null" }?.take(120)
        return GitHubAccount(login, name)
    }

    private fun fetchRepositories(token: String): List<GitHubRepository> {
        val json = JSONArray(
            get("/user/repos?per_page=20&sort=updated&affiliation=owner%2Ccollaborator%2Corganization_member", token)
        )
        return buildList {
            for (index in 0 until json.length()) {
                val item = json.optJSONObject(index) ?: continue
                val fullName = item.optString("full_name")
                val htmlUrl = item.optString("html_url")
                if (!fullName.matches(REPOSITORY_PATTERN) ||
                    !htmlUrl.startsWith("https://github.com/")
                ) continue
                val branch = item.optString("default_branch")
                    .takeIf { it.isNotBlank() && it != "null" }
                    ?.take(100) ?: "unknown"
                add(
                    GitHubRepository(
                        fullName = fullName,
                        isPrivate = item.optBoolean("private", false),
                        defaultBranch = branch,
                        htmlUrl = htmlUrl
                    )
                )
            }
        }.take(MAX_REPOSITORIES)
    }

    private fun get(path: String, token: String): String {
        require(path.startsWith("/") && !path.contains(".."))
        val request = Request.Builder()
            .url(API_BASE + path)
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Miss-Minutes-Android")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                when (response.code) {
                    401 -> throw SecurityException("GitHub rejected the token.")
                    403 -> throw SecurityException("GitHub denied access or rate limit was reached.")
                    404 -> throw SecurityException("GitHub resource was not found or is not accessible.")
                    else -> throw IOException("GitHub request failed with HTTP ${response.code}.")
                }
            }
            val body = response.body ?: throw IOException("GitHub returned an empty response.")
            return readBounded(body)
        }
    }

    private fun readBounded(body: ResponseBody): String {
        val output = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_RESPONSE_BYTES) {
                    throw IOException("GitHub response exceeded the size limit.")
                }
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    private fun isValidTokenShape(token: String): Boolean =
        token.length in 20..255 &&
            token.none { it.isWhitespace() || it.isISOControl() } &&
            (token.startsWith("github_pat_") || token.startsWith("ghp_"))

    private companion object {
        const val API_BASE = "https://api.github.com"
        const val KEY_LOGIN = "login"
        const val KEY_NAME = "name"
        const val MAX_RESPONSE_BYTES = 1_048_576
        const val MAX_REPOSITORIES = 20
        val LOGIN_PATTERN = Regex("^[A-Za-z0-9-]{1,39}$")
        val REPOSITORY_PATTERN = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
    }
}

private class AndroidGitHubTokenVault(context: Context) {
    private val preferences = context.getSharedPreferences(
        "github_token_vault_v1",
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun save(token: String): Boolean {
        if (token.length !in 20..255) return false
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.updateAAD(ASSOCIATED_DATA)
            val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val packed = cipher.iv + encrypted
            preferences.edit()
                .putString(TOKEN_KEY, Base64.encodeToString(packed, Base64.NO_WRAP))
                .commit()
        }.getOrDefault(false)
    }

    @Synchronized
    fun load(): String? {
        val encoded = preferences.getString(TOKEN_KEY, null) ?: return null
        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > IV_BYTES + TAG_BYTES)
            val iv = packed.copyOfRange(0, IV_BYTES)
            val ciphertext = packed.copyOfRange(IV_BYTES, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            cipher.updateAAD(ASSOCIATED_DATA)
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
                .takeIf { it.length in 20..255 }
        }.getOrNull()
    }

    @Synchronized
    fun remove(): Boolean = preferences.edit().remove(TOKEN_KEY).commit()

    private fun getOrCreateKey(): SecretKey {
        val keyStore = java.security.KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "miss_minutes_github_token_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TOKEN_KEY = "encrypted_token"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        val ASSOCIATED_DATA = "com.khayom1.missminutes:github:personal-access-token:v1"
            .toByteArray(Charsets.UTF_8)
    }
}
