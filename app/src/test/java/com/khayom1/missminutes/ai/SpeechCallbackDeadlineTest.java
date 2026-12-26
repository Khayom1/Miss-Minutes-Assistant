package com.khayom1.missminutes.ai;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SpeechCallbackDeadlineTest {
    @Test public void readinessOrBeginningClearsStartupEndpointArmsOneFinalDeadline() {
        var gate = new SpeechCallbackDeadline();
        var startup = gate.begin(1L);
        assertTrue(gate.readyOrBegan(1L));
        assertFalse(gate.expire(startup));
        var end = gate.ended(1L);
        assertNotNull(end);
        assertNull(gate.ended(1L));
        assertFalse(gate.readyOrBegan(1L));
        assertTrue(gate.expire(end));
        assertFalse(gate.expire(end));
        assertNull(gate.ended(1L));
    }

    @Test public void endpointWithoutBeginningAndStaleCallbacksAreFenced() {
        var gate = new SpeechCallbackDeadline();
        var oldStart = gate.begin(1L);
        var oldEnd = gate.ended(1L);
        var latestStart = gate.begin(2L);
        assertFalse(gate.expire(oldStart));
        assertFalse(gate.expire(oldEnd));
        assertFalse(gate.readyOrBegan(1L));
        assertNull(gate.ended(1L));
        assertTrue(gate.expire(latestStart));
        assertFalse(gate.expire(latestStart));
    }

    @Test public void userStopAndSuccessfulTerminalClearAllTimers() {
        var gate = new SpeechCallbackDeadline();
        var start = gate.begin(1L);
        gate.clear();
        assertFalse(gate.expire(start));
        assertNull(gate.ended(1L));
        gate.begin(2L);
        var end = gate.ended(2L);
        gate.clear();
        assertFalse(gate.expire(end));
    }
}
