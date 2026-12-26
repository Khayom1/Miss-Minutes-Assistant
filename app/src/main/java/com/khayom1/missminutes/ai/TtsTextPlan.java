package com.khayom1.missminutes.ai;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Bounded, exact UTF-16 partitions for Android's per-utterance limit. */
final class TtsTextPlan {
    static final int MAX_TEXT_UNITS = 64_000;
    static final int MAX_CHUNKS = 256;

    private TtsTextPlan() {}

    static List<String> plan(String text, int limit, Locale locale) {
        if (text == null || text.isEmpty() || text.length() > MAX_TEXT_UNITS
                || limit <= 0 || locale == null) {
            throw new IllegalArgumentException("Invalid read-aloud input");
        }
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (Character.isHighSurrogate(value)) {
                if (++i == text.length() || !Character.isLowSurrogate(text.charAt(i))) {
                    throw new IllegalArgumentException("Invalid UTF-16");
                }
            } else if (Character.isLowSurrogate(value)) {
                throw new IllegalArgumentException("Invalid UTF-16");
            }
        }

        BreakIterator characters = BreakIterator.getCharacterInstance(locale);
        characters.setText(text);
        BreakIterator sentences = BreakIterator.getSentenceInstance(locale);
        sentences.setText(text);
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            if (chunks.size() == MAX_CHUNKS) {
                throw new IllegalArgumentException("Read-aloud chunk limit exceeded");
            }
            int hardEnd = start + Math.min(limit, text.length() - start);
            if (hardEnd < text.length() && Character.isLowSurrogate(text.charAt(hardEnd))) {
                hardEnd--;
            }
            if (hardEnd == start) {
                throw new IllegalArgumentException("Utterance cannot fit one Unicode scalar");
            }
            int end = hardEnd;
            if (hardEnd < text.length()) {
                int half = start + Math.max(1, (hardEnd - start) / 2);
                int preferred = sentences.isBoundary(hardEnd) ? hardEnd : sentences.preceding(hardEnd);
                if (preferred >= half && safeBoundary(text, preferred)) {
                    end = preferred;
                } else {
                    // Prefer nearby paragraph/space boundaries, without dropping the separator.
                    for (int candidate = hardEnd; candidate >= half; candidate--) {
                        if (Character.isWhitespace(text.charAt(candidate - 1))
                                && safeBoundary(text, candidate)) {
                            preferred = candidate;
                            break;
                        }
                    }
                    if (preferred >= half && safeBoundary(text, preferred)) {
                        end = preferred;
                    } else {
                        int cluster = characters.isBoundary(hardEnd) ? hardEnd : characters.preceding(hardEnd);
                        while (cluster > start && !safeBoundary(text, cluster)) {
                            cluster = characters.preceding(cluster);
                        }
                        if (cluster > start) end = cluster;
                        // If an entire cluster exceeds the limit, retain a scalar-safe split.
                    }
                }
            }
            if (end <= start || end > hardEnd) {
                throw new IllegalArgumentException("Invalid utterance partition");
            }
            chunks.add(text.substring(start, end));
            start = end;
        }
        return Collections.unmodifiableList(chunks);
    }

    private static boolean safeBoundary(String text, int offset) {
        if (offset <= 0 || offset >= text.length()) return true;
        if (Character.isLowSurrogate(text.charAt(offset))) return false;
        int previous = text.codePointBefore(offset);
        int next = text.codePointAt(offset);
        int category = Character.getType(next);
        return !(previous == '\r' && next == '\n')
                && previous != 0x200D && next != 0x200D
                && !splitsRegionalIndicatorPair(text, offset, previous, next)
                && !splitsEmojiTagSequence(previous, next)
                && category != Character.NON_SPACING_MARK
                && category != Character.COMBINING_SPACING_MARK
                && category != Character.ENCLOSING_MARK
                && !(next >= 0x1F3FB && next <= 0x1F3FF);
    }

    private static boolean splitsRegionalIndicatorPair(
            String text, int offset, int previous, int next) {
        if (!isRegionalIndicator(previous) || !isRegionalIndicator(next)) return false;
        int count = 0;
        for (int cursor = offset; cursor > 0;) {
            int codePoint = text.codePointBefore(cursor);
            if (!isRegionalIndicator(codePoint)) break;
            count++;
            cursor -= Character.charCount(codePoint);
        }
        // Regional indicators pair from the beginning of each uninterrupted run.
        return (count & 1) == 1;
    }

    private static boolean isRegionalIndicator(int codePoint) {
        return codePoint >= 0x1F1E6 && codePoint <= 0x1F1FF;
    }

    private static boolean splitsEmojiTagSequence(int previous, int next) {
        return isEmojiTag(previous) || isEmojiTag(next) || next == 0xE007F;
    }

    private static boolean isEmojiTag(int codePoint) {
        return codePoint >= 0xE0020 && codePoint <= 0xE007E;
    }
}
