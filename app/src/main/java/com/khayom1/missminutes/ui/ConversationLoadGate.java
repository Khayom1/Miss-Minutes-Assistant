package com.khayom1.missminutes.ui;

/** Main-thread-confined, latest request wins; no owner or message data retained. */
final class ConversationLoadGate {
    private Object pending;
    Object begin() {
        pending = new Object();
        return pending;
    }
    boolean hasPending() { return pending != null; }
    boolean isCurrent(Object ticket) { return ticket != null && pending == ticket; }
    boolean finish(Object ticket) {
        if (!isCurrent(ticket)) return false;
        pending = null;
        return true;
    }
    void invalidate() { pending = null; }
}
