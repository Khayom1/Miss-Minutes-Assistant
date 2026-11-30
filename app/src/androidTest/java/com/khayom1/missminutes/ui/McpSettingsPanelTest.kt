package com.khayom1.missminutes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class McpSettingsPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bearerTokenIsNotRestoredFromSavedInstanceState() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                McpSettingsPanel(
                    language = AppLanguage.English,
                    servers = emptyList(),
                    health = emptyList(),
                    onAddServer = { _, _, _ -> false },
                    onToggleServer = { _, _ -> },
                    onRemoveServer = {},
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("mcp_server_token").performTextInput("temporary-bearer-secret")
        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithTag("mcp_server_token").assertTextEquals("")
    }

    @Test
    fun bearerTokenIsClearedAfterSubmissionEvenWhenAddFails() {
        var submittedToken: String? = null
        composeRule.setContent {
            MaterialTheme {
                McpSettingsPanel(
                    language = AppLanguage.English,
                    servers = emptyList(),
                    health = emptyList(),
                    onAddServer = { _, _, token ->
                        submittedToken = token
                        false
                    },
                    onToggleServer = { _, _ -> },
                    onRemoveServer = {},
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("mcp_server_name").performTextInput("Local MCP")
        composeRule.onNodeWithTag("mcp_server_endpoint").performTextInput("http://127.0.0.1:8080/mcp")
        composeRule.onNodeWithTag("mcp_server_token").performTextInput("temporary-bearer-secret")
        composeRule.onNodeWithTag("mcp_server_add").performClick()

        composeRule.runOnIdle {
            assertEquals("temporary-bearer-secret", submittedToken)
        }
        composeRule.onNodeWithTag("mcp_server_token").assertTextEquals("")
    }
}
