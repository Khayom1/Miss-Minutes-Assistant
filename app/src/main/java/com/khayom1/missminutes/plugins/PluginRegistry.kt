package com.khayom1.missminutes.plugins

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Closed-world plugin dispatcher. Only handlers compiled into the app can run;
 * manifests are declarative schemas and never load or execute third-party code.
 */
class PluginRegistry(
    handlers: Collection<PluginActionHandler>,
    private val consentStore: PluginConsentStore,
    private val auditLog: PluginAuditLog,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val globalCallsPerMinute: Int = 12,
    private val maxInputCharacters: Int = 2_000,
    private val maxOutputCharacters: Int = 4_000,
    private val accessChecker: PluginAccessChecker = PluginAccessChecker { _, _ ->
        PluginAccessDecision.Unavailable("Runtime access checker is not configured.")
    }
) {
    private val handlersById = handlers.associateBy { it.actionId }
    private val manifests = linkedMapOf<String, PluginManifest>()
    private val globalCallTimes = ArrayDeque<Long>()
    private val pluginCallTimes = mutableMapOf<String, ArrayDeque<Long>>()
    private val activeExecutions = mutableMapOf<String, MutableSet<Future<PluginActionOutput>>>()

    init {
        require(handlersById.size == handlers.size) { "Duplicate compiled plugin action handler." }
        require(globalCallsPerMinute > 0)
        require(maxInputCharacters > 0)
        require(maxOutputCharacters > 0)
    }

    @Synchronized
    fun install(manifest: PluginManifest): Boolean {
        val snapshot = snapshotManifest(manifest)
        validateManifest(snapshot)
        if (manifests.containsKey(snapshot.id)) return false
        manifests[snapshot.id] = snapshot
        return true
    }

    /**
     * Revocation is a security-reducing operation and remains available even if
     * the plugin is currently absent from the in-memory registry.
     */
    @Synchronized
    fun revokeConsent(pluginId: String): Boolean {
        if (!PLUGIN_ID.matches(pluginId)) return false
        val mutableStore = consentStore as? MutablePluginConsentStore ?: return false
        return try {
            mutableStore.setGranted(pluginId, false)
            cancelExecutionsLocked(pluginId)
            record(PluginAuditEntry(clockMillis(), pluginId, "consent", "consent_revoked"))
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Removes the manifest only after the persisted grant has been revoked. */
    @Synchronized
    fun uninstall(pluginId: String): Boolean {
        if (!manifests.containsKey(pluginId)) return false
        val mutableStore = consentStore as? MutablePluginConsentStore ?: return false
        return try {
            mutableStore.setGranted(pluginId, false)
            cancelExecutionsLocked(pluginId)
            manifests.remove(pluginId)
            pluginCallTimes.remove(pluginId)
            record(PluginAuditEntry(clockMillis(), pluginId, "uninstall", "uninstalled"))
            true
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun installedPlugins(): List<PluginManifest> = manifests.values.map(::snapshotManifest)

    /** Connect is a one-time user action. The durable grant is reused for later turns. */
    @Synchronized
    fun connect(pluginId: String): Boolean {
        val manifest = manifests[pluginId] ?: return false
        val mutableStore = consentStore as? MutablePluginConsentStore ?: return false
        when (consentState(manifest.id)) {
            true -> return true
            false -> Unit
            null -> return false
        }
        val now = clockMillis()
        if (!record(PluginAuditEntry(now, manifest.id, "connection", "connect_requested"))) return false
        return try {
            mutableStore.setGranted(manifest.id, true)
            if (record(PluginAuditEntry(now, manifest.id, "connection", "connected"))) {
                true
            } else {
                mutableStore.setGranted(manifest.id, false)
                false
            }
        } catch (_: Exception) {
            record(PluginAuditEntry(now, manifest.id, "connection", "connect_failed"))
            false
        }
    }

    @Synchronized
    fun isConnected(pluginId: String): Boolean =
        manifests.containsKey(pluginId) && consentState(pluginId) == true

    @Synchronized
    fun connectedPlugins(): List<PluginManifest> =
        manifests.values.filter { consentState(it.id) == true }.sortedBy { it.id }.map(::snapshotManifest)

    /**
     * Full local catalog for the assistant and settings UI. It describes only
     * actions backed by compiled handlers; imported metadata cannot create code.
     */
    @Synchronized
    fun toolCatalog(): List<PluginToolDescriptor> = manifests.values
        .sortedBy { it.id }
        .flatMap { manifest ->
            manifest.actions.sortedBy { it.id }.mapNotNull { action ->
                val handler = handlersById[action.id]
                    ?.takeIf { it.capability == action.capability }
                    ?: return@mapNotNull null
                val access = inspectAccess(manifest.id, action)
                PluginToolDescriptor(
                    toolName = stableToolName(manifest.id, action.id),
                    pluginId = manifest.id,
                    actionId = action.id,
                    pluginName = manifest.displayName,
                    description = manifest.description,
                    capability = handler.capability,
                    arguments = handler.argumentSchema.toMap(),
                    requiresConfirmation = action.requiresConfirmation || handler.requiresConfirmation || action.capability.requiresConfirmation,
                    connected = consentState(manifest.id) == true,
                    access = access,
                    sideEffect = action.requiresConfirmation || handler.requiresConfirmation ||
                        action.capability.requiresConfirmation || handler.sideEffect
                )
            }
        }

    /** Connected tools are discovered automatically; callers do not pick plugins per message. */
    @Synchronized
    fun connectedTools(): List<PluginToolDescriptor> =
        toolCatalog().filter { it.connected }

    /** Tools ready for immediate execution with currently available access. */
    @Synchronized
    fun readyTools(): List<PluginToolDescriptor> =
        connectedTools().filter { it.access is PluginAccessDecision.Granted }

    /**
     * Validates and schedules while holding the registry lock, then waits without
     * holding it. Revocation and uninstall can therefore cancel in-flight calls
     * instead of waiting for the plugin timeout to expire.
     */
    fun execute(request: PluginExecutionRequest): PluginExecutionResult {
        val now = clockMillis()
        val selected = synchronized(this) {
            val manifest = manifests[request.pluginId]
                ?: return denied(
                    now, request, null, "Plugin is not installed.",
                    PluginExecutionStatus.PLUGIN_NOT_INSTALLED
                )
            val action = manifest.actions.firstOrNull { it.id == request.actionId }
                ?: return denied(
                    now, request, null, "Plugin action is not allowlisted.",
                    PluginExecutionStatus.ACTION_NOT_ALLOWED
                )
            val handler = handlersById[action.id]
                ?: return denied(
                    now, request, action, "Plugin action handler is unavailable.",
                    PluginExecutionStatus.HANDLER_UNAVAILABLE
                )

            when (consentState(manifest.id)) {
                true -> Unit
                false -> return denied(
                    now, request, action,
                    "Plugin is installed but not connected. Connect it once in Plugin settings.",
                    PluginExecutionStatus.PLUGIN_NOT_CONNECTED
                )
                null -> return denied(
                    now, request, action,
                    "Plugin consent could not be verified safely.",
                    PluginExecutionStatus.ACCESS_UNAVAILABLE
                )
            }
            Triple(manifest, action, handler)
        }
        val (manifest, action, handler) = selected

        val access = inspectAccess(manifest.id, action)
        when (access) {
            PluginAccessDecision.Granted -> Unit
            is PluginAccessDecision.PermissionRequired -> return denied(
                now, request, action, access.explanation,
                PluginExecutionStatus.PERMISSION_REQUIRED, access
            )
            is PluginAccessDecision.UserAuthorizationRequired -> return denied(
                now, request, action, access.explanation,
                PluginExecutionStatus.USER_AUTHORIZATION_REQUIRED, access
            )
            is PluginAccessDecision.CredentialRequired -> return denied(
                now, request, action, access.explanation,
                PluginExecutionStatus.CREDENTIAL_REQUIRED, access
            )
            is PluginAccessDecision.Unavailable -> return denied(
                now, request, action, access.explanation,
                PluginExecutionStatus.ACCESS_UNAVAILABLE, access
            )
        }

        val confirmationRequired = action.requiresConfirmation ||
            handler.requiresConfirmation || action.capability.requiresConfirmation
        if (confirmationRequired && !request.userConfirmed) {
            return denied(
                now, request, action, "This action requires explicit confirmation.",
                PluginExecutionStatus.CONFIRMATION_REQUIRED
            )
        }
        val validationError = validateArguments(action, request.arguments)
        if (validationError != null) return denied(
            now, request, action, validationError, PluginExecutionStatus.INVALID_ARGUMENTS
        )
        if (handler.capability != action.capability) {
            return denied(
                now, request, action, "Plugin capability binding does not match.",
                PluginExecutionStatus.CAPABILITY_MISMATCH
            )
        }

        val task = synchronized(this) {
            val currentManifest = manifests[request.pluginId]
                ?: return denied(
                    now, request, null, "Plugin was uninstalled before execution.",
                    PluginExecutionStatus.PLUGIN_NOT_INSTALLED
                )
            if (currentManifest != manifest) {
                return denied(
                    now, request, action, "Plugin registration changed before execution.",
                    PluginExecutionStatus.ACTION_NOT_ALLOWED
                )
            }
            when (consentState(manifest.id)) {
                true -> Unit
                false -> return denied(
                    now, request, action, "Plugin connection was revoked before execution.",
                    PluginExecutionStatus.PLUGIN_NOT_CONNECTED
                )
                null -> return denied(
                    now, request, action, "Plugin consent could not be verified safely.",
                    PluginExecutionStatus.ACCESS_UNAVAILABLE
                )
            }

            // Check again immediately before dispatch, after any time spent validating input.
            when (val currentAccess = inspectAccess(manifest.id, action)) {
                PluginAccessDecision.Granted -> Unit
                is PluginAccessDecision.PermissionRequired -> return denied(
                    now, request, action, currentAccess.explanation,
                    PluginExecutionStatus.PERMISSION_REQUIRED, currentAccess
                )
                is PluginAccessDecision.UserAuthorizationRequired -> return denied(
                    now, request, action, currentAccess.explanation,
                    PluginExecutionStatus.USER_AUTHORIZATION_REQUIRED, currentAccess
                )
                is PluginAccessDecision.CredentialRequired -> return denied(
                    now, request, action, currentAccess.explanation,
                    PluginExecutionStatus.CREDENTIAL_REQUIRED, currentAccess
                )
                is PluginAccessDecision.Unavailable -> return denied(
                    now, request, action, currentAccess.explanation,
                    PluginExecutionStatus.ACCESS_UNAVAILABLE, currentAccess
                )
            }

            prune(globalCallTimes, now)
            val localTimes = pluginCallTimes.getOrPut(manifest.id) { ArrayDeque() }
            prune(localTimes, now)
            if (globalCallTimes.size >= globalCallsPerMinute ||
                localTimes.size >= manifest.maxCallsPerMinute
            ) {
                return denied(
                    now, request, action, "Plugin rate limit reached.",
                    PluginExecutionStatus.RATE_LIMITED
                )
            }

            if (!record(PluginAuditEntry(now, manifest.id, action.id, "requested"))) {
                return PluginExecutionResult(
                    false, "Plugin audit is unavailable; execution was blocked.", action.capability,
                    PluginExecutionStatus.AUDIT_UNAVAILABLE
                )
            }
            globalCallTimes.addLast(now)
            localTimes.addLast(now)

            try {
                EXECUTOR.submit<PluginActionOutput> {
                    handler.execute(request.arguments.toMap())
                }.also { submitted ->
                    activeExecutions.getOrPut(manifest.id) { linkedSetOf() }.add(submitted)
                }
            } catch (_: RejectedExecutionException) {
                record(PluginAuditEntry(now, manifest.id, action.id, "capacity_exceeded"))
                return PluginExecutionResult(
                    false, "Plugin execution capacity is full.", action.capability,
                    PluginExecutionStatus.EXECUTION_CAPACITY_EXCEEDED
                )
            }
        }

        return try {
            val output = task.get(manifest.maxExecutionMillis, TimeUnit.MILLISECONDS)
            if (output.message.length > maxOutputCharacters) {
                record(PluginAuditEntry(now, manifest.id, action.id, "oversized_output"))
                PluginExecutionResult(
                    false, "Plugin output exceeded the allowed size.", action.capability,
                    PluginExecutionStatus.OUTPUT_REJECTED
                )
            } else {
                val resultStatus = output.status?.takeIf { it != PluginExecutionStatus.SUCCEEDED }
                    ?: if (output.success) PluginExecutionStatus.SUCCEEDED else PluginExecutionStatus.FAILED
                val completedSuccessfully = output.success && resultStatus == PluginExecutionStatus.SUCCEEDED
                record(
                    PluginAuditEntry(
                        now,
                        manifest.id,
                        action.id,
                        if (completedSuccessfully) "success" else resultStatus.name.lowercase()
                    )
                )
                PluginExecutionResult(
                    completedSuccessfully,
                    output.message,
                    action.capability,
                    resultStatus
                )
            }
        } catch (_: TimeoutException) {
            cancelTask(task)
            val unverifiedGuiAction = action.capability == PluginCapability.ACCESSIBILITY_AUTOMATION &&
                handler.sideEffect
            val timeoutStatus = if (unverifiedGuiAction) {
                PluginExecutionStatus.ACTION_UNVERIFIED
            } else {
                PluginExecutionStatus.TIMED_OUT
            }
            val timeoutMessage = if (unverifiedGuiAction) {
                "Accessibility action exceeded its execution budget; it may have been dispatched, so its outcome is unverified. Inspect the screen before retrying."
            } else {
                "Plugin exceeded its execution budget."
            }
            record(
                PluginAuditEntry(
                    now,
                    manifest.id,
                    action.id,
                    if (unverifiedGuiAction) "action_unverified_timeout" else "timeout"
                )
            )
            PluginExecutionResult(false, timeoutMessage, action.capability, timeoutStatus)
        } catch (_: CancellationException) {
            record(PluginAuditEntry(now, manifest.id, action.id, "cancelled"))
            PluginExecutionResult(
                false, "Plugin operation was cancelled.", action.capability,
                PluginExecutionStatus.CANCELLED
            )
        } catch (error: ExecutionException) {
            val cause = error.cause
            val outcome = if (cause is SecurityException) "permission_denied" else "failed"
            record(PluginAuditEntry(now, manifest.id, action.id, outcome))
            PluginExecutionResult(
                false,
                if (cause is SecurityException) "Android denied this plugin operation." else "Plugin operation failed safely.",
                action.capability,
                PluginExecutionStatus.FAILED
            )
        } catch (_: InterruptedException) {
            cancelTask(task)
            Thread.currentThread().interrupt()
            record(PluginAuditEntry(now, manifest.id, action.id, "cancelled"))
            PluginExecutionResult(
                false, "Plugin operation was cancelled.", action.capability,
                PluginExecutionStatus.CANCELLED
            )
        } finally {
            synchronized(this) {
                activeExecutions[manifest.id]?.let { executions ->
                    executions.remove(task)
                    if (executions.isEmpty()) activeExecutions.remove(manifest.id)
                }
            }
        }
    }

    private fun denied(
        now: Long,
        request: PluginExecutionRequest,
        action: PluginActionSpec?,
        message: String,
        status: PluginExecutionStatus = PluginExecutionStatus.FAILED,
        accessDecision: PluginAccessDecision? = null
    ): PluginExecutionResult {
        action?.let {
            val outcome = when (status) {
                PluginExecutionStatus.PERMISSION_REQUIRED -> "permission_required"
                PluginExecutionStatus.USER_AUTHORIZATION_REQUIRED -> "user_authorization_required"
                PluginExecutionStatus.CREDENTIAL_REQUIRED -> "credential_required"
                PluginExecutionStatus.PLUGIN_NOT_CONNECTED -> "not_connected"
                PluginExecutionStatus.CONFIRMATION_REQUIRED -> "confirmation_required"
                else -> "denied"
            }
            record(PluginAuditEntry(now, request.pluginId, request.actionId, outcome))
        }
        return PluginExecutionResult(
            false,
            message,
            action?.capability ?: PluginCapability.DEVICE_INFORMATION,
            status,
            accessDecision
        )
    }

    /** Returns null when consent storage cannot be trusted; callers always fail closed. */
    private fun consentState(pluginId: String): Boolean? = try {
        consentStore.isGranted(pluginId)
    } catch (_: Exception) {
        null
    }

    private fun inspectAccess(pluginId: String, action: PluginActionSpec): PluginAccessDecision =
        try {
            accessChecker.inspect(pluginId, action)
        } catch (_: Exception) {
            PluginAccessDecision.Unavailable("Access could not be verified safely.")
        }

    /** Called with the registry monitor held. */
    private fun cancelExecutionsLocked(pluginId: String) {
        activeExecutions[pluginId]?.toList()?.forEach(::cancelTask)
    }

    private fun cancelTask(task: Future<PluginActionOutput>) {
        task.cancel(true)
        if (task is Runnable) EXECUTOR.remove(task)
        EXECUTOR.purge()
    }

    private fun snapshotManifest(manifest: PluginManifest): PluginManifest = manifest.copy(
        capabilities = manifest.capabilities.toSet(),
        actions = manifest.actions.map { action ->
            action.copy(
                arguments = action.arguments.mapValues { (_, field) ->
                    field.copy(allowedValues = field.allowedValues.toSet())
                }
            )
        }
    )

    private fun stableToolName(pluginId: String, actionId: String): String {
        val stableId = java.util.UUID.nameUUIDFromBytes(
            "$pluginId::$actionId".toByteArray(Charsets.UTF_8)
        ).toString().replace("-", "")
        return "plugin_$stableId"
    }

    private fun record(entry: PluginAuditEntry): Boolean = try {
        auditLog.append(entry)
        true
    } catch (_: Exception) {
        false
    }

    private fun prune(times: ArrayDeque<Long>, now: Long) {
        while (times.isNotEmpty() && now - times.first() >= 60_000L) times.removeFirst()
    }

    private fun validateManifest(manifest: PluginManifest) {
        require(PLUGIN_ID.matches(manifest.id)) { "Invalid plugin id." }
        require(VERSION.matches(manifest.version)) { "Invalid plugin version." }
        require(manifest.displayName.isNotBlank() && manifest.displayName.length <= 64)
        require(manifest.description.isNotBlank() && manifest.description.length <= 240)
        require(manifest.actions.isNotEmpty() && manifest.actions.size <= 16)
        require(manifest.maxCallsPerMinute in 1..12)
        require(manifest.maxExecutionMillis in 1L..5_000L)
        require(manifest.actions.map { it.id }.distinct().size == manifest.actions.size)
        require(manifest.capabilities == manifest.actions.map { it.capability }.toSet())
        manifest.actions.forEach { action ->
            require(ACTION_ID.matches(action.id)) { "Invalid action id." }
            val handler = handlersById[action.id]
            require(handler != null && handler.capability == action.capability) {
                "Action is not backed by a compiled allowlisted handler."
            }
            require(action.arguments == handler.argumentSchema) {
                "Manifest argument schema does not match the compiled handler schema."
            }
            require(action.arguments.size <= 8)
            action.arguments.forEach { (key, field) ->
                require(key == field.name && FIELD_ID.matches(key))
                require(field.maxLength in 1..maxInputCharacters)
                require(field.minimum == null || field.maximum == null || field.minimum <= field.maximum)
                require(field.allowedValues.size <= 32)
                when (field.type) {
                    PluginValueType.STRING -> require(field.minimum == null && field.maximum == null)
                    PluginValueType.INTEGER -> require(field.allowedValues.isEmpty())
                    PluginValueType.BOOLEAN -> require(
                        field.minimum == null && field.maximum == null && field.allowedValues.isEmpty()
                    )
                }
            }
        }
    }

    private fun validateArguments(
        action: PluginActionSpec,
        values: Map<String, PluginValue>
    ): String? {
        if (values.keys.any { it !in action.arguments }) return "Unknown plugin argument."
        val totalText = values.values.filterIsInstance<PluginValue.Text>().sumOf { it.value.length }
        if (totalText > maxInputCharacters) return "Plugin input exceeded the allowed size."
        for ((name, spec) in action.arguments) {
            val value = values[name]
            if (value == null) {
                if (spec.required) return "Required plugin argument is missing."
                continue
            }
            when (spec.type) {
                PluginValueType.STRING -> {
                    val text = (value as? PluginValue.Text)?.value ?: return "Plugin argument type mismatch."
                    if (text.length > spec.maxLength) return "Plugin argument is too long."
                    if (spec.allowedValues.isNotEmpty() && text !in spec.allowedValues) {
                        return "Plugin argument value is not allowed."
                    }
                }
                PluginValueType.INTEGER -> {
                    val number = (value as? PluginValue.Number)?.value ?: return "Plugin argument type mismatch."
                    if (spec.minimum != null && number < spec.minimum) return "Plugin argument is below its allowed range."
                    if (spec.maximum != null && number > spec.maximum) return "Plugin argument is above its allowed range."
                }
                PluginValueType.BOOLEAN -> if (value !is PluginValue.Flag) {
                    return "Plugin argument type mismatch."
                }
            }
        }
        return null
    }

    private companion object {
        private val EXECUTOR = ThreadPoolExecutor(
            2,
            2,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(4),
            ThreadFactory { runnable ->
                Thread(runnable, "miss-minutes-plugin").apply { isDaemon = true }
            },
            ThreadPoolExecutor.AbortPolicy()
        )
        val PLUGIN_ID = Regex("^[a-z][a-z0-9_.-]{2,63}$")
        val ACTION_ID = Regex("^[a-z][a-z0-9_.-]{1,47}$")
        val FIELD_ID = Regex("^[a-z][a-zA-Z0-9_]{0,31}$")
        val VERSION = Regex("^\\d+\\.\\d+\\.\\d+$")
    }
}
