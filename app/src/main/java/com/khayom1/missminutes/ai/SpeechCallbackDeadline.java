package com.khayom1.missminutes.ai;

/** Main-dispatcher transition fence, never requests recognition or stores text. */
final class SpeechCallbackDeadline {
    private enum Phase { STARTING, LISTENING, FINALIZING }
    static final class Ticket {
        private final long session;
        private final Phase phase;
        private Ticket(long session, Phase phase) { this.session = session; this.phase = phase; }
    }
    private long current;
    private Phase phase;
    private Ticket pending;

    synchronized Ticket begin(long session) {
        current = session;
        phase = Phase.STARTING;
        return pending = new Ticket(session, phase);
    }

    /** First observed readiness or beginning releases startup timer. */
    synchronized boolean readyOrBegan(long session) {
        if (session != current || phase != Phase.STARTING) return false;
        phase = Phase.LISTENING;
        pending = null;
        return true;
    }

    /** An endpoint may be reported without an earlier beginning. Never rearm on duplicate. */
    synchronized Ticket ended(long session) {
        if (session != current || phase == null || phase == Phase.FINALIZING) return null;
        phase = Phase.FINALIZING;
        return pending = new Ticket(session, phase);
    }

    synchronized boolean expire(Ticket ticket) {
        if (ticket == null || pending != ticket || current != ticket.session || phase != ticket.phase) return false;
        clear();
        return true;
    }

    synchronized void clear() {
        pending = null;
        phase = null;
    }
}
