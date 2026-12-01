package com.khayom1.missminutes.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * User-enabled, cross-app accessibility bridge.
 *
 * It reads the active window only when an explicit assistant tool call asks it
 * to do so. Accessibility events are deliberately not collected or retained.
 */
internal enum class ScreenActionVerification {
    VISIBLE_CHANGE,
    NO_VISIBLE_CHANGE,
    UNAVAILABLE
}

/** A changed screen proves only that the UI responded, not that the requested business outcome succeeded. */
internal fun classifyScreenActionVerification(
    before: String?,
    after: String?
): ScreenActionVerification = when {
    before.isNullOrBlank() || after.isNullOrBlank() -> ScreenActionVerification.UNAVAILABLE
    before != after -> ScreenActionVerification.VISIBLE_CHANGE
    else -> ScreenActionVerification.NO_VISIBLE_CHANGE
}

/** A GUI action may dispatch only against the exact fresh observation it was planned from. */
internal fun isScreenObservationFresh(observed: String?, current: String?): Boolean =
    !observed.isNullOrBlank() && observed == current

internal fun isAccessibilityTreeReadBudgetExceeded(
    nowUptimeMillis: Long,
    deadlineUptimeMillis: Long,
    visitedNodes: Int,
    maxNodes: Int
): Boolean = nowUptimeMillis >= deadlineUptimeMillis || visitedNodes >= maxNodes

internal fun canQueueAccessibilityTreeNode(
    visitedNodes: Int,
    queuedNodes: Int,
    maxNodes: Int
): Boolean = visitedNodes + queuedNodes < maxNodes

internal const val ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER =
    "Screen snapshot incomplete; some controls may be omitted.\n"

internal fun formatAccessibilityScreenSnapshot(
    packageName: String,
    nodeLines: List<String>,
    truncated: Boolean,
    maxCharacters: Int = 6_000,
    contextNote: String? = null
): String {
    require(maxCharacters > ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER.length)
    val contentBudget = maxCharacters - ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER.length
    val output = StringBuilder()
    val note = contextNote?.trim()?.take(180)?.takeIf { it.isNotBlank() }
    val header = buildString {
        append("Foreground application: ").append(packageName).append('\n')
        if (note != null) append(note).append('\n')
    }
    var wasTruncated = truncated
    var canAppendLines = true
    if (header.length > contentBudget) {
        output.append(header.take(contentBudget))
        wasTruncated = true
        canAppendLines = false
    } else {
        output.append(header)
    }

    if (canAppendLines) {
        for (line in nodeLines) {
            val rendered = "$line\n"
            if (output.length + rendered.length > contentBudget) {
                wasTruncated = true
                break
            }
            output.append(rendered)
        }
    }

    if (nodeLines.isEmpty()) {
        val fallback = "No readable controls were exposed by this app."
        if (output.length + fallback.length <= contentBudget) output.append(fallback)
        else wasTruncated = true
    }
    if (wasTruncated) output.append(ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER)
    return output.toString()
}

internal fun canAppendScreenFingerprint(
    currentCharacters: Int,
    nextRecordCharacters: Int,
    maxCharacters: Int
): Boolean = currentCharacters >= 0 && nextRecordCharacters >= 0 &&
    currentCharacters.toLong() + nextRecordCharacters.toLong() <= maxCharacters.toLong()

/** Only a complete snapshot actually shown to the model may authorize a GUI action. */
internal fun canIssueScreenObservationLease(
    outputTruncated: Boolean,
    renderedSnapshot: String
): Boolean = !outputTruncated &&
    !renderedSnapshot.endsWith(ACCESSIBILITY_SNAPSHOT_TRUNCATION_MARKER)

/** A stale service instance must not clear state owned by a replacement instance. */
internal fun isCurrentAccessibilityServiceInstance(
    currentService: Any?,
    candidate: Any?
): Boolean = currentService != null && currentService === candidate

