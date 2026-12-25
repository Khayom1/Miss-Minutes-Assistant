package com.khayom1.missminutes

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.khayom1.missminutes.ui.AssistantRolePanelState
import com.khayom1.missminutes.ui.AssistantRoleSettingsPanel
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantRoleSettingsPanelTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun returningFromSettingsRefreshesReadOnlyStatusAndNeverRequestsTheRole() {
        Log.i("RoleLifecycleDiagnostic", "real: test body entered after rule launch")
        var state = AssistantRolePanelState(available = true, held = true)
        val reads = AtomicInteger()
        val requests = AtomicInteger()
        composeRule.setContent {
            AssistantRoleSettingsPanel(
                readRole = { reads.incrementAndGet(); state },
                createRequest = { requests.incrementAndGet(); null },
            )
        }
        val request = composeRule.activity.getString(R.string.miss_minutes_assistant_role_request)
        val held = composeRule.activity.getString(R.string.miss_minutes_assistant_role_held)
        val available = composeRule.activity.getString(R.string.miss_minutes_assistant_role_available)
        val unavailable = composeRule.activity.getString(R.string.miss_minutes_assistant_role_unavailable)
        composeRule.onNodeWithText(held).assertIsDisplayed()
        composeRule.onNodeWithText(request).assertIsNotEnabled()

        fun resumeWith(label: String, next: AssistantRolePanelState) {
            val scenario = composeRule.activityRule.scenario
            val before = reads.get()
            Log.i("RoleLifecycleDiagnostic", "real: $label before STARTED, state=${scenario.state}")
            scenario.moveToState(Lifecycle.State.STARTED)
            Log.i("RoleLifecycleDiagnostic", "real: $label reached STARTED, state=${scenario.state}")
            scenario.onActivity { state = next }
            Log.i("RoleLifecycleDiagnostic", "real: $label before RESUMED, state=${scenario.state}")
            scenario.moveToState(Lifecycle.State.RESUMED)
            Log.i("RoleLifecycleDiagnostic", "real: $label reached RESUMED, state=${scenario.state}")
            composeRule.waitForIdle()
            assertEquals(before + 1, reads.get())
        }

        resumeWith("held-to-available", AssistantRolePanelState(available = true, held = false))
        composeRule.onNodeWithText(available).assertIsDisplayed()
        composeRule.onNodeWithText(request).assertIsEnabled()
        resumeWith("available-to-held", AssistantRolePanelState(available = true, held = true))
        composeRule.onNodeWithText(held).assertIsDisplayed()
        composeRule.onNodeWithText(request).assertIsNotEnabled()
        resumeWith("held-to-unavailable", AssistantRolePanelState(available = false, held = false))
        composeRule.onNodeWithText(unavailable).assertIsDisplayed()
        composeRule.onNodeWithText(request).assertIsNotEnabled()
        assertEquals(0, requests.get())
    }
}
