package com.khayom1.missminutes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertTextContains
import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.khayom1.missminutes.ai.AiCompletion
import com.khayom1.missminutes.ai.AiMessage
import com.khayom1.missminutes.ai.AiProvider
import com.khayom1.missminutes.ai.AiProviderException
import com.khayom1.missminutes.ai.DeepSeekApiKeyStore
import kotlinx.coroutines.CompletableDeferred
import com.khayom1.missminutes.ai.AiRequest
import com.khayom1.missminutes.ai.TtsProvider
import com.khayom1.missminutes.ai.SpeechInputProvider
import com.khayom1.missminutes.voice.WakeWordServiceState
import com.khayom1.missminutes.memory.AndroidKeystoreConversationCipher
import com.khayom1.missminutes.memory.LocalConversationStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.ExternalResource
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    private val microphonePermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var aiProvider: FakeAiProvider
    private lateinit var companyUriHandler: RecordingUriHandler

    private class RecordingUriHandler : UriHandler {
        val openedUris = mutableListOf<String>()
        var shouldFail = false

        override fun openUri(uri: String) {
            if (shouldFail) throw IllegalArgumentException("No activity can handle URI")
            openedUris += uri
        }
    }
    private lateinit var apiKeyStore: MemoryApiKeyStore
    private lateinit var conversationStore: LocalConversationStore
    private lateinit var conversationDatabaseName: String

    private class MemoryApiKeyStore : DeepSeekApiKeyStore {
        var key: String? = null
        override fun load(): String? = key
        override fun save(apiKey: String) { key = apiKey }
        override fun clear() { key = null }
    }

    private class FakeAiProvider : AiProvider {
        var lastRequest: AiRequest? = null
        var nextError: AiProviderException? = null
        var pendingCompletion: CompletableDeferred<AiCompletion>? = null
        val firstRequestEntered = CompletableDeferred<AiRequest>()
        val requestCount = AtomicInteger()

        override suspend fun complete(request: AiRequest): AiCompletion {
            lastRequest = request
            requestCount.incrementAndGet()
            firstRequestEntered.complete(request)
            nextError?.let { throw it }
            pendingCompletion?.let { return it.await() }
            return AiCompletion(
                content = "Mock AI response",
                model = "test-mock"
            )
        }
    }

    // The database must outlive all composition effects, including activity teardown.
    private val storeRule = object : ExternalResource() {
        override fun before() {
            aiProvider = FakeAiProvider()
            apiKeyStore = MemoryApiKeyStore()
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSharedPreferences("app_preferences", 0).edit().clear().commit()
            context.getSharedPreferences("plugin_manifest_store", 0).edit().clear().commit()
            context.getSharedPreferences("plugin_user_consent", 0).edit().clear().commit()
            context.getSharedPreferences("device_tool_permissions", 0).edit().clear().commit()
            conversationDatabaseName = "ui-memory-test-${UUID.randomUUID()}.db"
            conversationStore = LocalConversationStore(
                context,
                AndroidKeystoreConversationCipher("miss_minutes_test_conversation_aes_v1"),
                conversationDatabaseName
            )
        }

        override fun after() {
            try {
                conversationStore.close()
            } finally {
                InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(conversationDatabaseName)
            }
        }
    }

    @get:Rule
    val testRule: RuleChain = RuleChain.outerRule(microphonePermissionRule).around(storeRule).around(composeRule)

    @Before
    fun setUp() {
        companyUriHandler = RecordingUriHandler()
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides companyUriHandler) {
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
                    ) = onError()
                    override fun stop() = Unit
                    override fun close() = Unit
                },
                conversationStore = conversationStore
            )
            }
        }
        waitForChatScreen()
    }

    private fun waitForChatScreen() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("chat_input").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertChatReady() {
        waitForChatScreen()
        composeRule.onNodeWithText("How can I help?").assertIsDisplayed()
    }

    private fun openDrawer() {
        composeRule.onNodeWithTag("app_menu").performClick()
    }

    private fun openSettings() {
        openDrawer()
        composeRule.onNodeWithTag("main_nav_settings").performClick()
    }

    private fun openHistory() {
        openDrawer()
        composeRule.onNodeWithTag("main_nav_history").performClick()
    }

    @Test
    fun guestWorkspaceOpensAssistantWithoutAccount() {
        waitForChatScreen()

        composeRule.onNodeWithText("How can I help?").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_input").performTextInput("Hello without an account")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mock AI response").fetchSemanticsNodes().isNotEmpty()
        }

        assertTrue(conversationStore.listConversations("guest-local").isNotEmpty())
    }

    @Test
    fun guestProviderCredentialFailureDoesNotForceAccountRegistration() {
        waitForChatScreen()

        aiProvider.nextError = AiProviderException.MissingApiKey()
        composeRule.onNodeWithTag("chat_input").performTextInput("Check guest credentials")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(
                "Add your DeepSeek API key in Settings to use AI replies. Guest conversations remain on this device."
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("chat_input").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Sign in to Miss Minutes").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun topControlsExposeDrawerHistoryNewChatAndSettings() {
        assertChatReady()

        openDrawer()
        composeRule.onNodeWithTag("main_nav_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("main_nav_history").assertIsDisplayed()
        composeRule.onNodeWithTag("main_nav_settings").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Dashboard").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("main_nav_history").performClick()
        composeRule.onAllNodesWithText("Conversation history").get(0).assertIsDisplayed()

        openDrawer()
        composeRule.onNodeWithTag("main_nav_settings").performClick()
        composeRule.onAllNodesWithText("App settings").get(0).assertIsDisplayed()

        composeRule.onNodeWithTag("new_chat_action").performClick()
        waitForChatScreen()
        composeRule.onNodeWithText("How can I help?").assertIsDisplayed()
    }

    @Test
    fun settingsAreOrganizedIntoReadableSections() {
        assertChatReady()
        openSettings()

        listOf(
            "Language & appearance",
            "AI & voice",
            "Assistant controls",
            "Connections & agents",
            "Plugins & device tools",
            "Tasks & memory",
            "Backup & data",
            "App updates"
        ).forEach { heading ->
            composeRule.onNodeWithText(heading).performScrollTo().assertIsDisplayed()
        }
    }


    @Test
    fun appUpdateSettingsExposeTheInAppUpdateControls() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithTag("settings_section_updates").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("update_check_now").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun githubConnectionIsAvailableInSettings() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithText("Connections & agents").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("GitHub").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("github_create_token").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("github_token_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("github_connect").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsSectionsCanBeReachedByScrolling() {
        assertChatReady()
        openSettings()

        composeRule.onNodeWithTag("settings_section_connections").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("GitHub").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("github_create_token").performScrollTo().assertIsDisplayed()
    }
    @Test
    fun chatComposerCallsInjectedProviderAndRendersItsResponse() {
        assertChatReady()

        composeRule.onNodeWithTag("chat_input").performTextInput("Check the local guest chat")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mock AI response")
                .fetchSemanticsNodes().isNotEmpty()
        }

        val ownerId = "guest-local"
        val savedConversation = conversationStore.listConversations(ownerId).single()
        val savedMessages = conversationStore.getMessages(ownerId, savedConversation.id)
        assertTrue(savedMessages.any { it.role == LocalConversationStore.ROLE_USER && it.content == "Check the local guest chat" })
        assertTrue(savedMessages.any { it.role == LocalConversationStore.ROLE_ASSISTANT && it.content == "Mock AI response" })
        composeRule.onNodeWithText("Mock AI response").performScrollTo().assertIsDisplayed()
        assertEquals(
            AiMessage(
                com.khayom1.missminutes.ai.AiRole.USER,
                "Check the local guest chat"
            ),
            aiProvider.lastRequest?.messages?.last()
        )
    }

    @Test
    fun historyPersistsConversationAndCanOpenIt() {
        assertChatReady()
        composeRule.onNodeWithTag("chat_input").performTextInput("Persistent conversation title")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mock AI response").fetchSemanticsNodes().isNotEmpty()
        }

        openHistory()
        composeRule.onAllNodesWithText("Persistent conversation title").get(0).assertIsDisplayed()
        val conversationId = conversationStore.listConversations("guest-local").single().id
        composeRule.onNodeWithTag("history_more_$conversationId").performClick()
        composeRule.onNodeWithText("Open").performClick()
        // A restored conversation is not an empty workspace; verify its message and composer.
        waitForChatScreen()
        composeRule.onNodeWithTag("chat_input").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_message_list")
            .performScrollToNode(hasText("Persistent conversation title"))
        composeRule.onAllNodesWithText("Persistent conversation title").get(0).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mock AI response").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("chat_message_list")
            .performScrollToNode(hasText("Mock AI response"))
        composeRule.onNodeWithText("Mock AI response").assertIsDisplayed()
    }

    @Test
    fun unsentDraftsStayWithTheirOwnConversations() {
        assertChatReady()
        val originalId = conversationStore.listConversations("guest-local").single().id
        composeRule.onNodeWithTag("chat_input").performTextInput("First unsent draft")
        openHistory()
        composeRule.onNodeWithTag("new_chat_action").performClick()
        waitForChatScreen()
        assertTrue(composeRule.onAllNodesWithText("First unsent draft").fetchSemanticsNodes().isEmpty())
        val secondId = conversationStore.listConversations("guest-local").single { it.id != originalId }.id
        composeRule.onNodeWithTag("chat_input").performTextInput("Second unsent draft")

        fun openDraft(id: String) {
            openHistory()
            composeRule.onNodeWithTag("history_more_" + id).performClick()
            composeRule.onNodeWithText("Open").performClick()
            waitForChatScreen()
        }

        openDraft(originalId)
        composeRule.onNodeWithTag("chat_input").assertTextContains("First unsent draft")
        assertTrue(composeRule.onAllNodesWithText("Second unsent draft").fetchSemanticsNodes().isEmpty())
        openDraft(secondId)
        composeRule.onNodeWithTag("chat_input").assertTextContains("Second unsent draft")
        assertTrue(composeRule.onAllNodesWithText("First unsent draft").fetchSemanticsNodes().isEmpty())
        assertEquals(0, aiProvider.requestCount.get())
        assertTrue(conversationStore.getMessages("guest-local", originalId).isEmpty())
        assertTrue(conversationStore.getMessages("guest-local", secondId).isEmpty())
    }

    @Test
    fun lateResponseFromPreviousConversationDoesNotAppearInNewConversation() {
        assertChatReady()
        val lateCompletion = CompletableDeferred<AiCompletion>()
        aiProvider.pendingCompletion = lateCompletion

        composeRule.onNodeWithTag("chat_input").performTextInput("Original conversation prompt")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isNotEmpty()
        }

        openHistory()
        composeRule.onNodeWithTag("new_chat_action").performClick()
        // Navigation happens after the new row is committed and loaded off the UI thread.
        waitForChatScreen()
        composeRule.onNodeWithText("How can I help?").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_input").assertIsDisplayed()

        composeRule.runOnIdle {
            lateCompletion.complete(AiCompletion(content = "Late original conversation response", model = "test-mock"))
        }
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Late original conversation response").fetchSemanticsNodes().size
        )
    }

    @Test
    fun userCanCancelPendingProviderRequestWithoutRenderingALateReply() {
        assertChatReady()
        val pending = CompletableDeferred<AiCompletion>()
        aiProvider.pendingCompletion = pending

        composeRule.onNodeWithTag("chat_input").performTextInput("Cancel this request")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            aiProvider.firstRequestEntered.isCompleted &&
                composeRule.onAllNodesWithTag("chat_cancel").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, aiProvider.requestCount.get())

        composeRule.onNodeWithContentDescription("Cancel").assertIsDisplayed()
        assertSinglePolitePendingStatus()
        composeRule.onNodeWithTag("chat_cancel").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("chat_send").fetchSemanticsNodes().isNotEmpty()
        }

        val scenario = composeRule.activityRule.scenario
        scenario.moveToState(Lifecycle.State.STARTED)
        pending.complete(AiCompletion(content = "Cancelled late response", model = "test-mock"))
        scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
        assertEquals(1, aiProvider.requestCount.get())
        assertTrue(composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Cancelled late response").fetchSemanticsNodes().isEmpty())

        val conversation = conversationStore.listConversations("guest-local").single()
        val savedMessages = conversationStore.getMessages("guest-local", conversation.id)
        assertEquals(1, savedMessages.count {
            it.role == LocalConversationStore.ROLE_USER && it.content == "Cancel this request"
        })
        assertFalse(savedMessages.any {
            it.role == LocalConversationStore.ROLE_ASSISTANT && it.content == "Cancelled late response"
        })

        composeRule.runOnIdle { aiProvider.pendingCompletion = null }
        composeRule.onNodeWithTag("chat_input").performTextInput("Explicit new request")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mock AI response").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, aiProvider.requestCount.get())
        assertTrue(composeRule.onAllNodesWithText("Cancelled late response").fetchSemanticsNodes().isEmpty())
    }

    private fun assertSinglePolitePendingStatus() {
        val pending = composeRule.onNodeWithTag("chat_pending_status")
        pending.assertIsDisplayed().assertTextContains("Waiting for a reply…")
        assertEquals(
            LiveRegionMode.Polite,
            pending.fetchSemanticsNode().config[SemanticsProperties.LiveRegion]
        )
        assertEquals(1, composeRule.onAllNodesWithText("Waiting for a reply…").fetchSemanticsNodes().size)
    }

    @Test
    fun politePendingStatusClearsWhenAFakeRequestSucceedsOrFails() {
        assertChatReady()
        for (succeeds in listOf(true, false)) {
            val request = CompletableDeferred<AiCompletion>()
            aiProvider.pendingCompletion = request
            composeRule.onNodeWithTag("chat_input").performTextInput("Check pending status: " + succeeds)
            composeRule.onNodeWithTag("chat_send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isNotEmpty()
            }
            assertSinglePolitePendingStatus()
            composeRule.runOnIdle {
                if (succeeds) {
                    request.complete(AiCompletion(content = "Pending status resolved", model = "test-mock"))
                } else {
                    request.completeExceptionally(IllegalStateException("Synthetic completion failure"))
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("chat_pending_status").fetchSemanticsNodes().isEmpty() &&
                    if (succeeds) {
                        composeRule.onAllNodesWithText("Pending status resolved").fetchSemanticsNodes().isNotEmpty()
                    } else {
                        composeRule.onAllNodesWithTag("chat_error").fetchSemanticsNodes().isNotEmpty()
                    }
            }
        }
    }

    @Test
    fun savedMemoryIsSentOnlyAfterExplicitOptIn() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithTag("memory_input").performScrollTo()
        composeRule.onNodeWithTag("memory_input").performTextInput("Prefers concise Tajik explanations")
        composeRule.onNodeWithText("Save memory").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText("Prefers concise Tajik explanations").fetchSemanticsNodes().isNotEmpty()
        }

        val memorySwitch = composeRule.onNodeWithTag("memory_context_toggle")
        memorySwitch.performScrollTo().assertIsOff()
        memorySwitch.performClick()
        composeRule.onNodeWithTag("new_chat_action").performClick()
        waitForChatScreen()
        composeRule.onNodeWithTag("chat_input").performTextInput("How should you explain?")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            aiProvider.lastRequest?.messages?.any { it.role.name == "SYSTEM" } == true
        }
        val requestMessages = aiProvider.lastRequest!!.messages
        assertEquals("SYSTEM", requestMessages.first().role.name)
        assertFalse(requestMessages.first().content.contains("Prefers concise Tajik explanations"))
        val memoryContext = requestMessages[1]
        assertEquals("USER", memoryContext.role.name)
        assertTrue(memoryContext.content.contains("Prefers concise Tajik explanations"))
    }

    @Test
    fun chatExposesUserInitiatedOfflineDictationControl() {
        assertChatReady()
        composeRule.onNodeWithTag("speech_input").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dictate").performClick()
        composeRule.onNodeWithText(
            "On-device speech recognition is unavailable or could not understand the speech."
        ).assertIsDisplayed()
    }

    @Test
    fun chatShowsAnimatedMissMinutesIdentityAndTwoWayVoiceControls() {
        assertChatReady()
        composeRule.onAllNodesWithTag("miss_minutes_avatar").get(0).assertIsDisplayed()
        composeRule.onNodeWithTag("speech_input").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_composer").assertIsDisplayed()
    }

    @Test
    fun rejectedDeepSeekKeyShowsClearSettingsHintWithoutAccountGate() {
        assertChatReady()
        aiProvider.nextError = AiProviderException.InvalidApiKey()
        composeRule.onNodeWithTag("chat_input").performTextInput("Test rejected API key")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(
                "DeepSeek rejected this API key. Check it or replace it in Settings."
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("chat_input").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Sign in to Miss Minutes").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun settingsSavesAndRemovesUserOwnedDeepSeekKey() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithTag("deepseek_api_key")
            .performScrollTo()
            .performTextInput("sk-user-owned-test-key-123456")
        composeRule.onNodeWithText("Save API key").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            apiKeyStore.key == "sk-user-owned-test-key-123456"
        }
        composeRule.onNodeWithText("Key is stored securely on this device.").assertIsDisplayed()
        composeRule.onNodeWithText("Remove key").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { apiKeyStore.key == null }
        assertEquals(null, apiKeyStore.key)
    }

    @Test
    fun settingsExposeExplicitFloatingAssistantControls() {
        assertChatReady()
        openSettings()

        composeRule.onNodeWithText("Floating assistant").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_start").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_stop").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsShowsMicrophoneDisclosureBeforeListeningIsEnabled() {
        assertChatReady()
        openSettings()

        composeRule.onNodeWithTag("wake_phrase_disclosure").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("wake_phrase_disclosure").assertTextContains("Android 12+", substring = true)
        composeRule.onNodeWithText("Offline wake phrase").assertIsDisplayed()
        composeRule.onNodeWithTag("wake_phrase_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Enable microphone listening").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsExposeEncryptedBackupAndRestoreControls() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithText("Backup and restore").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Backup password (at least 10 characters)")
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(
            "The backup is password-encrypted. API keys, Android permissions and plugin consent are never included."
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsExposeLocalPluginPackageImportWithoutBackupPassword() {
        assertChatReady()
        openSettings()

        composeRule.onNodeWithTag("plugin_package_import")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "Plugin packages contain metadata only. No code, credentials, Android permissions or consent are imported."
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsCanToggleDarkTheme() {
        assertChatReady()
        openSettings()
        val themeSwitch = composeRule.onNodeWithTag("dark_mode_switch")
        themeSwitch.performScrollTo()
        themeSwitch.assertIsOff()
        themeSwitch.performClick()
        composeRule.waitForIdle()
        themeSwitch.assertIsOn()
    }

    @Test
    fun settingsSwitchesBetweenSupportedLanguages() {
        assertChatReady()
        openSettings()

        // Reveal the Appearance section; language choices are grouped at the top.
        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithText("Русский").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText("Настройки приложения").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithTag("settings_section_appearance").assertIsDisplayed()
        composeRule.onNodeWithText("Язык").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithText("Тоҷикӣ").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText("Танзимоти барнома").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithTag("settings_section_appearance").assertIsDisplayed()
        composeRule.onNodeWithText("Забон").assertIsDisplayed()
    }

    @Test
    fun aboutAttributionUsesAllSupportedLanguagesAndOpensCompanyWebsite() {
        assertChatReady()
        openSettings()

        composeRule.onNodeWithTag("about_veyrost_attribution")
            .performScrollTo()
            .assertTextContains("Developed by VEYROST · veyrost.com")
            .performClick()
        assertEquals(listOf("https://veyrost.com"), companyUriHandler.openedUris)

        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithText("Русский").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText("Настройки приложения").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_veyrost_attribution")
            .performScrollTo()
            .assertTextContains("Разработчик: VEYROST · veyrost.com")

        composeRule.onNodeWithTag("settings_section_appearance").performScrollTo()
        composeRule.onNodeWithText("Тоҷикӣ").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText("Танзимоти барнома").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_veyrost_attribution")
            .performScrollTo()
            .assertTextContains("Таҳиягар: VEYROST · veyrost.com")
    }

    @Test
    fun aboutAttributionShowsRecoveryMessageWhenWebsiteCannotBeOpened() {
        assertChatReady()
        companyUriHandler.shouldFail = true
        openSettings()

        composeRule.onNodeWithTag("about_veyrost_attribution")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("about_veyrost_link_error")
            .performScrollTo()
            .assertTextContains("Couldn't open the VEYROST website. Check your browser or connection.")
    }

    @Test
    fun connectedPluginToolsAreAutomaticallyInjectedIntoModelRequests() {
        assertChatReady()
        openSettings()
        composeRule.onNodeWithTag("device_capability_device_info")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("plugin_consent_android_device_status")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("plugin_authorization_android_device_status_battery_status")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("device_capability_read_calendar")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("plugin_access_android_device_status_calendar_summary")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("new_chat_action").performClick()
        // Creating/loading a conversation is asynchronous; wait for Chat to be
        // composed before interacting with its input field.
        waitForChatScreen()
        composeRule.onNodeWithText("How can I help?").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_input").performTextInput("What device tools are available?")
        composeRule.onNodeWithTag("chat_send").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            aiProvider.lastRequest != null
        }

        val tools = aiProvider.lastRequest?.tools.orEmpty()
        assertTrue("Connected tools should be discovered without a per-turn toggle.", tools.isNotEmpty())
        assertTrue(tools.all { it.name.startsWith("plugin_") })
    }
}
