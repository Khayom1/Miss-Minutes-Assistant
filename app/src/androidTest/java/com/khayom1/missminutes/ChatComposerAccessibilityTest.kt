package com.khayom1.missminutes

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import com.khayom1.missminutes.ui.InactiveComposerDraftRetainer
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.khayom1.missminutes.ai.AiCompletion
import com.khayom1.missminutes.ai.AiProvider
import com.khayom1.missminutes.ai.AiProviderException
import com.khayom1.missminutes.ai.AiRequest
import com.khayom1.missminutes.ai.DeepSeekApiKeyStore
import com.khayom1.missminutes.ai.SpeechInputProvider
import com.khayom1.missminutes.ai.TtsProvider
import com.khayom1.missminutes.memory.AndroidKeystoreConversationCipher
import com.khayom1.missminutes.memory.ConversationCipher
import com.khayom1.missminutes.memory.LocalConversationStore
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ChatComposerAccessibilityTest {
    private val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val restorationTester = StateRestorationTester(composeRule)
    private val inactiveDraftRetainer = InactiveComposerDraftRetainer()
    private lateinit var conversationStore: LocalConversationStore
    private lateinit var databaseName: String
    private val aiProvider = FakeAiProvider()
    private val apiKeyStore = MemoryApiKeyStore()
    private val cipher = FailingOnceCipher(AndroidKeystoreConversationCipher("miss_minutes_test_chat_a11y_aes_v1"))

    // Outer rule owns the disposable DB until the Compose host and composition
    // have been torn down. This test does not grant or request microphone access.
    private val storeRule = object : ExternalResource() {
        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSharedPreferences("app_preferences", 0).edit().clear().commit()
            context.getSharedPreferences("plugin_manifest_store", 0).edit().clear().commit()
            context.getSharedPreferences("plugin_user_consent", 0).edit().clear().commit()
            context.getSharedPreferences("device_tool_permissions", 0).edit().clear().commit()
            databaseName = "ui-chat-a11y-test-${UUID.randomUUID()}.db"
            conversationStore = LocalConversationStore(
                context,
                cipher,
                databaseName
            )
        }

        override fun after() {
            try {
                conversationStore.close()
            } finally {
                InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(databaseName)
            }
        }
    }

    @get:Rule
    val testRule: RuleChain = RuleChain.outerRule(storeRule).around(composeRule)

    private class FailingOnceCipher(private val delegate: ConversationCipher) : ConversationCipher {
        val failPlaintext = AtomicReference<String?>(null)
        val failures = AtomicInteger()
        val failDecryptPlaintext = AtomicReference<String?>(null)
        val decryptFailures = AtomicInteger()
        val blockPlaintext = AtomicReference<String?>(null)
        val blockStarted = CompletableDeferred<Unit>()
        val blockRelease = CountDownLatch(1)

        override fun encrypt(ownerId: String, plaintext: String): String {
            val expected = failPlaintext.get()
            if (expected != null && plaintext == expected && failPlaintext.compareAndSet(expected, null)) {
                failures.incrementAndGet()
                throw IllegalStateException("Synthetic transaction write failure")
            }
            val blocked = blockPlaintext.get()
            if (blocked != null && plaintext == blocked && blockPlaintext.compareAndSet(blocked, null)) {
                blockStarted.complete(Unit)
                check(blockRelease.await(15, TimeUnit.SECONDS)) { "Synthetic save barrier timed out" }
            }
            return delegate.encrypt(ownerId, plaintext)
        }

        override fun decrypt(ownerId: String, ciphertext: String): String {
            val plaintext = delegate.decrypt(ownerId, ciphertext)
            val requested = failDecryptPlaintext.get()
            if (requested != null && plaintext == requested && failDecryptPlaintext.compareAndSet(requested, null)) {
                decryptFailures.incrementAndGet()
                throw IllegalStateException("Synthetic post-delete read failure")
            }
            return plaintext
        }
    }

    private class MemoryApiKeyStore : DeepSeekApiKeyStore {
        var key: String? = null
        override fun load(): String? = key
        override fun save(apiKey: String) { key = apiKey }
        override fun clear() { key = null }
    }

    private class FakeAiProvider : AiProvider {
        var pendingCompletion: CompletableDeferred<AiCompletion>? = null
        var nextError: AiProviderException? = null
        val firstRequestEntered = CompletableDeferred<AiRequest>()
        val requestCount = AtomicInteger()

        override suspend fun complete(request: AiRequest): AiCompletion {
            requestCount.incrementAndGet()
            firstRequestEntered.complete(request)
            nextError?.let { throw it }
            return pendingCompletion?.await() ?: AiCompletion(content = "Mock AI response", model = "test-mock")
        }
    }

    @Before
    fun setUp() {
        restorationTester.setContent {
            com.khayom1.missminutes.ui.MissMinutesApp(
                aiProvider = aiProvider,
                apiKeyStore = apiKeyStore,
                ttsProvider = object : TtsProvider {
                    override fun speak(text: String, onDone: () -> Unit, onError: () -> Unit) = onDone()
                    override fun stop() = Unit
                    override fun close() = Unit
                },
                speechInputProvider = object : SpeechInputProvider {
                    override fun start(
                        locale: java.util.Locale,
                        onResult: (String) -> Unit,
                        onError: () -> Unit
                    ) = error("Speech input must not start in a typed chat test")
                    override fun stop() = Unit
                    override fun close() = Unit
                },
                conversationStore = conversationStore,
                inactiveDraftRetainer = inactiveDraftRetainer
            )
        }
        waitForChatScreen()
    }

    private fun waitForChatScreen() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            // During Activity startup the root may not be registered yet.
            // Wait for an actual input node; no-root is not success.
            composeRule.onAllNodesWithTag("chat_input").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun assertChatReady() {
        waitForChatScreen()
        composeRule.onNodeWithText("How can I help?").assertIsDisplayed()
    }

    private fun openSettings() {
        composeRule.onNodeWithTag("app_menu").performClick()
        composeRule.onNodeWithTag("main_nav_settings").performClick()
    }

    @Test
    fun tajikChatDistinguishesPendingStatusFromCancelAndSend() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithText("Тоҷикӣ").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Танзимоти барнома").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("new_chat_action").performClick()
        waitForChatScreen()
        composeRule.onNodeWithText("Чӣ кӯмак лозим аст?").assertIsDisplayed()

        val pending = CompletableDeferred<AiCompletion>()
        aiProvider.pendingCompletion = pending
        composeRule.onNodeWithTag("chat_input").performTextInput("Салом")
        composeRule.onNodeWithContentDescription("Фиристодан").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            aiProvider.firstRequestEntered.isCompleted &&
                composeRule.onAllNodesWithTag("chat_cancel").fetchSemanticsNodes().isNotEmpty()
        }
        val status = composeRule.onNodeWithTag("chat_pending_status")
        status.assertIsDisplayed().assertTextContains("Интизори ҷавоб…")
        assertEquals(LiveRegionMode.Polite, status.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        assertEquals(1, composeRule.onAllNodesWithText("Интизори ҷавоб…").fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("Waiting for a reply…").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithContentDescription("Бекор кардан").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithTag("chat_send").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Фиристодан").assertIsDisplayed()
        assertEquals(1, aiProvider.requestCount.get())
    }

    @Test
    fun failedUserSaveKeepsOriginalDraftAndExplicitRetrySavesOnce() {
        assertChatReady()
        val owner = "guest-local"
        // Create and stay inside one real, disposable local conversation.
        composeRule.onNodeWithTag("chat_input").performTextInput("Seed conversation")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mock AI response").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty()
        }
        val conversationId = conversationStore.listConversations(owner).single().id
        val before = conversationStore.getMessages(owner, conversationId)
        assertEquals(2, before.size)
        assertEquals(1, aiProvider.requestCount.get())

        val draft = "  Retry exact draft  "
        val normalized = draft.trim()
        val input = composeRule.onNodeWithTag("chat_input")
        input.performTextInput(draft)
        assertEquals(draft, input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        cipher.failPlaintext.set(normalized)
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            cipher.failures.get() == 1 &&
                composeRule.onAllNodesWithTag("chat_error").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty()
        }

        // The encrypted SQLite insert really rolled back; no provider or auto retry.
        assertEquals(before, conversationStore.getMessages(owner, conversationId))
        assertEquals(1, aiProvider.requestCount.get())
        assertEquals("Original unsent draft must survive failed local save", draft,
            input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            aiProvider.requestCount.get() == 2 &&
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty() &&
                conversationStore.getMessages(owner, conversationId).size == 4
        }
        val after = conversationStore.getMessages(owner, conversationId)
        assertEquals(1, after.count { it.role == LocalConversationStore.ROLE_USER && it.content == normalized })
        assertEquals(1, cipher.failures.get())
        assertEquals(2, aiProvider.requestCount.get())
        assertEquals("", input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test
    fun providerFailureAfterConfirmedSaveDoesNotRestoreDuplicateDraft() {
        assertChatReady()
        aiProvider.nextError = AiProviderException.Unavailable()
        val input = composeRule.onNodeWithTag("chat_input")
        input.performTextInput("Confirmed local message")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            aiProvider.requestCount.get() == 1 &&
                composeRule.onAllNodesWithTag("chat_error").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty()
        }
        val id = conversationStore.listConversations("guest-local").single().id
        val rows = conversationStore.getMessages("guest-local", id)
        assertEquals(1, rows.size)
        assertEquals("Confirmed local message", rows.single().content)
        assertEquals("", input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals(1, aiProvider.requestCount.get())
    }

    @Test
    fun cancellationDuringLocalSaveDoesNotSendOrClearNewerDraft() {
        assertChatReady()
        val input = composeRule.onNodeWithTag("chat_input")
        val first = "Commit while cancelling"
        val newer = "Newer unsent text"
        val id = conversationStore.listConversations("guest-local").single().id
        cipher.blockPlaintext.set(first)
        input.performTextInput(first)
        composeRule.onNodeWithTag("chat_send").performClick()
        try {
            composeRule.waitUntil(timeoutMillis = 5_000) {
                cipher.blockStarted.isCompleted &&
                    composeRule.onAllNodesWithTag("chat_cancel").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
            }
            val pending = composeRule.onNodeWithTag("chat_pending_status")
            pending.assertIsDisplayed().assertTextContains("Saving your message on this device…")
            assertEquals(LiveRegionMode.Polite, pending.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
            composeRule.onNodeWithTag("chat_cancel").performClick()
            pending.assertIsDisplayed().assertTextContains("Finishing local save. No AI request will be sent.")
            composeRule.onNodeWithTag("chat_cancel").assertIsNotEnabled()
            composeRule.onNodeWithTag("speech_input").assertIsNotEnabled()
            input.performTextReplacement(newer)
            assertEquals(0, aiProvider.requestCount.get())
        } finally {
            cipher.blockRelease.countDown()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            // A missing root cannot establish that pending has disappeared.
            composeRule.onAllNodesWithTag("chat_send").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() &&
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty() &&
                conversationStore.getMessages("guest-local", id).size == 1
        }
        assertEquals(first, conversationStore.getMessages("guest-local", id).single().content)
        assertEquals(newer, input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals(0, aiProvider.requestCount.get())
    }


    @Test
    fun committedActiveDeleteThenReloadFailureFencesSendUntilExplicitSelection() {
        assertChatReady()
        val owner = "guest-local"
        val firstText = "Synthetic surviving chat"
        val secondText = "Synthetic chat to delete"
        fun sendSeed(text: String) {
            composeRule.onNodeWithTag("chat_input").performTextInput(text)
            composeRule.onNodeWithTag("chat_send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Mock AI response").fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty()
            }
        }
        sendSeed(firstText)
        val first = conversationStore.listConversations(owner).single().id
        composeRule.onNodeWithTag("new_chat_action").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            conversationStore.listConversations(owner).size == 2 &&
                composeRule.onAllNodesWithText("How can I help?").fetchSemanticsNodes().isNotEmpty()
        }
        val second = conversationStore.listConversations(owner).single { it.id != first }.id
        sendSeed(secondText)
        val sent = aiProvider.requestCount.get()
        val originalUnsent = "Unsent before deletion 😀"
        composeRule.onNodeWithTag("chat_input").performTextReplacement(originalUnsent)
        composeRule.onNodeWithTag("app_menu").performClick()
        composeRule.onNodeWithTag("main_nav_history").performClick()
        composeRule.onNodeWithTag("history_more_$second").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        // Fail exactly one decrypted value from the surviving conversation;
        // no provider, microphone, permission or real user data.
        cipher.failDecryptPlaintext.set(firstText)
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { cipher.decryptFailures.get() == 1 }
        assertTrue(conversationStore.listConversations(owner).none { it.id == second })
        composeRule.onNodeWithTag("app_menu").performClick()
        composeRule.onNodeWithTag("main_nav_chat").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Your unsent text has no chat. Choose New chat to recover it, or erase the draft before opening another chat.")
                .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        fun assertExactDraft(expected: String) {
            assertEquals(expected, composeRule.onNodeWithTag("chat_input")
                .fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        }
        assertExactDraft(originalUnsent)
        val recoveryText = "Unsent recovery draft  😀 "
        composeRule.onNodeWithTag("chat_input").performTextReplacement(recoveryText)
        assertExactDraft(recoveryText)
        composeRule.onNodeWithTag("chat_send").assertIsNotEnabled()
        composeRule.onNodeWithTag("speech_input").assertIsNotEnabled()
        assertEquals(sent, aiProvider.requestCount.get())
        // Existing conversation must never consume an unbound recovery draft.
        composeRule.onNodeWithTag("app_menu").performClick()
        composeRule.onNodeWithTag("main_nav_history").performClick()
        composeRule.onNodeWithTag("history_open_$first").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("chat_input").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        assertExactDraft(recoveryText)
        composeRule.onNodeWithTag("chat_send").assertIsNotEnabled()
        assertEquals(sent, aiProvider.requestCount.get())
        composeRule.onNodeWithContentDescription("Recover draft in new chat").assertIsDisplayed()
        composeRule.onNodeWithTag("new_chat_action").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("conversation_load_status")
                .fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
        }
        assertExactDraft(recoveryText)
        assertTrue(conversationStore.listConversations(owner).any { it.id == first })
        val recovered = conversationStore.listConversations(owner).single { it.id != first }.id
        assertTrue(conversationStore.getMessages(owner, recovered).isEmpty())
        assertTrue(conversationStore.getMessages(owner, first).any { it.content == firstText })
        assertEquals(sent, aiProvider.requestCount.get())
    }

    @Test
    fun configurationStyleRestorationPreservesTwoExactUnsentDraftsWithoutProvider() {
        fun inputText(): String = composeRule.onNodeWithTag("chat_input")
            .fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        fun waitForDraft(expected: String) {
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("chat_input").fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() &&
                    composeRule.onAllNodesWithTag("conversation_load_status").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty() &&
                    inputText() == expected
            }
        }
        fun open(id: String) {
            composeRule.onNodeWithTag("app_menu").performClick()
            composeRule.onNodeWithTag("main_nav_history").performClick()
            composeRule.onNodeWithTag("history_open_$id").performClick()
        }
        waitForDraft("")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            conversationStore.listConversations("guest-local").size == 1
        }
        val first = conversationStore.listConversations("guest-local").single().id
        val firstDraft = "  Draft A 😀\nточно  "
        val secondDraft = "Draft B\n  тоҷикӣ 😀 "
        composeRule.onNodeWithTag("chat_input").performTextReplacement(firstDraft)
        waitForDraft(firstDraft)
        composeRule.onNodeWithTag("new_chat_action").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            conversationStore.listConversations("guest-local").size == 2
        }
        val second = conversationStore.listConversations("guest-local").first { it.id != first }.id
        waitForDraft("")
        composeRule.onNodeWithTag("chat_input").performTextReplacement(secondDraft)
        waitForDraft(secondDraft)
        // Synthetic Compose saved-state restoration with the same retained
        // in-memory owner. This is not a process-death or real rotation claim.
        restorationTester.emulateSavedInstanceStateRestore()
        waitForDraft(secondDraft)
        open(first)
        waitForDraft(firstDraft)
        open(second)
        waitForDraft(secondDraft)
        assertEquals(0, aiProvider.requestCount.get())
    }

}
