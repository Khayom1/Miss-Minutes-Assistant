package com.khayom1.missminutes.update

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCacheTest {
    @Test
    fun extractsOnlyPositiveVersionCodesFromVerifiedApkNames() {
        assertEquals(12L, UpdateCache.versionCodeOf(File("miss-minutes-12.apk")))
        assertNull(UpdateCache.versionCodeOf(File("miss-minutes-0.apk")))
        assertNull(UpdateCache.versionCodeOf(File("miss-minutes-12.apk.part")))
        assertNull(UpdateCache.versionCodeOf(File("unrelated.apk")))
    }

    @Test
    fun removesOnlyTheStagedApkForTheCommittedVersion() {
        val directory = Files.createTempDirectory("miss-minutes-update-cache").toFile()
        try {
            val installedVersion = File(directory, "miss-minutes-12.apk").apply { writeText("apk") }
            val partialDownload = File(directory, "miss-minutes-12.apk.part").apply { writeText("partial") }
            val newerVersion = File(directory, "miss-minutes-13.apk").apply { writeText("newer") }
            val unrelated = File(directory, "notes.txt").apply { writeText("keep") }

            assertTrue(UpdateCache.removeVerifiedApk(directory, 12L))

            assertFalse(installedVersion.exists())
            assertTrue(partialDownload.exists())
            assertTrue(newerVersion.exists())
            assertTrue(unrelated.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun invalidVersionCodeCannotDeleteAnyCachedApk() {
        val directory = Files.createTempDirectory("miss-minutes-update-cache").toFile()
        try {
            val cachedApk = File(directory, "miss-minutes-12.apk").apply { writeText("apk") }

            assertFalse(UpdateCache.removeVerifiedApk(directory, 0L))
            assertTrue(cachedApk.exists())
        } finally {
            directory.deleteRecursively()
        }
    }
}
