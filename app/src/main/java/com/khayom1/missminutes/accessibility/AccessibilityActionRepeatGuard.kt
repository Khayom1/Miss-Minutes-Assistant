package com.khayom1.missminutes.accessibility

/**
 * Prevents repeated dispatch of the same action against an unchanged screen.
 * Keys are caller-supplied SHA-256 fingerprints; raw labels and typed text are
 * deliberately not retained by this guard.
 */
internal class AccessibilityActionRepeatGuard(
    private val maxUnchangedAttempts: Int = DEFAULT_MAX_UNCHANGED_ATTEMPTS
) {
    private var currentActionKey: String? = null
    private var attemptsOnUnchangedScreen = 0

    init {
        require(maxUnchangedAttempts > 0)
    }

    @Synchronized
    fun tryBegin(actionKey: String): Boolean {
        require(actionKey.isNotBlank())
        if (currentActionKey != actionKey) {
            currentActionKey = actionKey
            attemptsOnUnchangedScreen = 0
        }
        if (attemptsOnUnchangedScreen >= maxUnchangedAttempts) return false
        attemptsOnUnchangedScreen++
        return true
    }

    @Synchronized
    fun complete(actionKey: String, visibleChange: Boolean) {
        if (currentActionKey == actionKey && visibleChange) reset()
    }

    @Synchronized
    fun abort(actionKey: String) {
        if (currentActionKey == actionKey) reset()
    }

    private fun reset() {
        currentActionKey = null
        attemptsOnUnchangedScreen = 0
    }

    private companion object {
        const val DEFAULT_MAX_UNCHANGED_ATTEMPTS = 2
    }
}
