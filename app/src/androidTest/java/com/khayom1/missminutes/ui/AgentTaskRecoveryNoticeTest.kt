package com.khayom1.missminutes.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.khayom1.missminutes.agent.AgentNodeStatus
import com.khayom1.missminutes.agent.AgentTaskStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Status values only. No task, plugin, worker, permission or external action. */
@RunWith(AndroidJUnit4::class)
class AgentTaskRecoveryNoticeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun exactRecoveryStatusAnnouncesOneNoticeAndUpdatesLanguage() {
        val task = mutableStateOf<AgentTaskStatus?>(AgentTaskStatus.RECOVERY_REQUIRED)
        val nodes = mutableStateOf(listOf(AgentNodeStatus.RECOVERY_REQUIRED))
        val language = mutableStateOf(AppLanguage.English)
        composeRule.setContent {
            MaterialTheme {
                AgentTaskRecoveryNotice(task.value, nodes.value, language.value)
            }
        }
        val expected = mapOf(
            AppLanguage.English to "A previous external action may already have taken effect. Verify its actual effect before any manual retry.",
            AppLanguage.Russian to "Предыдущее внешнее действие могло уже иметь последствия. Проверьте его фактический результат перед любой ручной повторной попыткой.",
            AppLanguage.Tajik to "Амали берунии пешина шояд аллакай таъсир расонда бошад. Пеш аз ҳар кӯшиши такрории дастӣ натиҷаи воқеии онро санҷед."
        )
        for ((locale, text) in expected) {
            composeRule.runOnIdle { language.value = locale }
            composeRule.onAllNodesWithTag("agent_task_recovery_notice").assertCountEquals(1)
            val notice = composeRule.onNodeWithTag("agent_task_recovery_notice")
            notice.assertIsDisplayed().assertTextEquals(text)
            assertEquals(LiveRegionMode.Polite, notice.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        }
        composeRule.runOnIdle { task.value = AgentTaskStatus.RUNNING }
        composeRule.onAllNodesWithTag("agent_task_recovery_notice").assertCountEquals(1)
        composeRule.runOnIdle { nodes.value = listOf(AgentNodeStatus.FAILED) }
        composeRule.onAllNodesWithTag("agent_task_recovery_notice").assertCountEquals(0)
        composeRule.runOnIdle {
            task.value = AgentTaskStatus.RECOVERY_REQUIRED
            nodes.value = emptyList()
        }
        composeRule.onAllNodesWithTag("agent_task_recovery_notice").assertCountEquals(1)
        composeRule.runOnIdle { task.value = null }
        composeRule.onAllNodesWithTag("agent_task_recovery_notice").assertCountEquals(0)
    }
}
