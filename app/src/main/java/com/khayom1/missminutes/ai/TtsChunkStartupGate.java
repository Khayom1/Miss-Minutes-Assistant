package com.khayom1.missminutes.ai;

import java.util.Objects;

/** Main-dispatcher-only identity fence for waiting for an utterance start. */
final class TtsChunkStartupGate {
    static final class Ticket {
        private final String utteranceId;
        private Ticket(String utteranceId) { this.utteranceId = utteranceId; }
    }
    private Ticket pending;

    Ticket arm(String utteranceId) {
        pending = new Ticket(Objects.requireNonNull(utteranceId));
        return pending;
    }

    boolean acknowledge(String utteranceId) {
        if (pending == null || !pending.utteranceId.equals(utteranceId)) return false;
        pending = null;
        return true;
    }

    boolean expire(Ticket ticket) {
        if (ticket == null || pending != ticket) return false;
        pending = null;
        return true;
    }

    void clear() { pending = null; }
}