class AccessibilityAutomationService : AccessibilityService() {
    private class AccessibilityNodeSnapshot(
        val nodes: List<AccessibilityNodeInfo>,
        private val parents: IdentityHashMap<AccessibilityNodeInfo, AccessibilityNodeInfo?>,
        val truncated: Boolean,
        private val ownedHandles: OwnedNodeHandles<AccessibilityNodeInfo>
    ) : AutoCloseable {
        fun parentOf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? = parents[node]

        override fun close() {
            parents.clear()
            ownedHandles.close()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        synchronized(serviceLifecycleLock) {
            screenObservationLease.clear()
            screenObservationJournal.clear()
            screenEventGeneration.incrementAndGet()
            connectedService = this
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Retain only an invalidation epoch; never read or store event text, labels, or node data.
        if (event != null) screenEventGeneration.incrementAndGet()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        synchronized(serviceLifecycleLock) {
            if (isCurrentAccessibilityServiceInstance(connectedService, this)) {
                screenEventGeneration.incrementAndGet()
                connectedService = null
                screenObservationLease.clear()
                screenObservationJournal.clear()
            }
        }
        super.onDestroy()
    }

    private fun inspectActiveWindow(): String {
        screenObservationLease.clear()
        val inspectionEventGeneration = screenEventGeneration.get()
        val root = activeRoot() ?: return failure("No accessible foreground app window is available.")
        val packageName = root.packageName?.toString().orEmpty()
        val snapshot = collectNodes(root)
        return try {
            val renderedLines = ArrayList<String>(minOf(snapshot.nodes.size, MAX_OUTPUT_NODES))
            var outputTruncated = snapshot.truncated
            val sensitiveScanDeadline = SystemClock.uptimeMillis() + MAX_SENSITIVE_FIELD_SCAN_MS
            for (node in snapshot.nodes) {
                if (renderedLines.size >= MAX_OUTPUT_NODES) {
                    outputTruncated = true
                    break
                }
                val type = node.className?.toString()?.substringAfterLast('.') ?: "View"
                val sensitiveAssessment = assessSensitiveField(node, root, sensitiveScanDeadline)
                if (sensitiveAssessment == SensitiveFieldAssessment.INDETERMINATE) {
                    outputTruncated = true
                    break
                }
                val sensitiveField = shouldRedactSensitiveField(sensitiveAssessment)
                val text = if (sensitiveField) "[authentication field redacted]" else redactSensitiveScreenText(node.text?.toString()?.trim().orEmpty())
                val description = if (sensitiveField) "" else redactSensitiveScreenText(node.contentDescription?.toString()?.trim().orEmpty())
                val hint = if (sensitiveField) "" else redactSensitiveScreenText(node.hintText?.toString()?.trim().orEmpty())
                if (text.isBlank() && description.isBlank() && hint.isBlank() &&
                    !node.isEditable && !node.isClickable && !node.isScrollable
                ) continue

                renderedLines += buildString {
                    append('[').append(type).append(']')
                    if (text.isNotBlank()) append(" text=").append(text)
                    if (description.isNotBlank() && description != text) append(" description=").append(description)
                    if (hint.isNotBlank() && hint != text && hint != description) append(" hint=").append(hint)
                    if (node.isEditable) append(" editable")
                    if (node.isFocused) append(" focused")
                    if (node.isClickable) append(" clickable")
                    if (node.isScrollable) append(" scrollable")
                }
            }
            val observedAt = SystemClock.uptimeMillis()
            val eventGenerationStable = inspectionEventGeneration == screenEventGeneration.get()
            if (!eventGenerationStable) outputTruncated = true
            val fingerprint = activeScreenFingerprint(root, snapshot)
            val journalUpdate = if (fingerprint != null) {
                screenObservationJournal.record(
                    fingerprint,
                    observedAt,
                    ScreenObservationOrigin.MODEL_INSPECTION
                )
            } else {
                null
            }
            val contextNote = buildList {
                if (journalUpdate?.changedSinceLastInspection == true) {
                    add("The foreground screen differs from the previous model observation; discard earlier target assumptions.")
                }
                if (journalUpdate?.revisitedRecentScreen == true) {
                    add("This screen matches a recent earlier screen; re-check its current state before acting.")
                }
                if (!eventGenerationStable) {
                    add("Accessibility events changed during capture; request a fresh screen observation.")
                }
            }.joinToString(" ")
            val renderedSnapshot = formatAccessibilityScreenSnapshot(
                packageName = packageName,
                nodeLines = renderedLines,
                truncated = outputTruncated,
                maxCharacters = MAX_SCREEN_CHARACTERS,
                contextNote = contextNote
            )
            if (fingerprint != null && eventGenerationStable &&
                canIssueScreenObservationLease(outputTruncated, renderedSnapshot)
            ) {
                screenObservationLease.record(fingerprint, observedAt, inspectionEventGeneration)
            } else {
                screenObservationLease.clear()
            }
            success(renderedSnapshot)
        } finally {
            snapshot.close()
        }
    }

    /**
     * Builds a bounded, on-demand fingerprint for post-action verification.
     * Credential fields are represented only by a redacted marker; only a SHA-256 digest leaves this method.
     */
    private fun activeScreenFingerprint(): String? {
        val root = activeRoot() ?: return null
        val snapshot = collectNodes(root)
        return try {
            activeScreenFingerprint(root, snapshot)
        } finally {
            snapshot.close()
        }
    }

    private fun activeScreenFingerprint(
        root: AccessibilityNodeInfo,
        snapshot: AccessibilityNodeSnapshot
    ): String? {
        if (snapshot.truncated) return null
        val output = StringBuilder(root.packageName?.toString().orEmpty())
        if (output.length > MAX_VERIFICATION_CHARACTERS) return null
        val sensitiveScanDeadline = SystemClock.uptimeMillis() + MAX_SENSITIVE_FIELD_SCAN_MS
        for (node in snapshot.nodes) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val sensitiveAssessment = assessSensitiveField(node, root, sensitiveScanDeadline)
            if (sensitiveAssessment == SensitiveFieldAssessment.INDETERMINATE) return null
            val labels = if (shouldRedactSensitiveField(sensitiveAssessment)) {
                "[redacted]"
            } else {
                nodeLabels(node).map(::redactSensitiveScreenText).distinct().joinToString("|")
            }
            val record = buildString {
                append('\n')
                    .append(node.className?.toString().orEmpty())
                    .append('@').append(bounds.toShortString())
                    .append('|').append(labels)
                    .append('|').append(node.isClickable)
                    .append('|').append(node.isEditable)
                    .append('|').append(node.isScrollable)
                    .append('|').append(node.isFocused)
                    .append('|').append(node.isChecked)
                    .append('|').append(node.isSelected)
            }
            if (!canAppendScreenFingerprint(output.length, record.length, MAX_VERIFICATION_CHARACTERS)) {
                return null
            }
            output.append(record)
        }
        val fingerprintText = output.toString()
        if (fingerprintText.isBlank()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(fingerprintText.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                val value = byte.toInt() and 0xff
                append(HEX_DIGITS[value ushr 4])
                append(HEX_DIGITS[value and 0x0f])
            }
        }
    }
    private fun clickVisibleText(requestedText: String, allowDangerousAction: Boolean): String {
        val query = requestedText.trim()
        if (query.isEmpty() || query.length > MAX_LABEL_CHARACTERS) {
            return failure("The visible control label is invalid.")
        }
        val root = activeRoot() ?: return failure("No accessible foreground app window is available.")
        val snapshot = collectNodes(root)
        return try {
            if (snapshot.truncated) {
                return failure("The screen tree snapshot exceeded its node, depth, or time budget; no click was attempted. Request a fresh screen observation.")
            }
            val allNodes = snapshot.nodes.filter { it.isVisibleToUser }
            val highRiskContext = allNodes.asSequence()
                .flatMap { nodeLabels(it).asSequence() }
                .firstOrNull(AccessibilityAutomationPolicy::isHighRiskControlLabel)
            val directRisk = AccessibilityAutomationPolicy.isHighRiskControlLabel(query)
            val contextualRisk = AccessibilityAutomationPolicy.isConfirmationControlLabel(query) &&
                !highRiskContext.isNullOrBlank()
            val isDangerous = directRisk || contextualRisk || allowDangerousAction
            val reason = when {
                directRisk -> query
                !highRiskContext.isNullOrBlank() -> highRiskContext
                else -> null
            }
            if (isDangerous && !allowDangerousAction) {
                val riskReason = reason ?: query
                val packageName = root.packageName?.toString().orEmpty()
                val saved = packageName.isNotBlank() &&
                    PendingDangerousActionStore.save(this, query, riskReason, packageName)
                return if (saved) {
                    "CONFIRMATION_REQUIRED: " + riskReason +
                        " may be destructive, financial, or affect account security. A separate confirmation is required before clicking " +
                        query + "."
                } else {
                    failure("This control is high risk and was blocked. The confirmation request could not be stored.")
                }
            }
            if (allowDangerousAction) {
                val packageName = root.packageName?.toString().orEmpty()
                if (reason.isNullOrBlank() || !PendingDangerousActionStore.consumeIfCurrentContext(
                        this,
                        query,
                        packageName,
                        reason
                    )
                ) {
                    return failure("The pending dangerous-action approval does not match this app screen or visible control.")
                }
            }
            val normalizedQuery = AccessibilityAutomationPolicy.normalize(query)
            val nodes = allNodes.filter { node ->
                !node.isPassword && nodeMatches(node, normalizedQuery)
            }
            val exact = nodes.filter { node ->
                nodeLabels(node).any { AccessibilityAutomationPolicy.normalize(it) == normalizedQuery }
            }
            val matching = if (exact.isNotEmpty()) exact else nodes
            val clickTargets = matching.mapNotNull { clickableAncestor(it, snapshot) }
                .distinctBy(::boundsKey)
            if (clickTargets.isEmpty()) return failure("No clickable control matched the requested visible label.")
            if (clickTargets.size != 1) return failure("More than one visible control matched. Use a more specific label.")
            val clicked = clickTargets.single().performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) success("Clicked the visible control: " + query)
            else failure("Android did not accept the click action.")
        } finally {
            snapshot.close()
        }
    }

