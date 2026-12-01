package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveFieldScanPolicyTest {
    @Test
    fun completeSiblingScanWithoutSensitiveLabelsIsSafe() {
        assertEquals(
            SensitiveFieldAssessment.SAFE,
            classifySensitiveField(
                ownSensitive = false,
                siblingSensitive = false,
                siblingScanComplete = true
            )
        )
    }

    @Test
    fun ownOrSiblingCredentialLabelsAreSensitive() {
        assertEquals(
            SensitiveFieldAssessment.SENSITIVE,
            classifySensitiveField(true, false, true)
        )
        assertEquals(
            SensitiveFieldAssessment.SENSITIVE,
            classifySensitiveField(false, true, false)
        )
    }

    @Test
    fun incompleteSiblingScanIsIndeterminateAndRedacted() {
        val assessment = classifySensitiveField(
            ownSensitive = false,
            siblingSensitive = null,
            siblingScanComplete = false
        )

        assertEquals(SensitiveFieldAssessment.INDETERMINATE, assessment)
        assertTrue(shouldRedactSensitiveField(assessment))
        assertFalse(canEnterTextField(assessment))
    }

    @Test
    fun ownSensitiveFieldAlwaysWinsWhenSiblingScanIsIncomplete() {
        assertEquals(
            SensitiveFieldAssessment.SENSITIVE,
            classifySensitiveField(
                ownSensitive = true,
                siblingSensitive = null,
                siblingScanComplete = false
            )
        )
    }

    @Test
    fun oversizedSiblingScanCannotBeClassifiedAsSafe() {
        val complete = isSensitiveSiblingScanComplete(
            childCount = MAX_SENSITIVE_FIELD_SIBLINGS + 1,
            inspectedSiblings = MAX_SENSITIVE_FIELD_SIBLINGS + 1,
            nowUptimeMillis = 10L,
            deadlineUptimeMillis = 20L,
            maxSiblings = MAX_SENSITIVE_FIELD_SIBLINGS
        )
        assertFalse(complete)
        assertEquals(
            SensitiveFieldAssessment.INDETERMINATE,
            classifySensitiveField(false, false, complete)
        )
    }

    @Test
    fun safeFieldsAreNotRedacted() {
        assertFalse(shouldRedactSensitiveField(SensitiveFieldAssessment.SAFE))
        assertTrue(shouldRedactSensitiveField(SensitiveFieldAssessment.SENSITIVE))
        assertTrue(canEnterTextField(SensitiveFieldAssessment.SAFE))
        assertFalse(canEnterTextField(SensitiveFieldAssessment.SENSITIVE))
    }

    @Test
    fun siblingReadsAreBoundedByCountAndDeadline() {
        assertTrue(
            canInspectSensitiveSibling(
                MAX_SENSITIVE_FIELD_SIBLINGS,
                0,
                10L,
                20L,
                MAX_SENSITIVE_FIELD_SIBLINGS
            )
        )
        assertFalse(canInspectSensitiveSibling(33, 0, 10L, 20L, MAX_SENSITIVE_FIELD_SIBLINGS))
        assertFalse(
            canInspectSensitiveSibling(
                MAX_SENSITIVE_FIELD_SIBLINGS,
                0,
                20L,
                20L,
                MAX_SENSITIVE_FIELD_SIBLINGS
            )
        )
        assertFalse(
            canInspectSensitiveSibling(
                MAX_SENSITIVE_FIELD_SIBLINGS,
                MAX_SENSITIVE_FIELD_SIBLINGS,
                10L,
                20L,
                MAX_SENSITIVE_FIELD_SIBLINGS
            )
        )
        assertFalse(canInspectSensitiveSibling(-1, 0, 10L, 20L, MAX_SENSITIVE_FIELD_SIBLINGS))
    }

    @Test
    fun siblingScanIsCompleteOnlyWhenEverySiblingWasInspectedWithinBudget() {
        assertTrue(isSensitiveSiblingScanComplete(3, 3, 19L, 20L, MAX_SENSITIVE_FIELD_SIBLINGS))
        assertFalse(isSensitiveSiblingScanComplete(3, 2, 19L, 20L, MAX_SENSITIVE_FIELD_SIBLINGS))
        assertFalse(isSensitiveSiblingScanComplete(33, 33, 19L, 20L, MAX_SENSITIVE_FIELD_SIBLINGS))
        assertFalse(isSensitiveSiblingScanComplete(3, 3, 20L, 20L, MAX_SENSITIVE_FIELD_SIBLINGS))
    }
}
