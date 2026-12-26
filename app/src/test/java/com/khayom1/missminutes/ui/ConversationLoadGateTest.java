package com.khayom1.missminutes.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class ConversationLoadGateTest {
    @Test public void latestTicketSupersedesEarlierReadWithoutClearingNewPending() {
        for (int i = 0; i < 100; i++) {
            ConversationLoadGate gate = new ConversationLoadGate();
            assertFalse(gate.hasPending());
            Object first = gate.begin(), next = gate.begin();
            assertNotSame(first, next);
            assertFalse(gate.isCurrent(first));
            assertFalse(gate.finish(first));
            assertTrue(gate.hasPending());
            assertTrue(gate.isCurrent(next));
            assertTrue(gate.finish(next));
            assertFalse(gate.finish(next));
            assertFalse(gate.hasPending());
        }
    }

    @Test public void routeInvalidationCannotBeReusedByLateResult() {
        ConversationLoadGate gate = new ConversationLoadGate();
        Object stale = gate.begin();
        gate.invalidate();
        assertFalse(gate.isCurrent(stale));
        assertFalse(gate.finish(stale));
        Object current = gate.begin();
        assertNotSame(stale, current);
        assertFalse(gate.finish(null));
        assertFalse(gate.finish(stale));
        assertTrue(gate.isCurrent(current));
        assertTrue(gate.finish(current));
    }
}