    private fun enterText(requestedText: String, requestedTarget: String?): String {
        val text = requestedText
        if (text.isBlank() || text.length > MAX_TYPED_CHARACTERS) {
            return failure("Text must contain between 1 and " + MAX_TYPED_CHARACTERS + " characters.")
        }
        val root = activeRoot() ?: return failure("No accessible foreground app window is available.")
        val snapshot = collectNodes(root)
        return try {
            if (snapshot.truncated) {
                return failure("The screen tree snapshot exceeded its node, depth, or time budget; no text was entered. Request a fresh screen observation.")
            }
            val target = requestedTarget?.trim().orEmpty()
            val editable = if (target.isBlank()) {
                snapshot.nodes.filter { it.isEditable && it.isVisibleToUser && it.isFocused }
            } else {
                val normalizedTarget = AccessibilityAutomationPolicy.normalize(target)
                snapshot.nodes.filter { node ->
                    node.isEditable && node.isVisibleToUser &&
                        nodeLabels(node).any { AccessibilityAutomationPolicy.normalize(it) == normalizedTarget }
                }
            }
            if (editable.isEmpty()) return failure("No matching focused or labeled text field is available.")
            if (editable.size != 1) return failure("More than one editable field matched. Specify the field label.")
            val field = editable.single()
            val sensitiveAssessment = assessSensitiveField(
                field,
                root,
                SystemClock.uptimeMillis() + MAX_SENSITIVE_FIELD_SCAN_MS
            )
            if (!canEnterTextField(sensitiveAssessment)) {
                return failure("Authentication, credential, or incompletely classified fields are blocked from assistant text entry.")
            }
            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val changed = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            if (changed) success("Entered text into the selected field.")
            else failure("The app rejected text entry in that field.")
        } finally {
            snapshot.close()
        }
    }

