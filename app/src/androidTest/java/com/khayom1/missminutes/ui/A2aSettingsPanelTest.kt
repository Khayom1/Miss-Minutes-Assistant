package com.khayom1.missminutes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class A2aSettingsPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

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
}
