package com.jarvis.assistant.agent

import com.jarvis.assistant.PROVIDERS
import com.jarvis.assistant.ProviderConfig
import com.jarvis.assistant.ai.GeminiModels
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

/** A fake Gemini API that refuses some models with "429 Too Many Requests", as the free tier does. */
@RunWith(RobolectricTestRunner::class)
class RateLimitTest {
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private var refuse: (model: String, attempt: Int) -> MockResponse? = { _, _ -> null }

    private val perDay = """[{"error":{"code":429,"message":"You exceeded your current quota","status":"RESOURCE_EXHAUSTED",
        "details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]}]}}]"""
    private fun perMinute(seconds: Int) = """[{"error":{"code":429,"status":"RESOURCE_EXHAUSTED","details":[
        {"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier"}]},
        {"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"${seconds}s"}]}}]"""

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return MockResponse().setBody(
                    """{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/gemini-2.5-flash-lite","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent"]}]}""")
                val model = JSONObject(request.body.readUtf8()).getString("model")
                asked += model
                refuse(model, asked.count { it == model })?.let { return it }
                return MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"Hello from $model"},"finish_reason":"stop"}]}""")
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun session(key: String, model: String = "auto"): OpenAiCompatibleSession {
        val config = ProviderConfig(PROVIDERS.first { it.id == "gemini" }, server.url("/v1beta/openai").toString().trimEnd('/'), key, model, "")
        return OpenAiCompatibleSession(config, "You are Jarvis.", emptyList())
    }

    @Test
    fun aModelOutOfDailyRequestsIsSwappedForAnotherInsteadOfFailing() {
        refuse = { model, _ -> if (model == "gemini-2.5-flash") MockResponse().setResponseCode(429).setBody(perDay) else null }
        val statuses = mutableListOf<String>()
        val s = session("key-daily").apply { onStatus { statuses += it } }
        val reply = s.send("hi", emptyList()).text
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), asked.toList())
        assertEquals("Hello from gemini-2.5-pro", reply)
        assertTrue(statuses.toString(), statuses.any { "switching" in it })
        // The next request starts on the model that still has requests left, without asking the used-up one again.
        asked.clear()
        session("key-daily").send("hi again", emptyList())
        assertEquals(listOf("gemini-2.5-pro"), asked.toList())
    }

    @Test
    fun aModelPickedByHandThatRunsOutAlsoFallsBack() {
        refuse = { model, _ -> if (model == "gemini-2.5-flash") MockResponse().setResponseCode(429).setBody(perDay) else null }
        assertEquals("Hello from gemini-2.5-pro", session("key-pinned", "gemini-2.5-flash").send("hi", emptyList()).text)
    }

    @Test
    fun whenEveryModelIsOutJarvisSaysSoPlainly() {
        refuse = { _, _ -> MockResponse().setResponseCode(429).setBody(perDay) }
        try {
            session("key-all-out").send("hi", emptyList())
            fail("expected a rate limit")
        } catch (e: RateLimited) {
            assertTrue(e.message, e.message!!.contains("today's free requests"))
        }
    }

    @Test
    fun aShortPerMinuteLimitIsWaitedOut() {
        // Every model is busy for a second the first time it is asked; the second attempt works.
        refuse = { _, attempt -> if (attempt == 1) MockResponse().setResponseCode(429).setBody(perMinute(1)) else null }
        val reply = session("key-minute").send("hi", emptyList()).text
        assertTrue(reply, reply.startsWith("Hello from"))
    }

    @Test
    fun limitsAreReadFromGeminisReply() {
        assertTrue(GeminiModels.parseLimit(perDay, null).perDay)
        val minute = GeminiModels.parseLimit(perMinute(17), null)
        assertEquals(false, minute.perDay)
        assertEquals(17_000L, minute.retryAfterMs)
        assertEquals(5_000L, GeminiModels.parseLimit("{}", "5").retryAfterMs)
        val untilReset = GeminiModels.untilDailyReset()
        assertTrue(untilReset in 60_000L..(25 * 3600_000L))
    }
}