    private fun scrollVisibleContent(direction: String): String {
        val root = activeRoot() ?: return failure("No accessible foreground app window is available.")
        val snapshot = collectNodes(root)
        return try {
            if (snapshot.truncated) {
                return failure("The screen tree snapshot exceeded its node, depth, or time budget; no scroll was attempted. Request a fresh screen observation.")
            }
            val scrollable = snapshot.nodes.firstOrNull { it.isScrollable }
                ?: return failure("The foreground app exposes no scrollable control.")
            val action = when (direction) {
                "down" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                "up" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                else -> return failure("Scroll direction must be up or down.")
            }
            if (scrollable.performAction(action)) success("Scrolled " + direction + ".")
            else failure("The app did not accept the scroll action.")
        } finally {
            snapshot.close()
        }
    }

    private fun redactSensitiveScreenText(value: String): String {
        if (value.isBlank()) return value
        val labeledCode = Regex(
            """(?i)((?:otp|one[- ]time|verification|security|authentication)\s*(?:code|passcode)?|код\s*(?:подтверждения|безопасности)|одноразовый\s+код)(\s*[:#-]?\s*)\d{4,8}"""
        )
        val cardNumber = Regex("""(?<!\d)(?:\d[ -]?){13,19}(?!\d)""")
        return cardNumber.replace(labeledCode.replace(value) { match ->
            match.groupValues[1] + match.groupValues[2] + "[redacted]"
        }, "[payment number redacted]")
    }

    private fun assessSensitiveField(
        node: AccessibilityNodeInfo,
        root: AccessibilityNodeInfo,
        deadlineUptimeMillis: Long
    ): SensitiveFieldAssessment {
        if (SystemClock.uptimeMillis() >= deadlineUptimeMillis) {
            return SensitiveFieldAssessment.INDETERMINATE
        }
        val ownSensitive = node.isPassword ||
            nodeLabels(node).any(AccessibilityAutomationPolicy::isSensitiveFieldLabel)
        if (ownSensitive) {
            return SensitiveFieldAssessment.SENSITIVE
        }
        if (node === root) {
            return SensitiveFieldAssessment.SAFE
        }
        if (SystemClock.uptimeMillis() >= deadlineUptimeMillis) {
            return SensitiveFieldAssessment.INDETERMINATE
        }
        val parent = node.parent ?: return SensitiveFieldAssessment.INDETERMINATE
        try {
            if (SystemClock.uptimeMillis() >= deadlineUptimeMillis) {
                return SensitiveFieldAssessment.INDETERMINATE
            }
            val childCount = parent.childCount
            var inspectedSiblings = 0
            var siblingSensitive: Boolean? = false
            while (
                canInspectSensitiveSibling(
                    childCount = childCount,
                    inspectedSiblings = inspectedSiblings,
                    nowUptimeMillis = SystemClock.uptimeMillis(),
                    deadlineUptimeMillis = deadlineUptimeMillis,
                    maxSiblings = MAX_SENSITIVE_FIELD_SIBLINGS
                )
            ) {
                val sibling = parent.getChild(inspectedSiblings)
                if (sibling == null) {
                    siblingSensitive = null
                    break
                }
                try {
                    if (SystemClock.uptimeMillis() >= deadlineUptimeMillis) {
                        siblingSensitive = null
                        break
                    }
                    if (nodeLabels(sibling).any(AccessibilityAutomationPolicy::isSensitiveFieldLabel)) {
                        siblingSensitive = true
                        break
                    }
                } finally {
                    sibling.recycle()
                }
                inspectedSiblings++
            }
            val scanComplete = isSensitiveSiblingScanComplete(
                childCount = childCount,
                inspectedSiblings = inspectedSiblings,
                nowUptimeMillis = SystemClock.uptimeMillis(),
                deadlineUptimeMillis = deadlineUptimeMillis,
                maxSiblings = MAX_SENSITIVE_FIELD_SIBLINGS
            )
            return classifySensitiveField(
                ownSensitive = false,
                siblingSensitive = siblingSensitive,
                siblingScanComplete = scanComplete
            )
        } finally {
            parent.recycle()
        }
    }

    private fun activeRoot(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        if (root.isVisibleToUser) return root
        root.recycle()
        return null
    }

