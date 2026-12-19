package com.khayom1.missminutes.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VeyrostAttributionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun websiteIsExposedAsARealAccessibleUrlLinkAndInvokesHandler() {
        var opened = 0
        composeRule.setContent {
            VeyrostAttribution(
                developerLabel = "Developed by VEYROST",
                companyUrl = "https://veyrost.com",
                fallbackMessage = "No browser is available.",
                onOpenWebsite = { opened++ }
            )
        }

        composeRule.onNodeWithTag("veyrost_company_link")
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher("contains the canonical URL LinkAnnotation") { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { annotated ->
                        annotated.getLinkAnnotations(0, annotated.length).any { range ->
                            (range.item as? LinkAnnotation.Url)?.url == "https://veyrost.com"
                        }
                    } == true
                }
            )
            .performClick()

        composeRule.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun websiteLaunchFailureShowsLocalizedRecoveryMessage() {
        composeRule.setContent {
            VeyrostAttribution(
                developerLabel = "Разработчик: VEYROST",
                companyUrl = "https://veyrost.com",
                fallbackMessage = "На устройстве нет доступного браузера.",
                onOpenWebsite = { error("No activity can handle ACTION_VIEW") }
            )
        }

        composeRule.onNodeWithTag("veyrost_company_link").performClick()
        composeRule.onNodeWithTag("veyrost_link_error").assertIsDisplayed()
    }
}
