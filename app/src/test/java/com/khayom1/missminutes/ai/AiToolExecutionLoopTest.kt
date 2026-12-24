package com.khayom1.missminutes.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiToolExecutionLoopTest {
    private val schema = Json.parseToJsonElement(
        """{"type":"object","properties":{},"required":[],"additionalProperties":false}"""
    ).jsonObject
    private val tool = AiToolDefinition("plugin_status", "Read device status", schema, sideEffect = true)

    private class ScriptedProvider(vararg scripted: AiCompletion) : AiProvider {
        val requests = mutableListOf<AiRequest>()
        private val responses = scripted.toMutableList()

        override suspend fun complete(request: AiRequest): AiCompletion {
            requests += request
            return responses.removeAt(0)
        }
    }

    @Test
    fun blankFinalCompletionIsRejectedWithoutRetryOrToolCalls() = runBlocking {
        for (text in listOf("", " \t\n")) {
            val provider = ScriptedProvider(AiCompletion(text, "test-mock"))
            var executions = 0
            val result = runCatching {
                AiToolExecutionLoop(provider, AiToolExecutor {
                    executions++
                    AiToolExecutionResult("unexpected")
                }).complete(AiRequest(messages = listOf(AiMessage(AiRole.USER, "Check reply"))))
            }
            assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
            assertEquals(1, provider.requests.size)
            assertEquals(0, executions)
        }
    }

    @Test
    fun blankFinalCompletionAfterOneFakeToolDoesNotReplay() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "test-mock", listOf(AiToolCall("call_1", "plugin_status", "{}"))),
            AiCompletion(" ", "test-mock")
        )
        var executions = 0
        val result = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("synthetic result")
            }).complete(AiRequest(messages = listOf(AiMessage(AiRole.USER, "Check reply")), tools = listOf(tool)))
        }
        assertTrue(result.exceptionOrNull() is AiProviderException.InvalidResponse)
        assertEquals(2, provider.requests.size)
        assertEquals(1, executions)
    }

    @Test
    fun executesOnlyAdvertisedToolAndReturnsResultToModel() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}"))),
            AiCompletion("Battery is 78 percent.", "deepseek-flash")
        )
        var executions = 0
        val result = AiToolExecutionLoop(
            provider,
            AiToolExecutor {
                executions++
                AiToolExecutionResult("SUCCESS: 78 percent battery")
            }
        ).complete(
            AiRequest(
                messages = listOf(AiMessage(AiRole.USER, "Check my battery")),
                tools = listOf(tool)
            )
        )

        assertEquals("Battery is 78 percent.", result.content)
        assertEquals(1, executions)
        assertEquals(AiRole.ASSISTANT, provider.requests[1].messages[1].role)
        assertEquals(AiRole.TOOL, provider.requests[1].messages[2].role)
        assertEquals("call_1", provider.requests[1].messages[2].toolCallId)
    }

    @Test
    fun unknownToolNameIsRejectedBeforeAnyExecution() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "unadvertised_tool", "{}")))
        )
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("should not execute")
            }).complete(
                AiRequest(
                    messages = listOf(AiMessage(AiRole.USER, "Do something")),
                    tools = listOf(tool)
                )
            )
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(0, executions)
    }

    @Test
    fun reusedToolCallIdsAcrossRoundsAreRejectedBeforeSecondExecution() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}"))),
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}")))
        )
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("ok")
            }).complete(
                AiRequest(
                    messages = listOf(AiMessage(AiRole.USER, "Check battery")),
                    tools = listOf(tool)
                )
            )
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(1, executions)
    }

    @Test
    fun toolResultsAreTruncatedToRemainingConversationBudget() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}"))),
            AiCompletion("done", "deepseek-flash")
        )
        val initialMessages = listOf(
            AiMessage(AiRole.SYSTEM, "a".repeat(8_000)),
            AiMessage(AiRole.SYSTEM, "b".repeat(8_000)),
            AiMessage(AiRole.USER, "c".repeat(3_500))
        )
        AiToolExecutionLoop(provider, AiToolExecutor {
            AiToolExecutionResult("x".repeat(1_000))
        }).complete(AiRequest(messages = initialMessages, tools = listOf(tool)))

        val followUp = provider.requests[1].messages
        assertEquals(20_000, followUp.sumOf { it.content.length })
        assertEquals(500, followUp.last().content.length)
        assertEquals(AiRole.TOOL, followUp.last().role)
    }

    private fun limitedBudgetRequest(remaining: Int, tools: List<AiToolDefinition>): AiRequest =
        AiRequest(
            messages = listOf(
                AiMessage(AiRole.SYSTEM, "a".repeat(8_000)),
                AiMessage(AiRole.SYSTEM, "b".repeat(8_000)),
                AiMessage(AiRole.USER, "c".repeat(4_000 - remaining))
            ),
            tools = tools
        )

    @Test
    fun insufficientRoundResultBudgetRejectsBeforeAnyToolExecution() = runBlocking {
        val other = tool.copy(name = "plugin_other")
        for ((remaining, activeTools) in listOf(0 to listOf(tool), 159 to listOf(tool, other))) {
            val calls = activeTools.mapIndexed { index, definition ->
                AiToolCall("call_$index", definition.name, "{}")
            }
            val provider = ScriptedProvider(AiCompletion("", "test-mock", calls))
            var executions = 0
            val error = runCatching {
                AiToolExecutionLoop(provider, AiToolExecutor {
                    executions++
                    AiToolExecutionResult("x".repeat(1_000))
                }).complete(limitedBudgetRequest(remaining, activeTools))
            }.exceptionOrNull()
            assertTrue(error is AiProviderException.InvalidResponse)
            assertEquals("No tool may execute when its round cannot fit", 0, executions)
            assertEquals(1, provider.requests.size)
        }
    }

    @Test
    fun resultBudgetIsReservedForEveryCallInAnAcceptedRound() = runBlocking {
        val other = tool.copy(name = "plugin_other")
        val calls = listOf(
            AiToolCall("call_1", tool.name, "{}"),
            AiToolCall("call_2", other.name, "{}")
        )
        val provider = ScriptedProvider(AiCompletion("", "test-mock", calls), AiCompletion("Done", "test-mock"))
        var executions = 0
        val response = AiToolExecutionLoop(provider, AiToolExecutor { call ->
            executions++
            AiToolExecutionResult(if (call.id == "call_1") "x".repeat(1_000) else "Second outcome")
        }).complete(limitedBudgetRequest(160, listOf(tool, other)))
        assertEquals("Done", response.content)
        assertEquals(2, executions)
        assertEquals(2, provider.requests.size)
        val followUp = provider.requests.last().messages
        val results = followUp.filter { it.role == AiRole.TOOL }
        assertEquals(listOf("call_1", "call_2"), results.map { it.toolCallId })
        assertEquals("x".repeat(80), results[0].content)
        assertEquals("Second outcome", results[1].content)
        assertTrue(followUp.sumOf { it.content.length } <= 20_000)
    }

    @Test
    fun boundedToolResultDoesNotSplitSurrogatePair() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "test-mock", listOf(AiToolCall("call_1", tool.name, "{}"))),
            AiCompletion("Done", "test-mock")
        )
        AiToolExecutionLoop(provider, AiToolExecutor {
            AiToolExecutionResult("x".repeat(79) + "\uD83C\uDF0D")
        }).complete(limitedBudgetRequest(80, listOf(tool)))
        assertEquals("x".repeat(79), provider.requests.last().messages.last().content)
    }

    @Test
    fun oversizedFinalCompletionIsRejectedWithoutRetry() = runBlocking {
        val provider = ScriptedProvider(AiCompletion("x".repeat(8_001), "test-mock"))
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("unexpected")
            }).complete(AiRequest(messages = listOf(AiMessage(AiRole.USER, "Check reply"))))
        }.exceptionOrNull()
        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(0, executions)
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun toolLoopRejectsMessageCountOverflowBeforeExecuting() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}")))
        )
        val messages = (1..31).map { AiMessage(AiRole.SYSTEM, "system") } +
            AiMessage(AiRole.USER, "final user message")
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("should not execute")
            }).complete(AiRequest(messages = messages, tools = listOf(tool)))
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(0, executions)
    }

    @Test
    fun toolRoundLimitStopsUnboundedModelLoops() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}"))),
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_2", "plugin_status", "{}")))
        )
        val error = runCatching {
            AiToolExecutionLoop(
                provider,
                AiToolExecutor { AiToolExecutionResult("ok") },
                maxToolRounds = 1
            ).complete(
                AiRequest(
                    messages = listOf(AiMessage(AiRole.USER, "Check battery")),
                    tools = listOf(tool)
                )
            )
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
    }

    @Test
    fun duplicateSideEffectCallsWithDifferentIdsAreRejectedBeforeExecution() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion(
                "",
                "deepseek-flash",
                listOf(
                    AiToolCall("call_1", "plugin_status", "{}"),
                    AiToolCall("call_2", "plugin_status", "{}")
                )
            )
        )
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("ok")
            }).complete(
                AiRequest(
                    messages = listOf(AiMessage(AiRole.USER, "Do the action once")),
                    tools = listOf(tool)
                )
            )
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(0, executions)
    }

    @Test
    fun duplicateSideEffectCallsAcrossRoundsAreRejectedEvenWithNewCallIds() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_1", "plugin_status", "{}"))),
            AiCompletion("", "deepseek-flash", listOf(AiToolCall("call_2", "plugin_status", "{}")))
        )
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("ok")
            }).complete(
                AiRequest(
                    messages = listOf(AiMessage(AiRole.USER, "Do the action once")),
                    tools = listOf(tool)
                )
            )
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(1, executions)
    }
    @Test
    fun duplicateActionArgumentsAreCanonicalizedIndependentOfObjectKeyOrder() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion(
                "",
                "deepseek-flash",
                listOf(
                    AiToolCall("call_1", "plugin_status", """{"x":1,"y":2}"""),
                    AiToolCall("call_2", "plugin_status", """{"y":2,"x":1}""")
                )
            )
        )
        var executions = 0
        val error = runCatching {
            AiToolExecutionLoop(provider, AiToolExecutor {
                executions++
                AiToolExecutionResult("ok")
            }).complete(
                AiRequest(
                    messages = listOf(AiMessage(AiRole.USER, "Do the action once")),
                    tools = listOf(tool)
                )
            )
        }.exceptionOrNull()

        assertTrue(error is AiProviderException.InvalidResponse)
        assertEquals(0, executions)
    }


    @Test
    fun duplicateReadOnlyCallsAreNotRejectedAsSideEffects() = runBlocking {
        val provider = ScriptedProvider(
            AiCompletion(
                "",
                "deepseek-flash",
                listOf(
                    AiToolCall("call_1", "plugin_status", "{}"),
                    AiToolCall("call_2", "plugin_status", "{}")
                )
            ),
            AiCompletion("Status checked twice.", "deepseek-flash")
        )
        var executions = 0
        val result = AiToolExecutionLoop(provider, AiToolExecutor {
            executions++
            AiToolExecutionResult("ok")
        }).complete(
            AiRequest(
                messages = listOf(AiMessage(AiRole.USER, "Read status")),
                tools = listOf(tool.copy(sideEffect = false))
            )
        )

        assertEquals("Status checked twice.", result.content)
        assertEquals(2, executions)
    }

}