    private fun collectNodes(root: AccessibilityNodeInfo): AccessibilityNodeSnapshot {
        val ownedHandles = OwnedNodeHandles<AccessibilityNodeInfo> { it.recycle() }
        val nodes = ArrayList<AccessibilityNodeInfo>(MAX_TRAVERSED_NODES)
        val parents = IdentityHashMap<AccessibilityNodeInfo, AccessibilityNodeInfo?>()
        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, Int, AccessibilityNodeInfo?>>()
        val deadline = SystemClock.uptimeMillis() + MAX_TREE_CAPTURE_MS
        var visited = 0
        var truncated = false
        var ownershipTransferred = false
        ownedHandles.own(root)
        queue.addLast(Triple(root, 0, null))
        try {
            while (queue.isNotEmpty()) {
                if (isAccessibilityTreeReadBudgetExceeded(
                        SystemClock.uptimeMillis(),
                        deadline,
                        visited,
                        MAX_TRAVERSED_NODES
                    )
                ) {
                    truncated = true
                    break
                }
                val entry = queue.removeFirst()
                val node = entry.first
                val depth = entry.second
                parents[node] = entry.third
                visited++
                if (node.isVisibleToUser) nodes += node
                val childCount = node.childCount
                if (depth >= MAX_TREE_DEPTH) {
                    if (childCount > 0) truncated = true
                    if (truncated) break
                    continue
                }
                for (index in 0 until childCount) {
                    if (isAccessibilityTreeReadBudgetExceeded(
                            SystemClock.uptimeMillis(),
                            deadline,
                            visited,
                            MAX_TRAVERSED_NODES
                        )
                    ) {
                        truncated = true
                        break
                    }
                    if (!canQueueAccessibilityTreeNode(visited, queue.size, MAX_TRAVERSED_NODES)) {
                        truncated = true
                        break
                    }
                    val child = node.getChild(index) ?: continue
                    ownedHandles.own(child)
                    queue.addLast(Triple(child, depth + 1, node))
                }
                if (truncated) break
            }
            if (queue.isNotEmpty()) truncated = true
            val snapshot = AccessibilityNodeSnapshot(nodes.toList(), parents, truncated, ownedHandles)
            ownershipTransferred = true
            return snapshot
        } finally {
            if (!ownershipTransferred) ownedHandles.close()
        }
    }

    private fun nodeLabels(node: AccessibilityNodeInfo): List<String> = buildList {
        node.text?.toString()?.trim()?.takeIf(String::isNotBlank)?.let(::add)
        node.contentDescription?.toString()?.trim()?.takeIf(String::isNotBlank)?.let(::add)
        node.hintText?.toString()?.trim()?.takeIf(String::isNotBlank)?.let(::add)
    }

    private fun nodeMatches(node: AccessibilityNodeInfo, query: String): Boolean =
        nodeLabels(node).any { label ->
            val normalized = AccessibilityAutomationPolicy.normalize(label)
            normalized == query || normalized.contains(query)
        }

