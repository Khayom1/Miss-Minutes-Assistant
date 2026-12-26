package com.khayom1.missminutes.ui;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.khayom1.missminutes.ui.ComposerDictationPolicy.Status.*;

public class ComposerDictationPolicyTest {
    private static void check(ComposerDictationPolicy.Status expected, String text, String draft, String transcript) {
        var admission=ComposerDictationPolicy.append(draft,transcript);
        assertEquals(expected,admission.status());assertEquals(text,admission.text());
    }
    @Test public void preservesExactTextAndUnicode() {
        check(APPENDED,"  Салом  🙂 world ","  Салом  🙂","world ");
        check(APPENDED," \nқ"," \n","қ");
    }
    @Test public void exactLimitNeverSplitsSurrogate() {
        String draft="x".repeat(7997);
        check(APPENDED,draft+" 🙂",draft,"🙂");
        check(TOO_LONG,draft,draft,"🙂!");
        check(TOO_LONG,draft+"x",draft+"x","🙂");
    }
    @Test public void blankOrMalformedFinalDoesNotMutate() {
        String draft="exact";
        check(EMPTY,draft,draft,"\u00a0\t");
        check(INVALID,draft,draft,"\ud800");
        check(INVALID,draft,draft,"\udc00");
    }
    @Test public void overflowRetainsWholeDraft() {
        String draft="x".repeat(8000);
        assertSame(draft,ComposerDictationPolicy.append(draft,"a").text());
        assertSame(draft,ComposerDictationPolicy.append(draft,"a".repeat(8001)).text());
    }
}
