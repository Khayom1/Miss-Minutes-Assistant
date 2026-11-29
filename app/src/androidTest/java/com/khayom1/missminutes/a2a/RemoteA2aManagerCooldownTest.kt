package com.khayom1.missminutes.a2a

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class RemoteA2aManagerCooldownTest {
    @Test
    fun repeatedFailedDiscoveryIsSuppressedDuringCooldown() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aAgentStore(context)
        assertTrue(store.add("Research", "https://agent.example/a2a"))
        val requests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(503)
                .message("Unavailable")
                .body("unavailable".toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()
        val manager = RemoteA2aManager(context, store, RemoteA2aClient(http))

        try {
            val first = manager.discover()
            assertEquals("Retry delayed", first.agents.single().status)
            assertEquals(1, requests.get())

            val second = manager.discover()
            assertEquals("Retry delayed", second.agents.single().status)
            assertEquals("Failed discovery must not be repeated inside the cooldown.", 1, requests.get())
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun disablingAndReEnablingAgentClearsItsFailureCooldown() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("remote_a2a_agents", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val store = AndroidA2aAgentStore(context)
        assertTrue(store.add("Research", "https://agent.example/a2a"))
        val agentId = store.load().single().id
        val requests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val count = requests.incrementAndGet()
            val response = if (count == 1) {
                "unavailable".toResponseBody("text/plain".toMediaType())
            } else {
                """{"name":"Research","url":"https://agent.example/a2a"}"""
                    .toResponseBody("application/json".toMediaType())
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (count == 1) 503 else 200)
                .message(if (count == 1) "Unavailable" else "OK")
                .body(response)
                .build()
        }.build()
        val manager = RemoteA2aManager(context, store, RemoteA2aClient(http))

        try {
            assertEquals("Retry delayed", manager.discover().agents.single().status)
            assertTrue(manager.setAgentEnabled(agentId, false))
            assertTrue(manager.setAgentEnabled(agentId, true))

            val recovered = manager.discover()
            assertEquals("Connected", recovered.agents.single().status)
            assertEquals(2, requests.get())
        } finally {
            preferences.edit().clear().commit()
        }
    }
}