    private fun clickableAncestor(
        node: AccessibilityNodeInfo,
        snapshot: AccessibilityNodeSnapshot
    ): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(MAX_CLICK_ANCESTORS) {
            val candidate = current ?: return null
            if (candidate.isClickable && candidate.isVisibleToUser) return candidate
            current = snapshot.parentOf(candidate)
        }
        return null
    }

    private fun boundsKey(node: AccessibilityNodeInfo): String {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        return bounds.toShortString()
    }

    companion object {
        private const val MAX_TRAVERSED_NODES = 160
        private const val MAX_OUTPUT_NODES = 90
        private const val MAX_TREE_DEPTH = 18
        private const val MAX_TREE_CAPTURE_MS = 250L
        private const val MAX_CLICK_ANCESTORS = 6
        private const val MAX_SCREEN_CHARACTERS = 6_000
        private const val MAX_TYPED_CHARACTERS = 4_000
        private const val MAX_LABEL_CHARACTERS = 128
        internal const val ACTION_VERIFICATION_BUDGET_MS = 4_000L
        internal const val SCREEN_OBSERVATION_LEASE_MS = 15_000L
        private const val ACTION_PHASE_TIMEOUT_MS = 1_500L
        private const val SERVICE_CALL_TIMEOUT_MS = 3_000L
        private const val MAX_VERIFICATION_CHARACTERS = 6_000
        private const val HEX_DIGITS = "0123456789abcdef"
        private const val SCREEN_VERIFY_WINDOW_MS = 750L
        private const val SCREEN_VERIFY_POLL_INTERVAL_MS = 150L
        private const val MAX_SCREEN_WATCH_SAMPLES = 6
        private val serviceLifecycleLock = Any()
        private val mainHandler = Handler(Looper.getMainLooper())
        private val repeatActionGuard = AccessibilityActionRepeatGuard()
        private val screenObservationLease = ScreenObservationLease(SCREEN_OBSERVATION_LEASE_MS)
        private val screenObservationJournal = ScreenObservationJournal()
        private val screenEventGeneration = AtomicLong(0L)

        @Volatile
        private var connectedService: AccessibilityAutomationService? = null

        fun isConnected(): Boolean = connectedService != null

        fun currentForegroundPackage(): String? {
            val result = invokeService(action = { service ->
                val root = service.activeRoot()
                if (root == null) {
                    failure("No foreground package is available.")
                } else {
                    try {
                        val packageName = root.packageName?.toString().orEmpty()
                        if (packageName.isBlank()) failure("No foreground package is available.")
                        else success(packageName)
                    } finally {
                        root.recycle()
                    }
                }
            })
            return result.takeIf { it.startsWith("OK:") }?.removePrefix("OK:")?.trim()
        }

        fun isServiceEnabled(context: Context): Boolean {
            val appContext = context.applicationContext
            val accessibilityEnabled = Settings.Secure.getInt(
                appContext.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            ) == 1
            if (!accessibilityEnabled) return false
            val expected = ComponentName(appContext, AccessibilityAutomationService::class.java)
            val services = Settings.Secure.getString(
                appContext.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return services.split(':').any { flattened ->
                ComponentName.unflattenFromString(flattened) == expected
            }
        }

        fun inspectScreen(): String = invokeService(action = { it.inspectActiveWindow() })

        fun clickText(text: String, allowDangerousAction: Boolean = false): String =
            invokeVerifiedAction(actionFingerprint("click", text, allowDangerousAction.toString())) {
                it.clickVisibleText(text, allowDangerousAction)
            }

        fun typeText(text: String, target: String?): String =
            invokeVerifiedAction(actionFingerprint("type", target.orEmpty(), text)) {
                it.enterText(text, target)
            }

        fun scrollScreen(direction: String): String =
            invokeVerifiedAction(actionFingerprint("scroll", direction)) {
                it.scrollVisibleContent(direction)
            }

        fun pressBack(): String = invokeVerifiedAction(actionFingerprint("back")) { service ->
            if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) success("Pressed Back.")
            else failure("Android did not accept the Back action.")
        }

        /**
         * A successful AccessibilityNodeInfo action is not proof that the app reached the requested state.
         * Compare bounded screen snapshots and report only an observed UI response, never business success.
         */
        private fun invokeVerifiedAction(actionKey: String, action: (AccessibilityAutomationService) -> String): String {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                return unverified("GUI actions must run on a worker thread so screen verification never blocks the main thread.")
            }
            val startedAt = SystemClock.uptimeMillis()
            val beforeEventGeneration = AtomicLong(-1L)
            val beforeResponse = invokeService(
                action = { service ->
                    val generation = screenEventGeneration.get()
                    val fingerprint = service.activeScreenFingerprint()
                    if (fingerprint != null && generation == screenEventGeneration.get()) {
                        beforeEventGeneration.set(generation)
                        success(fingerprint)
                    } else {
                        failure("The foreground screen could not be captured consistently.")
                    }
                },
                timeoutMillis = ACTION_PHASE_TIMEOUT_MS
            )
            val before = beforeResponse.takeIf { it.startsWith("OK:") }?.removePrefix("OK: ")
            if (before == null) {
                screenObservationLease.clear()
                return failure("The foreground screen could not be captured before the action; no action was attempted.")
            }
            val expectedEventGeneration = beforeEventGeneration.get()
            if (expectedEventGeneration < 0L ||
                !screenObservationLease.consume(
                    before,
                    SystemClock.uptimeMillis(),
                    screenEventGeneration.get()
                )
            ) {
                return failure("No fresh one-shot screen observation is available, an accessibility event occurred, or the foreground screen changed after inspection. Call inspect_screen again before taking an action.")
            }

            val screenScopedActionKey = actionFingerprint("screen_action", actionKey, before)
            if (!repeatActionGuard.tryBegin(screenScopedActionKey)) {
                return unverified("The same GUI action was attempted twice on this unchanged screen. It was blocked to prevent a retry loop; inspect the screen before trying again.")
            }

            val actionResult = invokeService(
                action = { service ->
                    if (screenEventGeneration.get() != expectedEventGeneration) {
                        failure("An accessibility event occurred after the screen was inspected; no action was dispatched. Inspect the screen again.")
                    } else {
                        val currentFingerprint = service.activeScreenFingerprint()
                        if (screenEventGeneration.get() != expectedEventGeneration) {
                            failure("An accessibility event occurred during the final screen check; no action was dispatched. Inspect the screen again.")
                        } else if (!isScreenObservationFresh(before, currentFingerprint)) {
                            failure("The foreground screen changed after the initial observation; no action was dispatched. Inspect the screen and request a fresh observation.")
                        } else {
                            action(service)
                        }
                    }
                },
                timeoutMillis = ACTION_PHASE_TIMEOUT_MS
            )
            if (actionResult.startsWith("UNVERIFIED:")) return actionResult
            if (!actionResult.startsWith("OK:")) {
                repeatActionGuard.abort(screenScopedActionKey)
                return actionResult
            }

            val elapsed = SystemClock.uptimeMillis() - startedAt
            val remaining = ACTION_VERIFICATION_BUDGET_MS - elapsed
            if (remaining <= 0L) {
                return unverified("Android accepted the action, but the verification budget expired. Inspect the screen before retrying.")
            }
            val watchDecision = awaitScreenChange(before, minOf(SCREEN_VERIFY_WINDOW_MS, remaining))
            val summary = actionResult.removePrefix("OK:").trim()
            val verification = when (watchDecision) {
                ScreenChangeWatchDecision.CHANGED -> ScreenActionVerification.VISIBLE_CHANGE
                ScreenChangeWatchDecision.NO_CHANGE -> ScreenActionVerification.NO_VISIBLE_CHANGE
                ScreenChangeWatchDecision.WAITING,
                ScreenChangeWatchDecision.UNAVAILABLE -> ScreenActionVerification.UNAVAILABLE
            }
            repeatActionGuard.complete(
                screenScopedActionKey,
                visibleChange = verification == ScreenActionVerification.VISIBLE_CHANGE
            )
            return when (verification) {
                ScreenActionVerification.VISIBLE_CHANGE -> observed(
                    "$summary A visible screen change was observed; the requested business outcome is not independently verified."
                )
                ScreenActionVerification.NO_VISIBLE_CHANGE -> unverified(
                    "$summary Android accepted the action, but no visible screen change was detected within the verification window. Inspect the screen before retrying."
                )
                ScreenActionVerification.UNAVAILABLE -> unverified(
                    "$summary Android accepted the action, but follow-up screen verification was unavailable. Inspect the screen before retrying."
                )
            }
        }

        /** Hash action inputs before they enter the in-memory retry guard; typed text is never retained. */
        private fun actionFingerprint(vararg parts: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            parts.forEach { part ->
                val bytes = part.toByteArray(Charsets.UTF_8)
                digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
                digest.update(0.toByte())
                digest.update(bytes)
            }
            val output = StringBuilder()
            digest.digest().forEach { byte ->
                val value = byte.toInt() and 0xff
                output.append(HEX_DIGITS[value ushr 4])
                output.append(HEX_DIGITS[value and 0x0f])
            }
            return output.toString()
        }

        /**
         * The worker waits on a bounded latch while the main handler performs short,
         * on-demand reads. The Android main thread is never blocked by this verification wait.
         */
        private fun awaitScreenChange(before: String, timeoutMillis: Long): ScreenChangeWatchDecision {
            if (timeoutMillis <= 0L || Looper.myLooper() == Looper.getMainLooper()) {
                return ScreenChangeWatchDecision.UNAVAILABLE
            }
            val startedAt = SystemClock.uptimeMillis()
            val watch = ScreenChangeWatch(
                baselineFingerprint = before,
                startedAtUptimeMillis = startedAt,
                windowMillis = minOf(timeoutMillis, SCREEN_VERIFY_WINDOW_MS),
                maxSamples = MAX_SCREEN_WATCH_SAMPLES
            )
            val result = AtomicReference(ScreenChangeWatchDecision.UNAVAILABLE)
            val finished = CountDownLatch(1)
            lateinit var poll: Runnable
            poll = Runnable {
                val now = SystemClock.uptimeMillis()
                val current = connectedService?.activeScreenFingerprint()
                val decision = watch.observe(current, now)
                if (decision == ScreenChangeWatchDecision.CHANGED && current != null) {
                    screenObservationJournal.record(current, now, ScreenObservationOrigin.POST_ACTION)
                }
                if (decision != ScreenChangeWatchDecision.WAITING) {
                    result.set(decision)
                    finished.countDown()
                } else if (!mainHandler.postDelayed(poll, SCREEN_VERIFY_POLL_INTERVAL_MS)) {
                    result.set(ScreenChangeWatchDecision.UNAVAILABLE)
                    finished.countDown()
                }
            }
            if (!mainHandler.postDelayed(poll, minOf(SCREEN_VERIFY_POLL_INTERVAL_MS, timeoutMillis))) {
                return ScreenChangeWatchDecision.UNAVAILABLE
            }
            val completed = try {
                finished.await(timeoutMillis, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                mainHandler.removeCallbacks(poll)
                Thread.currentThread().interrupt()
                false
            }
            if (!completed) mainHandler.removeCallbacks(poll)
            return if (completed) result.get() else ScreenChangeWatchDecision.UNAVAILABLE
        }

        private fun invokeService(
            action: (AccessibilityAutomationService) -> String,
            timeoutMillis: Long = SERVICE_CALL_TIMEOUT_MS
        ): String {
            val service = connectedService ?: return failure("Accessibility service is not connected.")
            if (Looper.myLooper() == Looper.getMainLooper()) {
                return runCatching { action(service) }.getOrElse {
                    failure("The foreground app could not be controlled safely.")
                }
            }
            val result = AtomicReference<String?>()
            val latch = CountDownLatch(1)
            val gate = AccessibilityInvocationGate()
            val posted = mainHandler.post {
                try {
                    if (gate.tryStart()) {
                        result.set(
                            runCatching { action(service) }.getOrElse {
                                failure("The foreground app could not be controlled safely.")
                            }
                        )
                    }
                } finally {
                    gate.finish()
                    latch.countDown()
                }
            }
            if (!posted) {
                gate.abandonIfPending()
                return failure("Android's UI automation thread is unavailable.")
            }
            val completed = try {
                latch.await(timeoutMillis.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                val abandonedBeforeStart = gate.abandonIfPending()
                Thread.currentThread().interrupt()
                return if (abandonedBeforeStart) {
                    failure("The accessibility action was cancelled before it started.")
                } else {
                    unverified("The accessibility action had already started when interrupted. Its outcome is uncertain; inspect the screen before retrying.")
                }
            }
            if (!completed) {
                val abandonedBeforeStart = gate.abandonIfPending()
                if (abandonedBeforeStart) {
                    return failure("The accessibility action timed out before it started and was cancelled.")
                }
                return result.get()
                    ?: unverified("The accessibility action started but did not finish before the timeout. Its outcome is uncertain; inspect the screen before retrying.")
            }
            return result.get() ?: failure("The accessibility action returned no result.")
        }

        private fun success(message: String): String = "OK: " + message

        private fun observed(message: String): String = "OBSERVED: " + message

        private fun unverified(message: String): String = "UNVERIFIED: " + message

        private fun failure(message: String): String = "ERROR: " + message
    }
}

