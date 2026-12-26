package com.khayom1.missminutes.ui;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * In-memory inactive drafts; no Android SavedStateHandle, disk or logging.
 * A composition lease prevents an old activity/coroutine from mutating the
 * retained map after recreation. Owner binding is explicit and fail closed.
 */
final class InactiveComposerDraftVault {
    static final class Entry {
        final String text;
        final long revision;
        Entry(String text, long revision) { this.text = text; this.revision = revision; }
    }
    final class Session {
        private final long generation;
        private boolean activated;
        private boolean released;
        private Session(long generation) { this.generation = generation; }
        void activate() { InactiveComposerDraftVault.this.activate(this); }
        void release() { InactiveComposerDraftVault.this.release(this); }
        boolean bindOwner(String owner) { return InactiveComposerDraftVault.this.bind(this, owner); }
        boolean isCurrent(String owner) { return InactiveComposerDraftVault.this.current(this, owner); }
        void stash(String owner, String id, String text, long revision) {
            InactiveComposerDraftVault.this.stash(this, owner, id, text, revision);
        }
        Entry take(String owner, String id) { return InactiveComposerDraftVault.this.take(this, owner, id); }
        void remove(String owner, String id) { InactiveComposerDraftVault.this.remove(this, owner, id); }
        void removeIfMatch(String owner, String id, String text, long revision) {
            InactiveComposerDraftVault.this.removeIfMatch(this, owner, id, text, revision);
        }
        void retainOnly(String owner, Set<String> ids) { InactiveComposerDraftVault.this.retainOnly(this, owner, ids); }
        void clear(String owner) { InactiveComposerDraftVault.this.clear(this, owner); }
        long maxRevision(String owner) { return InactiveComposerDraftVault.this.maxRevision(this, owner); }
    }
    private final Map<String, Entry> drafts = new HashMap<>();
    private Session active;
    private long issuedGeneration;
    private long lastActivatedGeneration;
    private String ownerId;
    private boolean closed;

    synchronized Session newSession() {
        if (closed) throw new IllegalStateException("Inactive draft vault closed");
        issuedGeneration = Math.incrementExact(issuedGeneration);
        return new Session(issuedGeneration);
    }
    private synchronized void activate(Session session) {
        // Issuing a session is not activation. An abandoned composition is
        // inert, and an older or released session can never regain authority.
        if (closed || session.released || session.activated ||
                session.generation <= lastActivatedGeneration) return;
        session.activated = true;
        lastActivatedGeneration = session.generation;
        active = session;
    }
    private synchronized void release(Session session) {
        session.released = true;
        if (active == session) active = null;
    }
    private synchronized boolean bind(Session session, String owner) {
        if (closed || active != session || owner == null || owner.isEmpty()) return false;
        if (!Objects.equals(ownerId, owner)) { drafts.clear(); ownerId = owner; }
        return true;
    }
    private synchronized boolean current(Session session, String owner) {
        return !closed && active == session && ownerId != null && ownerId.equals(owner);
    }
    private synchronized void stash(Session session,String owner,String id,String text,long revision) {
        if (!current(session,owner) || id == null || id.isEmpty() || text == null || revision < 0) return;
        Entry previous=drafts.get(id);
        // A restored older active snapshot cannot overwrite a newer retained
        // version or erase it merely because the old snapshot was empty.
        if (previous != null && revision < previous.revision) return;
        if (text.isEmpty()) drafts.remove(id);
        else drafts.put(id,new Entry(text,revision));
    }
    private synchronized Entry take(Session session,String owner,String id) {
        return current(session,owner) && id != null ? drafts.remove(id) : null;
    }
    private synchronized void remove(Session session,String owner,String id) {
        if (current(session,owner)) drafts.remove(id);
    }
    private synchronized void removeIfMatch(Session session,String owner,String id,String text,long revision) {
        if (!current(session,owner)) return;
        Entry e=drafts.get(id);
        if (e != null && e.revision == revision && e.text.equals(text)) drafts.remove(id);
    }
    private synchronized void retainOnly(Session session,String owner,Set<String> ids) {
        if (current(session,owner)) drafts.keySet().retainAll(ids);
    }
    private synchronized void clear(Session session,String owner) {
        if (current(session,owner)) drafts.clear();
    }
    private synchronized long maxRevision(Session session,String owner) {
        if (!current(session,owner)) return 0L;
        long max=0L;
        for(Entry e:drafts.values()) max=Math.max(max,e.revision);
        return max;
    }
    synchronized void close() { closed=true; drafts.clear(); ownerId=null; active=null; }
}
