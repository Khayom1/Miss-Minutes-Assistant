package com.khayom1.missminutes.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ChatPendingStatusTest {
    @Test public void localSaveAndCancellationAreDifferentFromProviderWait() {
        assertEquals(ChatPendingStatus.Phase.IDLE, ChatPendingStatus.phase(false,false,false));
        assertEquals(ChatPendingStatus.Phase.WAITING_REPLY, ChatPendingStatus.phase(true,false,true));
        assertEquals(ChatPendingStatus.Phase.SAVING_LOCAL, ChatPendingStatus.phase(true,true,true));
        assertEquals(ChatPendingStatus.Phase.FINISHING_LOCAL_AFTER_CANCEL, ChatPendingStatus.phase(true,true,false));
        assertFalse(ChatPendingStatus.canCancel(ChatPendingStatus.Phase.FINISHING_LOCAL_AFTER_CANCEL));
        assertFalse(ChatPendingStatus.canCancel(ChatPendingStatus.Phase.IDLE));
        assertTrue(ChatPendingStatus.canCancel(ChatPendingStatus.Phase.SAVING_LOCAL));
        assertTrue(ChatPendingStatus.canCancel(ChatPendingStatus.Phase.WAITING_REPLY));
        assertEquals(ChatPendingStatus.Phase.FINISHING_LOCAL_AFTER_CANCEL, ChatPendingStatus.phase(false,true,false));
    }
}
