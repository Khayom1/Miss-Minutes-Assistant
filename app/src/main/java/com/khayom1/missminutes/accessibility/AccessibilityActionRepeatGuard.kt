package com.khayom1.missminutes.accessibility

/**
 * Blocks a third identical GUI action after two consecutive attempts with no
 * visible screen change. A different action or any observed screen change resets it.
 */
internal class AccessibilityActionRepeatGuard(
    private val maxUnchangedAttempts: Int = 2
) {
    init {
        require(maxUnchangedAttempts > 0)
    }

    private var lastActionKey: String? = null
    private var unchangedAttempts = 0

    @Synchronized
    fun shouldBlock(actionKey: String): Boolean =
        actionKey.isNotBlank() &&
            lastActionKey == actionKey &&
            unchangedAttempts >= maxUnchangedAttempts

    @Synchronized
    fun record(actionKey: String, visibleChange: Boolean) {
        if (actionKey.isBlank()) return
        if (visibleChange) {
            reset()
        } else if (lastActionKey == actionKey) {
            unchangedAttempts++
        } else {
            lastActionKey = actionKey
            unchangedAttempts = 1
        }
    }

    @Synchronized
    fun reset() {
        lastActionKey = null
        unchangedAttempts = 0
    }
}
