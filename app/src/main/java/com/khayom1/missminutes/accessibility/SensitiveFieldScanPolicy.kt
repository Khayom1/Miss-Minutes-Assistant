package com.khayom1.missminutes.accessibility

internal enum class SensitiveFieldAssessment {
    SAFE,
    SENSITIVE,
    INDETERMINATE
}

internal const val MAX_SENSITIVE_FIELD_SIBLINGS = 32
internal const val MAX_SENSITIVE_FIELD_SCAN_MS = 100L

internal fun shouldRedactSensitiveField(assessment: SensitiveFieldAssessment): Boolean =
    assessment != SensitiveFieldAssessment.SAFE

internal fun canInspectSensitiveSibling(
    childCount: Int,
    inspectedSiblings: Int,
    nowUptimeMillis: Long,
    deadlineUptimeMillis: Long,
    maxSiblings: Int
): Boolean = childCount in 0..maxSiblings &&
    inspectedSiblings in 0 until childCount &&
    nowUptimeMillis < deadlineUptimeMillis

internal fun isSensitiveSiblingScanComplete(
    childCount: Int,
    inspectedSiblings: Int,
    nowUptimeMillis: Long,
    deadlineUptimeMillis: Long,
    maxSiblings: Int
): Boolean = childCount in 0..maxSiblings &&
    inspectedSiblings == childCount &&
    nowUptimeMillis < deadlineUptimeMillis

internal fun classifySensitiveField(
    ownSensitive: Boolean,
    siblingSensitive: Boolean?,
    siblingScanComplete: Boolean
): SensitiveFieldAssessment = when {
    ownSensitive || siblingSensitive == true -> SensitiveFieldAssessment.SENSITIVE
    siblingScanComplete -> SensitiveFieldAssessment.SAFE
    else -> SensitiveFieldAssessment.INDETERMINATE
}

internal fun canEnterTextField(assessment: SensitiveFieldAssessment): Boolean =
    assessment == SensitiveFieldAssessment.SAFE
