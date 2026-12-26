package com.khayom1.missminutes.ai;

/**
 * Cross-thread admission fence. All engine and playback state other than this
 * identity gate remains confined to the main dispatcher. A stop/replacement/
 * close invalidates earlier queued work synchronously, even before cleanup.
 */
final class TtsCommandGate {
    static final class Ticket { private Ticket() {} }
    private Ticket active;
    private boolean closed;

    synchronized Ticket speak() {
        if (closed) return null;
        active = new Ticket();
        return active;
    }

    synchronized boolean isCurrent(Ticket ticket) {
        return !closed && ticket != null && active == ticket;
    }

    synchronized boolean isClosed() { return closed; }

    synchronized void stop() { active = null; }

    synchronized void close() { closed = true; active = null; }

    synchronized void cancel(Ticket ticket) {
        if (active == ticket) active = null;
    }

    // The platform invocation is linearized against revocation. Do not execute
    // application callbacks under this monitor; engine callbacks only enqueue.
    synchronized boolean runIfCurrent(Ticket ticket, Runnable platformInvocation) {
        if (!isCurrent(ticket)) return false;
        platformInvocation.run();
        return true;
    }

    // Terminal ownership is claimed once before an application callback. If
    // revocation linearized first, no terminal notification is admitted.
    synchronized boolean claimTerminal(Ticket ticket) {
        if (!isCurrent(ticket)) return false;
        active = null;
        return true;
    }
}
