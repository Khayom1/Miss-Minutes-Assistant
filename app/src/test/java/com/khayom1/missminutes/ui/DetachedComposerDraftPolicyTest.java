package com.khayom1.missminutes.ui;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DetachedComposerDraftPolicyTest {
    @Test public void onlyPreviouslyDetachedDraftCanBeBoundByExplicitNewChat() {
        for (int flags=0;flags<32;flags++) {
            boolean owner=(flags&1)!=0, detached=(flags&2)!=0, missing=(flags&4)!=0,
                    text=(flags&8)!=0, explicit=(flags&16)!=0;
            DetachedComposerDraftPolicy.Action expected = !owner || !text ? DetachedComposerDraftPolicy.Action.SELECT_NORMAL
                    : detached && explicit ? DetachedComposerDraftPolicy.Action.BIND_EXPLICIT_NEW
                    : detached || missing ? DetachedComposerDraftPolicy.Action.PRESERVE_DETACHED
                    : DetachedComposerDraftPolicy.Action.SELECT_NORMAL;
            assertEquals("flags "+flags,expected,DetachedComposerDraftPolicy.resolve(owner,detached,missing,text,explicit));
        }
    }
}
