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
    @Test public void keepsRegionalIndicatorFlagsTogetherWhenTheyFit() {
        String flag = "\uD83C\uDDE9\uD83C\uDDF2";
        String text = "x" + flag + "y";
        List<String> chunks = TtsTextPlan.plan(text, 4, Locale.ROOT);
        assertEquals(text, String.join("", chunks));
        assertEquals("x", chunks.get(0));
        assertEquals(flag, chunks.get(1));
        assertEquals("y", chunks.get(2));
    }

    @Test public void keepsEmojiTagFlagsTogetherWhenTheyFit() {
        String tagFlag = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62"
                + "\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F";
        String text = "x" + tagFlag + "y";
        List<String> chunks = TtsTextPlan.plan(text, tagFlag.length(), Locale.ROOT);
        assertEquals(text, String.join("", chunks));
        assertEquals("x", chunks.get(0));
        assertEquals(tagFlag, chunks.get(1));
        assertEquals("y", chunks.get(2));
    }


    @Test public void keepsRemainingCustomUnicodeClustersTogetherWhenTheyFit() {
        assertClusterRemainsTogether("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67");
        assertClusterRemainsTogether("#\uFE0F\u20E3");
        assertClusterRemainsTogether("\uD83D\uDC4D\uD83C\uDFFD");
        assertClusterRemainsTogether("e\u0301\u0327");
        assertClusterRemainsTogether("\r\n");
    }

    private static void assertClusterRemainsTogether(String cluster) {
        String text = "x" + cluster + "y";
        List<String> chunks = TtsTextPlan.plan(text, cluster.length(), Locale.ROOT);
        assertEquals(text, String.join("", chunks));
        assertEquals(3, chunks.size());
        assertEquals("x", chunks.get(0));
        assertEquals(cluster, chunks.get(1));
        assertEquals("y", chunks.get(2));
    }

    @Test public void failsClosedForInvalidOrExcessiveInput() {
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("x".repeat(64001), 4000, Locale.ROOT));
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("x".repeat(257), 1, Locale.ROOT));
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("😀", 1, Locale.ROOT));
        assertThrows(IllegalArgumentException.class, () -> TtsTextPlan.plan("x\ud800", 4000, Locale.ROOT));
    }
}
