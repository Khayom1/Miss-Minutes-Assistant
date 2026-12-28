package com.khayom1.missminutes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.khayom1.missminutes.agent.AgentNodeStatus
import com.khayom1.missminutes.agent.AgentTaskStatus

@Composable
internal fun AgentTaskRecoveryNotice(
    taskStatus: AgentTaskStatus?,
    nodeStatuses: Collection<AgentNodeStatus>,
    language: AppLanguage
) {
    val notice = agentTaskRecoveryNotice(taskStatus, nodeStatuses, language) ?: return
    Text(
        text = notice,
        modifier = Modifier
            .testTag("agent_task_recovery_notice")
            .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium
    )
}
