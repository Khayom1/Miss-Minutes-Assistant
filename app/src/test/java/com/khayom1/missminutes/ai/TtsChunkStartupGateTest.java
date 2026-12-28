package com.khayom1.missminutes.ai;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TtsChunkStartupGateTest {
    @Test public void timeoutIsForOnlyThePendingChunk() {
        TtsChunkStartupGate gate = new TtsChunkStartupGate();
        var old = gate.arm("one");
        var current = gate.arm("two");
        assertFalse(gate.expire(old));
        assertFalse(gate.acknowledge("one"));
        assertTrue(gate.acknowledge("two"));
        assertFalse(gate.expire(current));
    }
    @Test public void stopAndDuplicateTimeoutDoNotReactivate() {
        TtsChunkStartupGate gate = new TtsChunkStartupGate();
        var stopped = gate.arm("stop");
        gate.clear();
        assertFalse(gate.expire(stopped));
        var expired = gate.arm("expired");
        assertTrue(gate.expire(expired));
        assertFalse(gate.expire(expired));
        assertFalse(gate.acknowledge("expired"));
    }
}
