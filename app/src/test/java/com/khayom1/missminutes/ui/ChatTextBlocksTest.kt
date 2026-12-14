package com.khayom1.missminutes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTextBlocksTest {
    @Test fun completeFencePreservesCodeAndSurroundingText() {
        assertEquals(
            listOf(ChatTextBlock.Plain("Before"), ChatTextBlock.Code("  val x = 1"), ChatTextBlock.Plain("After")),
            parseChatTextBlocks("Before\n```kotlin\n  val x = 1\n```\nAfter")
        )
    }

    @Test fun incompleteStreamingFenceRemainsLiteral() {
        val text = "Before\n```js\nalert(1)"
        assertEquals(listOf(ChatTextBlock.Plain(text)), parseChatTextBlocks(text))
    }

    @Test fun htmlAndSvgRemainLiteral() {
        val text = "<svg onload='alert(1)'><script>bad()</script></svg>"
        assertEquals(listOf(ChatTextBlock.Plain(text)), parseChatTextBlocks(text))
    }

    @Test fun codeWithHtmlIsOnlyText() {
        assertEquals(listOf(ChatTextBlock.Code("<script>bad()</script>")), parseChatTextBlocks("```html\n<script>bad()</script>\n```"))
    }

    @Test fun oversizedResponseFallsBackToLiteral() {
        val text = "x".repeat(100_001)
        assertEquals(listOf(ChatTextBlock.Plain(text)), parseChatTextBlocks(text))
    }

    @Test fun preservesUnicodeAndCrLf() {
        assertEquals(listOf(ChatTextBlock.Code("Салом 世界")), parseChatTextBlocks("```\r\nСалом 世界\n```\r"))
    }
}
