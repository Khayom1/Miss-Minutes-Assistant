package com.khayom1.missminutes.ui

internal sealed interface ChatTextBlock {
    data class Plain(val text: String) : ChatTextBlock
    data class Code(val text: String) : ChatTextBlock
}

/** Only complete triple-backtick fences are interpreted. Everything else stays literal. */
internal fun parseChatTextBlocks(text: String): List<ChatTextBlock> {
    if (text.length > 100_000) return listOf(ChatTextBlock.Plain(text))
    val lines = text.split('\n')
    val blocks = mutableListOf<ChatTextBlock>()
    val plain = mutableListOf<String>()
    val opener = Regex("^ {0,3}```[a-zA-Z0-9_+.#-]{0,32}[ \\t]*$")
    val closer = Regex("^ {0,3}```[ \\t]*$")
    var i = 0
    while (i < lines.size) {
        if (opener.matches(lines[i].removeSuffix("\r"))) {
            var end = i + 1
            while (end < lines.size && !closer.matches(lines[end].removeSuffix("\r"))) end++
            if (end == lines.size) {
                plain.addAll(lines.subList(i, lines.size))
                break
            }
            if (plain.isNotEmpty()) {
                blocks.add(ChatTextBlock.Plain(plain.joinToString("\n")))
                plain.clear()
            }
            blocks.add(ChatTextBlock.Code(lines.subList(i + 1, end).joinToString("\n")))
            i = end + 1
        } else {
            plain.add(lines[i++])
        }
    }
    if (plain.isNotEmpty()) blocks.add(ChatTextBlock.Plain(plain.joinToString("\n")))
    return blocks
}
