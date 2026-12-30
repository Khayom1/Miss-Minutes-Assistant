package com.khayom1.missminutes.ai;

import java.util.HashSet;
import java.util.Set;

/**
 * A bounded, non-transforming JSON-object admission check. Reject duplicate
 * decoded object names at every level before downstream parser interpretation.
 * This does not replace typed deserialization, schema checks or tool consent.
 */
final class AiStrictJson {
    private static final int MAX_CHARS = 64 * 1024;
    private AiStrictJson() {}
    static boolean isObject(String text, int maxDepth) {
        if (text == null || text.length() > MAX_CHARS || maxDepth < 1 || maxDepth > 64 ||
                !AiUnicode.scalarJsonStrings(text, maxDepth)) return false;
        Cursor c = new Cursor(text, maxDepth);
        c.ws();
        return c.peek('{') && c.object(1) && c.atEnd();
    }

    private static final class Cursor {
        final String s;
        final int maxDepth;
        int i;
        Cursor(String s, int maxDepth) { this.s = s; this.maxDepth = maxDepth; }
        void ws() {
            while (i < s.length()) {
                char ch = s.charAt(i);
                if (ch != ' ' && ch != '\t' && ch != '\r' && ch != '\n') break;
                i++;
            }
        }
        boolean peek(char ch) { return i < s.length() && s.charAt(i) == ch; }
        boolean take(char ch) { if (!peek(ch)) return false; i++; return true; }
        boolean atEnd() { ws(); return i == s.length(); }

        boolean object(int depth) {
            if (depth > maxDepth || !take('{')) return false;
            ws();
            if (take('}')) return true;
            Set<String> names = new HashSet<>();
            do {
                ws();
                StringBuilder name = new StringBuilder();
                if (!string(name) || !names.add(name.toString())) return false;
                ws();
                if (!take(':') || !value(depth)) return false;
                ws();
                if (take('}')) return true;
            } while (take(','));
            return false;
        }
        boolean array(int depth) {
            if (depth > maxDepth || !take('[')) return false;
            ws();
            if (take(']')) return true;
            do {
                if (!value(depth)) return false;
                ws();
                if (take(']')) return true;
            } while (take(','));
            return false;
        }
        boolean value(int parentDepth) {
            ws();
            if (peek('{')) return object(parentDepth + 1);
            if (peek('[')) return array(parentDepth + 1);
            if (peek('"')) return string(null);
            if (peek('t')) return literal("true");
            if (peek('f')) return literal("false");
            if (peek('n')) return literal("null");
            return number();
        }
        boolean literal(String exact) {
            if (!s.startsWith(exact, i)) return false;
            i += exact.length();
            return true;
        }
        boolean digit() { return i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9'; }
        boolean digits() {
            int start = i;
            while (digit()) i++;
            return i != start;
        }
        boolean number() {
            take('-');
            if (take('0')) {
                if (digit()) return false;
            } else if (!digits()) return false;
            if (take('.') && !digits()) return false;
            if (take('e') || take('E')) {
                if (!take('+')) take('-');
                if (!digits()) return false;
            }
            return true;
        }

        /** Scalar/escape correctness has already been checked for the full input. */
        boolean string(StringBuilder decodedName) {
            if (!take('"')) return false;
            while (i < s.length()) {
                char ch = s.charAt(i++);
                if (ch == '"') return true;
                if (ch == '\\') {
                    if (i >= s.length()) return false;
                    char escaped = s.charAt(i++);
                    switch (escaped) {
                        case '"': ch = '"'; break;
                        case '\\': ch = '\\'; break;
                        case '/': ch = '/'; break;
                        case 'b': ch = '\b'; break;
                        case 'f': ch = '\f'; break;
                        case 'n': ch = '\n'; break;
                        case 'r': ch = '\r'; break;
                        case 't': ch = '\t'; break;
                        case 'u':
                            if (i + 4 > s.length()) return false;
                            int unit = 0;
                            for (int n = 0; n < 4; n++) {
                                int d = Character.digit(s.charAt(i++), 16);
                                if (d < 0) return false;
                                unit = unit * 16 + d;
                            }
                            ch = (char)unit;
                            break;
                        default: return false;
                    }
                }
                if (decodedName != null) decodedName.append(ch);
            }
            return false;
        }
    }
}
