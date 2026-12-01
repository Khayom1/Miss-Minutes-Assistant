package com.khayom1.missminutes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.khayom1.missminutes.ai.AndroidAiRuntimeConfigStore
import com.khayom1.missminutes.ai.AndroidDeepSeekApiKeyStore
import com.khayom1.missminutes.ai.AndroidLocalModelManager
import com.khayom1.missminutes.ai.AndroidSpeechInputProvider
import com.khayom1.missminutes.ai.AndroidTtsProvider
import com.khayom1.missminutes.ai.ConfigurableAiProvider
import com.khayom1.missminutes.ai.LiteRtLocalAiProvider
import com.khayom1.missminutes.ai.LlamaCppLocalAiProvider
import com.khayom1.missminutes.ai.LocalModelAiProviderRouter
import com.khayom1.missminutes.ai.OkHttpAiHttpTransport
import com.khayom1.missminutes.ai.SpeechInputProvider
import com.khayom1.missminutes.ai.TtsProvider
import com.khayom1.missminutes.memory.AndroidKeystoreConversationCipher
import com.khayom1.missminutes.memory.LocalConversationStore
import com.khayom1.missminutes.ui.MissMinutesApp
import com.khayom1.missminutes.update.UpdateScheduler

class MainActivity : ComponentActivity() {
    private var ttsProvider: TtsProvider? = null
    private var speechInputProvider: SpeechInputProvider? = null
    private var conversationStore: LocalConversationStore? = null
    private var localAiProvider: LocalModelAiProviderRouter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UpdateScheduler.schedule(applicationContext)

        val transport = OkHttpAiHttpTransport()
        val apiKeyStore = AndroidDeepSeekApiKeyStore(applicationContext)
        val runtimeConfigStore = AndroidAiRuntimeConfigStore(applicationContext)
        val localModelManager = AndroidLocalModelManager(applicationContext)
        val onDeviceProvider = LiteRtLocalAiProvider(
            context = applicationContext,
            modelSource = { localModelManager.activeModel() },
            configSource = { runtimeConfigStore.load() },
            modelSuitabilitySource = { file ->
                runtimeConfigStore.load().allowRiskyLocalModels ||
                    localModelManager.hasEnoughAvailableMemoryNow(file)
            }
        )
        val ggufProvider = LlamaCppLocalAiProvider(
            context = applicationContext,
            modelSource = { localModelManager.activeModel() },
            modelSuitabilitySource = { file ->
                runtimeConfigStore.load().allowRiskyLocalModels ||
                    localModelManager.hasEnoughAvailableMemoryNow(file)
            }
        )
        val localProvider = LocalModelAiProviderRouter(
            modelSource = { localModelManager.activeModel() },
            liteRtProvider = onDeviceProvider,
            ggufProvider = ggufProvider
        )
        localAiProvider = localProvider
        val aiProvider = ConfigurableAiProvider(
            configSource = { runtimeConfigStore.load() },
            apiKeySource = { apiKeyStore.load(runtimeConfigStore.load().providerName) },
            transport = transport,
            localProvider = localProvider
        )
        val offlineTts = AndroidTtsProvider(applicationContext)
        val speechInput = AndroidSpeechInputProvider(applicationContext)
        val localConversationStore = LocalConversationStore(
            context = applicationContext,
            cipher = AndroidKeystoreConversationCipher()
        )

        ttsProvider = offlineTts
        speechInputProvider = speechInput
        conversationStore = localConversationStore

        setContent {
            MissMinutesApp(
                aiProvider = aiProvider,
                apiKeyStore = apiKeyStore,
                ttsProvider = offlineTts,
                speechInputProvider = speechInput,
                conversationStore = localConversationStore
            )
        }
    }

    override fun onDestroy() {
        // Let ComponentActivity dispatch ON_DESTROY and dispose the Compose
        // composition before closing resources still used by its coroutines.
        super.onDestroy()
        ttsProvider?.close()
        ttsProvider = null
        speechInputProvider?.close()
        speechInputProvider = null
        conversationStore?.close()
        conversationStore = null
        localAiProvider?.close()
        localAiProvider = null
    }
}
