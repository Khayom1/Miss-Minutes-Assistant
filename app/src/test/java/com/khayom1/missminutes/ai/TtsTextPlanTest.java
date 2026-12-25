package com.khayom1.missminutes.ai;

import java.util.List;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

public class TtsTextPlanTest {
    @Test public void exactLongUnicodeTextAcrossPlatformLimit() {
        String text = "  Салом ҷаҳон.\r\n" + "ӣ".repeat(7998) + "😀e\u0301 охир  ";
        List<String> chunks = TtsTextPlan.plan(text, 4000, Locale.forLanguageTag("tg-TJ"));
        assertEquals(text, String.join("", chunks));
        assertTrue(chunks.size() > 2);
        for (String chunk : chunks) {
            assertFalse(chunk.isEmpty());
            assertTrue(chunk.length() <= 4000);
            for (int i = 0; i < chunk.length(); i++) {
                char c = chunk.charAt(i);
                if (Character.isHighSurrogate(c)) {
                    assertTrue(++i < chunk.length() && Character.isLowSurrogate(chunk.charAt(i)));
                } else assertFalse(Character.isLowSurrogate(c));
            }
        }
    }
    @Test public void prefersCompleteClusterWhenPossibleAndKeepsSeparators() {
        String text = "x".repeat(3999) + "e\u0301 end";
        List<String> chunks = TtsTextPlan.plan(text, 4000, Locale.ROOT);
        assertEquals(3999, chunks.get(0).length());
        assertEquals(text, String.join("", chunks));
    }
    @Test public void failsClosedForInvalidOrExcessiveInput() {
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("x".repeat(64001), 4000, Locale.ROOT));
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("x".repeat(257), 1, Locale.ROOT));
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("😀", 1, Locale.ROOT));
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("x\ud800", 4000, Locale.ROOT));
    }
}
