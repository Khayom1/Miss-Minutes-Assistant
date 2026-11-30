package com.khayom1.missminutes

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManifestPermissionArchitectureTest {
    @Test
    fun android14IsTheMinimumAndTargetSdkMatchesTheConfiguredApi36Toolchain() {
        val applicationInfo = InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationInfo

        assertEquals(34, applicationInfo.minSdkVersion)
        assertEquals(36, applicationInfo.targetSdkVersion)
        assertTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    }

    @Test
    fun appRequestsOnlyThePermissionsUsedByItsVisibleFeatures() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val permissions = packageInfo.requestedPermissions.orEmpty().toSet()

        val requiredPermissions = setOf(
            Manifest.permission.INTERNET,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.SYSTEM_ALERT_WINDOW,
            Manifest.permission.FOREGROUND_SERVICE,
            Manifest.permission.FOREGROUND_SERVICE_MICROPHONE,
            Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE,
            "com.android.alarm.permission.SET_ALARM"
        )
        assertTrue(permissions.containsAll(requiredPermissions))

        val prohibitedPermissions = setOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            Manifest.permission.CAMERA,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.SCHEDULE_EXACT_ALARM,
            Manifest.permission.USE_EXACT_ALARM,
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
        )
        assertTrue("Unexpected sensitive permission declared: " + permissions.intersect(prohibitedPermissions), permissions.intersect(prohibitedPermissions).isEmpty())
    }

    @Test
    fun highRiskSmsAndAccessibilityEntryPointsAreNotDeclared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
        )

        assertTrue(
            packageInfo.services.orEmpty().none {
                it.permission == Manifest.permission.BIND_ACCESSIBILITY_SERVICE
            }
        )
        assertTrue(
            packageInfo.receivers.orEmpty().none {
                it.name.endsWith("IncomingSmsReceiver")
            }
        )
    }

    @Test
    fun recognitionServiceIsProtectedByThePlatformBindingPermission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, com.khayom1.missminutes.assistant.MissMinutesRecognitionService::class.java),
            0
        )

        assertTrue(info.exported)
        assertEquals("android.permission.BIND_SPEECH_RECOGNITION_SERVICE", info.permission)
    }

    @Test
    fun exportedComponentsUseOnlyTheirRequiredSystemBindingPermissions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageManager = context.packageManager
        val voiceService = packageManager.getServiceInfo(
            ComponentName(context, com.khayom1.missminutes.assistant.MissMinutesVoiceInteractionService::class.java),
            0
        )
        assertTrue(voiceService.exported)
        assertEquals("android.permission.BIND_VOICE_INTERACTION", voiceService.permission)

        val sessionService = packageManager.getServiceInfo(
            ComponentName(context, com.khayom1.missminutes.assistant.MissMinutesVoiceInteractionSessionService::class.java),
            0
        )
        assertTrue(sessionService.exported)
        assertEquals("android.permission.BIND_VOICE_INTERACTION", sessionService.permission)

        val wakeService = packageManager.getServiceInfo(
            ComponentName(context, com.khayom1.missminutes.voice.MissMinutesWakeWordService::class.java),
            0
        )
        assertFalse(wakeService.exported)
        assertTrue(
            wakeService.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0
        )

        val overlayService = packageManager.getServiceInfo(
            ComponentName(context, com.khayom1.missminutes.overlay.MissMinutesOverlayService::class.java),
            0
        )
        assertFalse(overlayService.exported)
        assertTrue(
            overlayService.foregroundServiceType and android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE != 0
        )
    }

    @Test
    fun appDoesNotDeclareAnUnimplementedNotificationListenerService() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES
        )
        val notificationListenerPermission = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"

        assertFalse(
            packageInfo.services.orEmpty().any { it.permission == notificationListenerPermission }
        )
    }
}
