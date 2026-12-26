package com.khayom1.missminutes.ai;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class TtsCommandGateTest {
    @Test public void replacementStopAndCloseInvalidateExactTickets() {
        TtsCommandGate g = new TtsCommandGate();
        TtsCommandGate.Ticket a = g.speak(), b = g.speak();
        assertFalse(g.isCurrent(a));
        assertTrue(g.isCurrent(b));
        g.cancel(a); assertTrue(g.isCurrent(b));
        assertFalse(g.claimTerminal(a));
        assertTrue(g.claimTerminal(b)); assertFalse(g.claimTerminal(b));
        TtsCommandGate.Ticket c = g.speak();
        g.stop(); assertFalse(g.isCurrent(c));
        TtsCommandGate.Ticket d = g.speak();
        g.close(); g.close();
        assertTrue(g.isClosed()); assertFalse(g.isCurrent(d)); assertNull(g.speak());
        assertFalse(g.runIfCurrent(d, () -> fail("closed transport")));
    }

    @Test public void revocationCannotPassAnAlreadyAdmittedPlatformCall() throws Exception {
        TtsCommandGate g = new TtsCommandGate();
        TtsCommandGate.Ticket t = g.speak();
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch stopperStarted = new CountDownLatch(1), stopped = new CountDownLatch(1);
        AtomicBoolean admitted = new AtomicBoolean(false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread speak = new Thread(() -> {
            try {
                admitted.set(g.runIfCurrent(t, () -> {
                    entered.countDown();
                    try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("release timeout"); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
                }));
            } catch (Throwable e) { failure.set(e); }
        });
        Thread stop = new Thread(() -> {
            stopperStarted.countDown();
            g.stop();
            stopped.countDown();
        });
        speak.start();
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            stop.start();
            assertTrue(stopperStarted.await(5, TimeUnit.SECONDS));
            assertFalse(stopped.await(100, TimeUnit.MILLISECONDS));
        } finally {
            release.countDown();
            speak.join(5000);
            stop.join(5000);
        }
        assertNull(failure.get()); assertFalse(speak.isAlive()); assertFalse(stop.isAlive());
        assertTrue(admitted.get()); assertEquals(0, stopped.getCount());
        assertFalse(g.runIfCurrent(t, () -> fail("post-stop transport")));
        assertFalse(g.claimTerminal(t));
    }
}
