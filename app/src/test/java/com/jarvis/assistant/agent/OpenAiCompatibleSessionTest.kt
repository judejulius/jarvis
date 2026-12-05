package com.jarvis.assistant.agent

import com.jarvis.assistant.PROVIDERS
import com.jarvis.assistant.ProviderConfig
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenAiCompatibleSessionTest {
    @Test
    fun connectionTestLimitsOutputToSixteenTokens() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"choices":[{"message":{"content":"OK"},"finish_reason":"stop"}]}"""),
            )
            val config = ProviderConfig(
                preset = PROVIDERS.last(),
                baseUrl = server.url("/v1").toString().trimEnd('/'),
                apiKey = "",
                model = "local-model",
                effort = "",
                runtimeClient = OkHttpClient(),
            )

            assertEquals("OK", Llm.test(config))
            val request = server.takeRequest()
            assertEquals(16, JSONObject(request.body.readUtf8()).getInt("max_tokens"))
        }
    }
}
