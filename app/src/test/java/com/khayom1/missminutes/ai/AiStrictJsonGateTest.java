package com.khayom1.missminutes.ai;
import org.junit.Test;
import static org.junit.Assert.*;

public class AiStrictJsonGateTest {
    @Test public void rejectsMalformedOrDuplicateDecodedMembers() {
        assertTrue(AiStrictJson.isObject("{\"emoji😀\":\"Салом\",\"nested\":[1,{}]}",32));
        assertFalse(AiStrictJson.isObject("{\"x\":1,\"x\":2}",32));
        assertFalse(AiStrictJson.isObject("{\"x\":1,\"\\u0078\":2}",32));
        assertFalse(AiStrictJson.isObject("{\"outer\":{\"x\":1,\"x\":2}}",32));
        assertFalse(AiStrictJson.isObject("{\"x\":\"\\uD800\"}",32));
        assertFalse(AiStrictJson.isObject("{\"x\":01}",32));
        assertFalse(AiStrictJson.isObject("[]",32));
    }
    @Test public void rejectsOverDepthAndOversizedObject() {
        assertFalse(AiStrictJson.isObject("{\"x\":".concat("[".repeat(32)).concat("0").concat("]".repeat(32)).concat("}"),32));
        assertFalse(AiStrictJson.isObject("{\"x\":\"".concat("a".repeat(65536)).concat("\"}"),32));
    }
}
