package com.khayom1.missminutes.ui;

/** Pure, all-or-nothing admission of final on-device dictation into the editor. */
final class ComposerDictationPolicy {
    static final int MAX_DRAFT_UNITS = 8_000;
    enum Status { APPENDED, EMPTY, INVALID, TOO_LONG }
    static final class Admission {
        private final Status status;
        private final String text;
        Admission(Status status, String text) { this.status=status; this.text=text; }
        Status status() { return status; }
        String text() { return text; }
    }

    static Admission append(String draft, String transcript) {
        if (draft == null || transcript == null) return new Admission(Status.INVALID, draft);
        if (draft.length() > MAX_DRAFT_UNITS || transcript.length() > MAX_DRAFT_UNITS) {
            return new Admission(Status.TOO_LONG, draft);
        }
        if (!wellFormed(draft) || !wellFormed(transcript)) return new Admission(Status.INVALID, draft);
        if (transcript.codePoints().allMatch(ComposerDictationPolicy::space)) return new Admission(Status.EMPTY, draft);
        // Preserve both exact strings. Add a separator only if the join
        // does not already contain whitespace by the existing policy.
        String separator = draft.isEmpty() || space(draft.codePointBefore(draft.length()))
                || space(transcript.codePointAt(0)) ? "" : " ";
        if (transcript.length() > MAX_DRAFT_UNITS - draft.length() - separator.length()) {
            return new Admission(Status.TOO_LONG, draft);
        }
        return new Admission(Status.APPENDED, draft + separator + transcript);
    }

    private static boolean space(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    private static boolean wellFormed(String value) {
        for (int i=0; i<value.length(); i++) {
            char c=value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i>=value.length() || !Character.isLowSurrogate(value.charAt(i))) return false;
            } else if (Character.isLowSurrogate(c)) return false;
        }
        return true;
    }

    private ComposerDictationPolicy() {}
}
