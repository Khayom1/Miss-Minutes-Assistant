package com.khayom1.missminutes.mcp

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidMcpCredentialVaultTest {
    @Test
    fun encryptedTokenCannotBeMovedToAnotherServerId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("mcp_credentials_v1", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val vault = AndroidMcpCredentialVault(context)
        val originalServerId = "aabbccddeeff"
        val otherServerId = "112233445566"

        try {
            assertTrue(vault.save(originalServerId, "test-bearer-token"))
            val ciphertext = preferences.getString(originalServerId, null)
            assertTrue(!ciphertext.isNullOrBlank())
            preferences.edit().putString(otherServerId, ciphertext).commit()

            assertNull(vault.load(otherServerId))
            assertEquals("test-bearer-token", vault.load(originalServerId))
        } finally {
            preferences.edit().clear().commit()
        }
    }
}
