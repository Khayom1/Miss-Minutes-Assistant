package com.khayom1.missminutes.ui;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class InactiveComposerDraftVaultTest {
    @Test public void recreationPreservesExactInactiveDraftAndRevokesPreviousComposition() {
        InactiveComposerDraftVault v=new InactiveComposerDraftVault();
        InactiveComposerDraftVault.Session a=v.newSession();a.activate();assertTrue(a.bindOwner("owner"));
        var abandoned=v.newSession();assertTrue(a.isCurrent("owner"));assertFalse(abandoned.bindOwner("owner"));
        a.stash("owner","chat","  😀\n exact ",7);
        a.release();assertFalse(a.isCurrent("owner"));
        InactiveComposerDraftVault.Session b=v.newSession();b.activate();assertTrue(b.bindOwner("owner"));
        a.stash("owner","chat","wrong",8);a.remove("owner","chat");a.clear("owner");a.release();
        assertEquals(7,b.maxRevision("owner"));
        InactiveComposerDraftVault.Entry e=b.take("owner","chat");
        assertEquals("  😀\n exact ",e.text);assertEquals(7,e.revision);
        assertNull(b.take("owner","chat"));
    }
    @Test public void ownerChangedAndExplicitClearNeverRevealOldDrafts() {
        InactiveComposerDraftVault v=new InactiveComposerDraftVault();
        InactiveComposerDraftVault.Session a=v.newSession();a.activate();a.bindOwner("one");
        a.stash("one","same","one",4);assertNull(a.take("other","same"));
        InactiveComposerDraftVault.Session b=v.newSession();b.activate();assertTrue(b.bindOwner("other"));
        assertNull(b.take("other","same"));assertFalse(a.bindOwner("one"));
        b.stash("other","same","other",9);b.clear("other");assertEquals(0,b.maxRevision("other"));
        b.stash("other","x","private",10);v.close();assertFalse(b.isCurrent("other"));assertNull(b.take("other","x"));
        assertThrows(IllegalStateException.class,v::newSession);
    }
    @Test public void revisionAndPruningRequireExactCurrentOwnerAndIdentity() {
        InactiveComposerDraftVault v=new InactiveComposerDraftVault();var a=v.newSession();a.activate();a.bindOwner("guest");
        a.stash("guest","a","newer",9);a.stash("guest","a","",8);a.stash("guest","a","older",7);
        a.removeIfMatch("guest","a","newer",8);a.removeIfMatch("guest","a","other",9);
        a.stash("guest","b","second",10);a.retainOnly("wrong",Set.of());a.retainOnly("guest",Set.of("a"));
        assertEquals(9,a.maxRevision("guest"));assertNull(a.take("guest","b"));
        assertEquals("newer",a.take("guest","a").text);
        a.stash("guest","a","same",11);a.removeIfMatch("guest","a","same",11);assertNull(a.take("guest","a"));
    }
    @Test public void releasedAndOlderUnactivatedSessionsCannotRegainAuthority() {
        InactiveComposerDraftVault v=new InactiveComposerDraftVault();
        var a=v.newSession();a.activate();a.bindOwner("owner");
        var abandonedOlder=v.newSession();
        a.release();
        var b=v.newSession();b.activate();b.bindOwner("owner");
        b.stash("owner","chat","latest",15);
        a.activate();abandonedOlder.activate();
        assertFalse(a.isCurrent("owner"));assertFalse(abandonedOlder.isCurrent("owner"));
        a.clear("owner");abandonedOlder.remove("owner","chat");
        assertTrue(b.isCurrent("owner"));assertEquals("latest",b.take("owner","chat").text);
        var releasedBeforeActivation=v.newSession();releasedBeforeActivation.release();
        releasedBeforeActivation.activate();assertFalse(releasedBeforeActivation.isCurrent("owner"));
        assertTrue(b.isCurrent("owner"));
    }

}
