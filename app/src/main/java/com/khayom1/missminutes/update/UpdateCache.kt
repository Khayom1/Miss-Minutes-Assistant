package com.khayom1.missminutes.update

import java.io.File

/** Helpers for the app-private APK staging cache. */
internal object UpdateCache {
    private val apkName = Regex("^miss-minutes-([1-9][0-9]*)\\.apk$")

    fun versionCodeOf(apkFile: File): Long? =
        apkName.matchEntire(apkFile.name)
            ?.groupValues
            ?.get(1)
            ?.toLongOrNull()

    /**
     * Deletes only the verified APK for the supplied version. Partial downloads
     * and other version files are deliberately left untouched.
     */
    fun removeVerifiedApk(directory: File, versionCode: Long): Boolean {
        if (versionCode <= 0L) return false
        val apkFile = File(directory, "miss-minutes-$versionCode.apk")
        return !apkFile.exists() || (apkFile.isFile && apkFile.delete())
    }
}
