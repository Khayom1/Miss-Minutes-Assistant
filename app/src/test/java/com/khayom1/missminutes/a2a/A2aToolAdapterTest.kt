package com.khayom1.missminutes.a2a

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class A2aToolAdapterTest {
    private val research = A2aAgentConfig(
        id = "aabbccddeeff",
        name = "Research",
        endpointUrl = "https://research.example/a2a"
    )
    private val disabled = A2aAgentConfig(
        id = "112233445566",
        name = "Disabled",
        endpointUrl = "https://disabled.example/a2a",
        enabled = false
    )

    @Test
    fun sharedToolIsSideEffectingAndListsOnlyEnabledConfiguredAgents() {
        val tool = buildA2aSendMessageToolDefinition(listOf(research, disabled))

        assertNotNull(tool)
        assertTrue(tool!!.sideEffect)
        assertEquals(A2A_SEND_MESSAGE_TOOL_NAME, tool.name)
        assertTrue(tool.parameters.toString().contains("Research"))
        assertFalse(tool.parameters.toString().contains("Disabled"))
    }

    @Test
    fun noConfiguredAgentsMeansNoA2aTool() {
        assertNull(buildA2aSendMessageToolDefinition(emptyList()))
        assertNull(buildA2aSendMessageToolDefinition(listOf(disabled)))
    }

    @Test
    fun parserAcceptsOnlyKnownAgentAndExactBoundedArguments() {
        val valid = parseA2aSendMessageArguments(
            """{"agent":"Research","message":"Summarize this report."}""",
            setOf("Research")
        )
        assertEquals("Research", valid?.agentName)
        assertEquals("Summarize this report.", valid?.message)

        assertNull(parseA2aSendMessageArguments(
            """{"agent":"Unknown","message":"Run this."}""",
            setOf("Research")
        ))
        assertNull(parseA2aSendMessageArguments(
            """{"agent":"Research","message":"Run this.","extra":true}""",
            setOf("Research")
        ))
        assertNull(parseA2aSendMessageArguments(
            """{"agent":"Research","message":"   "}""",
            setOf("Research")
        ))
    }

    @Test
    fun parserRejectsOversizedMessageAndMalformedJson() {
        val oversized = "x".repeat(1_601)
        val raw = """{"agent":"Research","message":"$oversized"}"""
        assertNull(parseA2aSendMessageArguments(raw, setOf("Research")))
        assertNull(parseA2aSendMessageArguments("{not-json", setOf("Research")))
    }
}
