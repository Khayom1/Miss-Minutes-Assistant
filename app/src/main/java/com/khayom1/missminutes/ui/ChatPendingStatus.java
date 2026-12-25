package com.khayom1.missminutes.ui;

/** Presentation only; never starts, cancels or persists a chat request. */
final class ChatPendingStatus {
    enum Phase { IDLE, SAVING_LOCAL, FINISHING_LOCAL_AFTER_CANCEL, WAITING_REPLY }

    static Phase phase(boolean sending, boolean localSaveInFlight, boolean requestJobPresent) {
        if (localSaveInFlight) {
            return requestJobPresent ? Phase.SAVING_LOCAL : Phase.FINISHING_LOCAL_AFTER_CANCEL;
        }
        return sending ? Phase.WAITING_REPLY : Phase.IDLE;
    }

    static boolean canCancel(Phase phase) {
        return phase == Phase.SAVING_LOCAL || phase == Phase.WAITING_REPLY;
    }
}
