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
    @Test public void preservesExistingWhitespaceAtEitherJoinEdge() {
        check(APPENDED,"hello\nworld","hello\n","world");
        check(APPENDED,"hello\tworld","hello\t","world");
        check(APPENDED,"hello\u00a0world","hello\u00a0","world");
        check(APPENDED,"hello world","hello"," world");
        check(APPENDED,"hello  world ","hello "," world ");
        check(APPENDED,"hello\nworld\n","hello","\nworld\n");
        check(APPENDED,"hello world","hello","world");
        check(APPENDED,"world","","world");
        check(APPENDED," \nworld"," \n","world");
        // U+200B is not Java Character whitespace or a space character.
        check(APPENDED,"hello\u200b world","hello\u200b","world");
    }
    @Test public void existingBoundaryWhitespaceCanMakeExactCapFit() {
        String trailing="x".repeat(7998)+"\n";
        check(APPENDED,trailing+"қ",trailing,"қ");
        String nbsp="x".repeat(7998)+"\u00a0";
        check(APPENDED,nbsp+"қ",nbsp,"қ");
        String leading="x".repeat(7998);
        check(APPENDED,leading+" қ",leading," қ");
        String noBoundary="x".repeat(7999);
        check(TOO_LONG,noBoundary,noBoundary,"қ");
        check(TOO_LONG,trailing,trailing,"🙂");
        check(EMPTY,trailing,trailing," \t");
    }
}
