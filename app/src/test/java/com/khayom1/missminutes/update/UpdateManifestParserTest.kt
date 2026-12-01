package com.khayom1.missminutes.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UpdateManifestParserTest {
    private fun manifest(
        packageName: String = "com.khayom1.missminutes",
        apkUrl: String = "https://github.com/Khayom1/Miss-Minutes-Assistant/releases/download/v0.4.0/Miss-Minutes.apk",
        sha256: String = "a".repeat(64)
    ): String = """
        {
          "schemaVersion": 1,
          "packageName": "$packageName",
          "versionCode": 4,
          "versionName": "0.4.0",
          "apkUrl": "$apkUrl",
          "sha256": "$sha256",
          "releaseNotes": "Settings and update improvements"
        }
    """.trimIndent()

    @Test
    fun acceptsOnlyAWellFormedOfficialReleaseManifest() {
        val parsed = UpdateManifestParser.parse(manifest(), "com.khayom1.missminutes")

        assertEquals(4L, parsed.versionCode)
        assertEquals("0.4.0", parsed.versionName)
        assertEquals("a".repeat(64), parsed.sha256)
    }

    @Test
    fun rejectsAnotherPackageIdentity() {
        assertThrows(IllegalArgumentException::class.java) {
            UpdateManifestParser.parse(manifest(packageName = "com.example.other"), "com.khayom1.missminutes")
        }
    }

    @Test
    fun rejectsNonHttpsOrUntrustedDownloadHosts() {
        assertThrows(IllegalArgumentException::class.java) {
            UpdateManifestParser.parse(
                manifest(apkUrl = "http://github.com/Khayom1/Miss-Minutes-Assistant/releases/download/v0.4.0/Miss-Minutes.apk"),
                "com.khayom1.missminutes"
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            UpdateManifestParser.parse(
                manifest(apkUrl = "https://example.com/Miss-Minutes.apk"),
                "com.khayom1.missminutes"
            )
        }
    }

    @Test
    fun rejectsInvalidChecksumAndUnexpectedReleasePath() {
        assertThrows(IllegalArgumentException::class.java) {
            UpdateManifestParser.parse(manifest(sha256 = "not-a-checksum"), "com.khayom1.missminutes")
        }
        assertThrows(IllegalArgumentException::class.java) {
            UpdateManifestParser.parse(
                manifest(apkUrl = "https://github.com/Khayom1/Miss-Minutes-Assistant/archive/refs/heads/main.zip"),
                "com.khayom1.missminutes"
            )
        }
    }

    @Test
    fun acceptsApkVersionMetadataOnlyWhenBothFieldsMatchManifest() {
        val parsed = UpdateManifestParser.parse(manifest(), "com.khayom1.missminutes")

        validateApkVersionMetadata(parsed, apkVersionCode = 4L, apkVersionName = "0.4.0")

        assertThrows(IllegalArgumentException::class.java) {
            validateApkVersionMetadata(parsed, apkVersionCode = 5L, apkVersionName = "0.4.0")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateApkVersionMetadata(parsed, apkVersionCode = 4L, apkVersionName = "0.3.9")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateApkVersionMetadata(parsed, apkVersionCode = 4L, apkVersionName = null)
        }
    }
}
