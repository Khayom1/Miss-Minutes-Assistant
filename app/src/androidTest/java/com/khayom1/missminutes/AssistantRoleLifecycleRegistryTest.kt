package com.khayom1.missminutes

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.khayom1.missminutes.ui.AssistantRolePanelState
import com.khayom1.missminutes.ui.AssistantRoleSettingsPanel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Panel-only lifecycle reaction; the real ActivityScenario gate remains separate. */
@RunWith(AndroidJUnit4::class)
class AssistantRoleLifecycleRegistryTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class DiagnosticOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun syntheticResumeRefreshesOnlyReadOnlyRoleStatus() {
        Log.i("RoleLifecycleDiagnostic", "registry: test body entered after rule launch")
        val reads = AtomicInteger()
        val requests = AtomicInteger()
        val state = AtomicReference(AssistantRolePanelState(available = true, held = true))
        lateinit var owner: DiagnosticOwner
        composeRule.runOnUiThread {
            owner = DiagnosticOwner()
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    AssistantRoleSettingsPanel(
                        readRole = { reads.incrementAndGet(); state.get() },
                        createRequest = { requests.incrementAndGet(); null },
                    )
                }
            }
            val request = composeRule.activity.getString(R.string.miss_minutes_assistant_role_request)
            val held = composeRule.activity.getString(R.string.miss_minutes_assistant_role_held)
            val available = composeRule.activity.getString(R.string.miss_minutes_assistant_role_available)
            val unavailable = composeRule.activity.getString(R.string.miss_minutes_assistant_role_unavailable)
            composeRule.onNodeWithText(held).assertIsDisplayed()
            composeRule.onNodeWithText(request).assertIsNotEnabled()
            composeRule.waitForIdle()
            assertTrue("Initial read occurred", reads.get() >= 1)

            fun syntheticResume(label: String, next: AssistantRolePanelState) {
                val before = reads.get()
                composeRule.runOnIdle {
                    Log.i("RoleLifecycleDiagnostic", "registry: $label pause")
                    owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                    state.set(next)
                }
                composeRule.waitForIdle()
                assertEquals("$label pause does not refresh", before, reads.get())
                assertEquals("$label pause does not request", 0, requests.get())
                composeRule.runOnIdle {
                    Log.i("RoleLifecycleDiagnostic", "registry: $label resume")
                    owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                }
                composeRule.waitForIdle()
                assertEquals("$label one read per resume", before + 1, reads.get())
                assertEquals("$label no role request", 0, requests.get())
            }
            syntheticResume("held-to-available", AssistantRolePanelState(available = true, held = false))
            composeRule.onNodeWithText(available).assertIsDisplayed()
            composeRule.onNodeWithText(request).assertIsEnabled()
            syntheticResume("available-to-held", AssistantRolePanelState(available = true, held = true))
            composeRule.onNodeWithText(held).assertIsDisplayed()
            composeRule.onNodeWithText(request).assertIsNotEnabled()
            syntheticResume("held-to-unavailable", AssistantRolePanelState(available = false, held = false))
            composeRule.onNodeWithText(unavailable).assertIsDisplayed()
            composeRule.onNodeWithText(request).assertIsNotEnabled()
            assertEquals(0, requests.get())
        } finally {
            composeRule.runOnUiThread {
                // Tear down this test-owned lifecycle; the hosting Activity is not moved.
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
        }
    }
}
