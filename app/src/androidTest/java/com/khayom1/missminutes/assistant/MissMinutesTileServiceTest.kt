package com.khayom1.missminutes.assistant

import android.content.ComponentName
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.khayom1.missminutes.MainActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MissMinutesTileServiceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun tileIsProtectedBySystemBindingPermission() {
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, MissMinutesTileService::class.java), 0)
        assertTrue(info.exported)
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", info.permission)
        assertTrue(info.enabled)
    }

    @Test fun launchTargetsOnlyOwnActivityWithoutPayload() {
        val intent = MissMinutesTileService.launcherIntent(context)
        assertEquals(ComponentName(context, MainActivity::class.java), intent.component)
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertNull(intent.extras)
        assertNull(intent.data)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        val pending = MissMinutesTileService.launcherPendingIntent(context)
        assertTrue(pending.isImmutable)
        assertEquals(context.packageName, pending.creatorPackage)
    }
}
