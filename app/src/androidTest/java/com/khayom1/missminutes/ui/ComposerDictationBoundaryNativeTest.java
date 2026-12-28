package com.khayom1.missminutes.ui;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/** Android-runtime policy witness only; no microphone, permission, or provider. */
@RunWith(AndroidJUnit4.class)
public class ComposerDictationBoundaryNativeTest {
    @Test public void exactJoinAndCapacityUseAndroidCharacterWhitespace() {
        for (String separator : new String[]{"\n", "\t", "\u00a0", "\u202f"}) {
            String draft = "x".repeat(7998) + separator;
            var accepted = ComposerDictationPolicy.append(draft, "қ");
            assertEquals(ComposerDictationPolicy.Status.APPENDED, accepted.status());
            assertEquals(draft + "қ", accepted.text());
            assertEquals(8000, accepted.text().length());

            var overflow = ComposerDictationPolicy.append(draft, "🙂");
            assertEquals(ComposerDictationPolicy.Status.TOO_LONG, overflow.status());
            assertSame(draft, overflow.text());
        }
        var leading = ComposerDictationPolicy.append("Салом", "\nҷаҳон ");
        assertEquals(ComposerDictationPolicy.Status.APPENDED, leading.status());
        assertEquals("Салом\nҷаҳон ", leading.text());
        var noWhitespace = ComposerDictationPolicy.append("Салом\u200b", "ҷаҳон");
        assertEquals(ComposerDictationPolicy.Status.APPENDED, noWhitespace.status());
        assertEquals("Салом\u200b ҷаҳон", noWhitespace.text());
    }
}
