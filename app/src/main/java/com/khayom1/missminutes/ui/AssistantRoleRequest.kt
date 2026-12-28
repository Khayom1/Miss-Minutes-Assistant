package com.khayom1.missminutes.ui

import android.content.ActivityNotFoundException

/** Main-thread click scope only. Not role/permission ownership. */
internal class AssistantRoleRequestScope {
    var isCurrent: Boolean = true
        private set
    fun retire() { isCurrent = false }
}

internal enum class AssistantRoleRequestOutcome { RETIRED, NO_REQUEST, LAUNCHED, UNAVAILABLE }

/** One deliberate request attempt. Platform inability is not user denial. */
internal fun <T : Any> submitAssistantRoleRequest(
    current: () -> Boolean,
    create: () -> T?,
    launch: (T) -> Unit
): AssistantRoleRequestOutcome {
    if (!current()) return AssistantRoleRequestOutcome.RETIRED
    fun failure() = if (current()) AssistantRoleRequestOutcome.UNAVAILABLE
        else AssistantRoleRequestOutcome.RETIRED
    val request = try {
        create()
    } catch (_: ActivityNotFoundException) {
        return failure()
    } catch (_: SecurityException) {
        return failure()
    }
    if (!current()) return AssistantRoleRequestOutcome.RETIRED
    if (request == null) return AssistantRoleRequestOutcome.NO_REQUEST
    return try {
        launch(request)
        AssistantRoleRequestOutcome.LAUNCHED
    } catch (_: ActivityNotFoundException) {
        failure()
    } catch (_: SecurityException) {
        failure()
    }
}
