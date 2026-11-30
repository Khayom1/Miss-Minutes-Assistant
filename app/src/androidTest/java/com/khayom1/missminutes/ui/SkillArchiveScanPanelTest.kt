package com.khayom1.missminutes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test

class SkillArchiveScanPanelTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun importIsExplicitlyDisabledBeforeProvenanceAndPermissionReview() {
        composeRule.setContent { MaterialTheme { SkillArchiveScanPanel(AppLanguage.English) } }
        composeRule.onNodeWithTag("skill_import_disabled").assertIsDisplayed()
    }
}
