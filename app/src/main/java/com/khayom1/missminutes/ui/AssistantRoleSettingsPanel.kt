package com.khayom1.missminutes.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.khayom1.missminutes.R
import com.khayom1.missminutes.assistant.AndroidAssistantRole

internal data class AssistantRolePanelState(val available: Boolean, val held: Boolean)

@Composable
internal fun AssistantRoleSettingsPanel(
    readRole: (Context) -> AssistantRolePanelState = { context ->
        AssistantRolePanelState(AndroidAssistantRole.isAvailable(context), AndroidAssistantRole.isHeld(context))
    },
    createRequest: (Context) -> Intent? = AndroidAssistantRole::createRequestIntent,
) {
    val context = LocalContext.current
    var role by remember(context) { mutableStateOf(readRole(context)) }
    val (available, held) = role
    var resultMessage by remember { mutableStateOf<String?>(null) }
    val roleNotGrantedMessage = stringResource(R.string.miss_minutes_assistant_role_not_granted)
    val roleRequestUnavailableMessage = stringResource(R.string.miss_minutes_assistant_role_request_unavailable)
    val lifecycleOwner = LocalLifecycleOwner.current
    val requestScope = remember(context, lifecycleOwner) { AssistantRoleRequestScope() }
    DisposableEffect(requestScope) {
        onDispose { requestScope.retire() }
    }
    fun requestCurrent(): Boolean =
        requestScope.isCurrent && lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED

    fun refreshRoleState(): AssistantRolePanelState {
        val latest = readRole(context)
        if (role != latest) resultMessage = null
        role = latest
        return latest
    }

    // A return from Android Settings is not a request for any new role.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshRoleState() }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        resultMessage = if (refreshRoleState().held) null else roleNotGrantedMessage
    }

    val status = when {
        held -> stringResource(R.string.miss_minutes_assistant_role_held)
        !available -> stringResource(R.string.miss_minutes_assistant_role_unavailable)
        else -> stringResource(R.string.miss_minutes_assistant_role_available)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(R.string.miss_minutes_assistant_role_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.miss_minutes_assistant_role_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                status,
                color = if (held) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            resultMessage?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Button(
                onClick = {
                    val outcome = submitAssistantRoleRequest(
                        current = ::requestCurrent,
                        create = { createRequest(context) },
                        launch = { roleLauncher.launch(it) }
                    )
                    if ((outcome == AssistantRoleRequestOutcome.NO_REQUEST ||
                            outcome == AssistantRoleRequestOutcome.UNAVAILABLE) && requestCurrent()) {
                        // The old null-intent path already performed one read;
                        // a platform launch failure may also refresh read-only.
                        val latest = try {
                            readRole(context)
                        } catch (_: ActivityNotFoundException) {
                            null
                        } catch (_: SecurityException) {
                            null
                        }
                        if (requestCurrent()) {
                            if (latest != null) {
                                if (role != latest) resultMessage = null
                                role = latest
                            }
                            resultMessage = when {
                                latest?.held == true -> null
                                latest == null || outcome == AssistantRoleRequestOutcome.UNAVAILABLE ->
                                    roleRequestUnavailableMessage
                                else -> roleNotGrantedMessage
                            }
                        }
                    }
                },
                enabled = available && !held,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.miss_minutes_assistant_role_request))
            }
        }
    }
}