/** Conservative guard for destructive actions and normalized visible labels. */
object AccessibilityAutomationPolicy {
    private val dangerousLabels = listOf(
        "delete", "remove", "erase", "wipe", "factory reset", "reset device",
        "purchase", "buy now", "payment", "pay now", "send money", "transfer money",
        "withdraw", "subscribe", "unsubscribe", "cancel subscription", "sign out",
        "log out", "logout", "deactivate account", "change password", "revoke access",
        "place order", "checkout", "start trial", "start free trial", "donate",
        "authorize payment", "grant access", "allow access", "permission",
        "access contacts", "access location", "access camera", "access microphone",
        "record audio", "record video", "take pictures", "send you notifications",
        "photos and videos", "nearby devices", "manage all files", "notification access",
        "read sms", "send sms", "make and manage phone calls", "display over other apps",
        "удалить", "стереть", "сброс настроек", "стереть данные", "удалить данные",
        "оплатить", "платёж", "платеж", "купить", "покупка", "перевести деньги",
        "перевод средств", "вывести средства", "снять деньги", "отменить подписку",
        "выйти из аккаунта", "деактивировать", "сменить пароль", "изменить пароль",
        "разрешить доступ", "предоставить доступ", "разрешения приложения",
        "записывать аудио", "записывать видео", "делать фотографии", "отправлять уведомления",
        "фото и видео", "устройства поблизости", "управление всеми файлами", "доступ к уведомлениям",
        "читать sms", "отправлять sms", "совершать телефонные звонки", "поверх других приложений",
        "нест кардан", "пок кардан", "пардохт", "интиқоли пул", "фиристодани пул",
        "пул фиристодан", "баромадан аз ҳисоб", "иваз кардани рамз",
        "иҷозати дастрасӣ", "дастрасӣ ба тамосҳо", "дастрасӣ ба макон",
        "дастрасӣ ба камера", "дастрасӣ ба микрофон", "сабти садо", "сабти видео",
        "аксҳо ва видео", "огоҳиҳо фиристодан", "ирсоли огоҳиҳо", "дастгоҳҳои наздик", "идора кардани ҳамаи файлҳо",
        "хондани sms", "ирсоли sms", "зангҳои телефон", "болои барномаҳои дигар"
    )

    fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    fun isHighRiskControlLabel(label: String): Boolean {
        val normalized = normalize(label)
        return dangerousLabels.any { normalized.contains(normalize(it)) }
    }

    fun isConfirmationControlLabel(label: String): Boolean =
        normalize(label) in setOf(
            "confirm", "continue", "proceed", "ok", "yes", "submit", "allow", "grant", "accept",
            "подтвердить", "продолжить", "да", "ок", "подтверждаю", "разрешить", "предоставить", "принять",
            "тасдиқ", "идома", "ҳа", "иҷозат", "розӣ"
        )

    private val sensitiveFieldLabels = listOf(
        "password", "passcode", "passphrase", "pin", "pin code", "security pin",
        "one time code", "one-time code", "one time password", "one-time password",
        "verification code", "security code", "authentication code", "recovery code",
        "backup code", "otp", "cvv", "cvc", "card number", "bank account number",
        "api key", "secret key", "private key", "access token", "seed phrase",
        "пароль", "код подтверждения", "одноразовый код", "код безопасности",
        "код восстановления", "резервный код", "пин", "пин код", "номер карты",
        "номер банковского счета", "ключ api", "секретный ключ", "закрытый ключ",
        "токен доступа", "рамзи тасдиқ", "рамзи тасдик", "рамзи якдафъаина",
        "рамзи амният", "рамзи барқарорсозӣ", "рамзи баркарорсози",
        "рақами корт", "раками корт", "калиди api", "калиди махфӣ",
        "калиди махфи", "калиди хусусӣ", "калимаи махфӣ", "токени дастрасӣ"
    )

    fun isSensitiveFieldLabel(label: String): Boolean {
        val normalized = normalize(label)
        return normalized.isNotBlank() && sensitiveFieldLabels.any { sensitive ->
            normalized == normalize(sensitive) || normalized.contains(normalize(sensitive))
        }
    }

    fun isExplicitDangerousActionConfirmation(command: String, pendingReason: String): Boolean {
        val normalizedCommand = normalize(command)
        if (normalizedCommand.isBlank() || normalize(pendingReason).isBlank()) return false
        val explicitPhrases = listOf(
            "i confirm", "yes i confirm", "yes confirm", "confirm",
            "подтверждаю", "да подтверждаю", "подтверждаю действие",
            "тасдиқ мекунам", "тасдик мекунам", "ҳа тасдиқ", "ҳа тасдик"
        )
        val explicit = explicitPhrases.any { phrase ->
            normalizedCommand == phrase || normalizedCommand.startsWith(phrase + " ")
        }
        return explicit || normalizedCommand in setOf("yes", "да", "ҳа", "ха")
    }
}
