package com.khayom1.missminutes.ai;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Reject malformed encoding at the provider/tool boundary rather than replacing it. */
final class AiUnicode {
    private AiUnicode() {}

    static String decodeUtf8(byte[] bytes, int limit) throws CharacterCodingException {
        if (limit < 0 || bytes == null || bytes.length > limit) {
            throw new IllegalArgumentException("Invalid response byte limit");
        }
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
    }

    static boolean isScalarText(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i == text.length() || !Character.isLowSurrogate(text.charAt(i))) return false;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Preflight raw JSON string escape scalars and bound structural nesting.
     * This is NOT a JSON parser; callers still parse the complete object.
     * Escaped backslashes are consumed correctly; literal text "\\uD800" is valid.
     */
    static boolean scalarJsonStrings(String text, int maximumDepth) {
        if (maximumDepth < 1 || !isScalarText(text)) return false;
        int depth = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!quoted) {
                if (c == '"') quoted = true;
                else if (c == '{' || c == '[') {
                    if (++depth > maximumDepth) return false;
                } else if (c == '}' || c == ']') {
                    if (--depth < 0) return false;
                }
                continue;
            }
            if (c == '"') { quoted = false; continue; }
            if (c < 0x20) return false;
            if (c != '\\') continue;
            if (++i >= text.length()) return false;
            char escape = text.charAt(i);
            if (escape != 'u') {
                if ("\"\\/bfnrt".indexOf(escape) < 0) return false;
                continue;
            }
            int unit = hexUnit(text, i + 1);
            if (unit < 0) return false;
            i += 4;
            if (Character.isHighSurrogate((char)unit)) {
                if (i + 6 >= text.length() || text.charAt(i + 1) != '\\' ||
                        text.charAt(i + 2) != 'u') return false;
                int low = hexUnit(text, i + 3);
                if (low < 0 || !Character.isLowSurrogate((char)low)) return false;
                i += 6;
            } else if (Character.isLowSurrogate((char)unit)) return false;
        }
        return !quoted && depth == 0;
    }

    private static int hexUnit(String text, int start) {
        if (start + 4 > text.length()) return -1;
        int value = 0;
        for (int i = start; i < start + 4; i++) {
            char c = text.charAt(i);
            int digit = c >= '0' && c <= '9' ? c - '0'
                    : c >= 'A' && c <= 'F' ? c - 'A' + 10
                    : c >= 'a' && c <= 'f' ? c - 'a' + 10 : -1;
            if (digit < 0) return -1;
            value = (value << 4) | digit;
        }
        return value;
    }
}
