package com.khayom1.missminutes

import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.khayom1.missminutes.ui.AssistantRolePanelState
import com.khayom1.missminutes.ui.AssistantRoleSettingsPanel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic panel rejection; no real role manager, role request or Android launch. */
@RunWith(AndroidJUnit4::class)
class AssistantRoleRequestFailureTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test fun missingPlatformRequestIsVisibleWithoutAutomaticRetry() {
        val state = AtomicReference(AssistantRolePanelState(available = true, held = false))
        val reads = AtomicInteger()
        val attempts = AtomicInteger()
        composeRule.setContent {
            AssistantRoleSettingsPanel(
                readRole = { reads.incrementAndGet(); state.get() },
                createRequest = {
                    attempts.incrementAndGet()
                    throw ActivityNotFoundException("synthetic, no activity requested")
                }
            )
        }
        val request = composeRule.activity.getString(R.string.miss_minutes_assistant_role_request)
        val failure = composeRule.activity.getString(R.string.miss_minutes_assistant_role_request_unavailable)
        val denied = composeRule.activity.getString(R.string.miss_minutes_assistant_role_not_granted)
        val held = composeRule.activity.getString(R.string.miss_minutes_assistant_role_held)
        composeRule.onNodeWithText(request).assertIsEnabled()
        composeRule.waitForIdle()
        val before = reads.get()
        assertEquals(0, attempts.get())
        composeRule.onNodeWithText(request).performClick()
        val failureNotice = composeRule.onNodeWithText(failure)
        failureNotice.assertIsDisplayed()
        assertEquals(LiveRegionMode.Polite, failureNotice.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        composeRule.onNodeWithText(denied).assertDoesNotExist()
        composeRule.onNodeWithText(request).assertIsEnabled()
        composeRule.waitForIdle()
        assertEquals(1, attempts.get())
        assertEquals(before+1, reads.get())
        // Recheck only when the user deliberately clicks again. A fresh read
        // may observe an already-held role without claiming the failed launch granted it.
        composeRule.runOnIdle { state.set(AssistantRolePanelState(available = true, held = true)) }
        composeRule.onNodeWithText(request).performClick()
        composeRule.onNodeWithText(held).assertIsDisplayed()
        composeRule.onNodeWithText(request).assertIsNotEnabled()
        composeRule.onNodeWithText(failure).assertDoesNotExist()
        composeRule.waitForIdle()
        assertEquals(2, attempts.get())
        assertEquals(before+2, reads.get())
    }
}
