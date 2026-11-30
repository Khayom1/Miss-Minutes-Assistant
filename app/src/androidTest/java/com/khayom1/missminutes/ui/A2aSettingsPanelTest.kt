package com.khayom1.missminutes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import com.khayom1.missminutes.a2a.A2aAgentConfig
import com.khayom1.missminutes.a2a.A2aAgentHealth
import com.khayom1.missminutes.a2a.A2aStoredTask

class A2aSettingsPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun corruptStorageWarningDisablesMutationControls() {
        composeRule.setContent {
            MaterialTheme {
                A2aSettingsPanel(
                    language = AppLanguage.English,
                    agents = emptyList(),
                    health = emptyList(),
                    storageError = true,
                    onAddAgent = { _, _ -> false },
                    onToggleAgent = { _, _ -> },
                    onRemoveAgent = {},
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("a2a_storage_error").assertIsDisplayed()
        composeRule.onNodeWithTag("a2a_agent_add").assertIsNotEnabled()
    }

    @Test
    fun addUsesOnlyNameAndEndpoint() {
        var receivedName = ""
        var receivedEndpoint = ""
        composeRule.setContent {
            MaterialTheme {
                A2aSettingsPanel(
                    language = AppLanguage.English,
                    agents = emptyList(),
                    health = emptyList(),
                    storageError = false,
                    onAddAgent = { name, endpoint ->
                        receivedName = name
                        receivedEndpoint = endpoint
                        true
                    },
                    onToggleAgent = { _, _ -> },
                    onRemoveAgent = {},
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("a2a_agent_name").performTextInput("Research")
        composeRule.onNodeWithTag("a2a_agent_endpoint").performTextInput("https://agent.example/a2a")
        composeRule.onNodeWithTag("a2a_agent_add").assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertEquals("Research", receivedName)
            assertEquals("https://agent.example/a2a", receivedEndpoint)
        }
    }

    @Test
    fun discoveryCooldownStatusIsVisible() {
        val agent = A2aAgentConfig(
            id = "aabbccddeeff",
            name = "Research",
            endpointUrl = "https://agent.example/a2a"
        )
        composeRule.setContent {
            MaterialTheme {
                A2aSettingsPanel(
                    language = AppLanguage.English,
                    agents = listOf(agent),
                    health = listOf(A2aAgentHealth(agent.id, "Retry delayed", connected = false)),
                    storageError = false,
                    onAddAgent = { _, _ -> false },
                    onToggleAgent = { _, _ -> },
                    onRemoveAgent = {},
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithText("Retry delayed").assertIsDisplayed()
    }

    @Test
    fun persistedTaskHistoryShowsTaskIdAndState() {
        val task = A2aStoredTask("aabbccddeeff", "Research", "task-123", "working", 1_800_000_000_000)
        composeRule.setContent {
            MaterialTheme {
                A2aSettingsPanel(
                    language = AppLanguage.English,
                    agents = emptyList(),
                    health = emptyList(),
                    tasks = listOf(task),
                    storageError = false,
                    onAddAgent = { _, _ -> false },
                    onToggleAgent = { _, _ -> },
                    onRemoveAgent = {},
                    onRefresh = {}
                )
            }
        }
        composeRule.onNodeWithText("Task ID: task-123", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("State: working").assertIsDisplayed()
    }
}
