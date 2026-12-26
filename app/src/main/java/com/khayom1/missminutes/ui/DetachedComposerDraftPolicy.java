package com.khayom1.missminutes.ui;

/** Pure admission: an orphaned draft is never attached to another existing chat. */
final class DetachedComposerDraftPolicy {
    enum Action { SELECT_NORMAL, PRESERVE_DETACHED, BIND_EXPLICIT_NEW }
    static Action resolve(boolean sameOwner, boolean detached, boolean previousMissing,
                          boolean hasText, boolean explicitNewRecovery) {
        if (!sameOwner || !hasText) return Action.SELECT_NORMAL;
        // Explicit recovery applies only to a previously detached draft.
        if (detached && explicitNewRecovery) return Action.BIND_EXPLICIT_NEW;
        if (detached || previousMissing) return Action.PRESERVE_DETACHED;
        return Action.SELECT_NORMAL;
    }
    private DetachedComposerDraftPolicy() {}
}
