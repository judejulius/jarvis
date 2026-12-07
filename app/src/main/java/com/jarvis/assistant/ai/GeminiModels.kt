package com.jarvis.assistant.ai

import android.os.SystemClock
import com.jarvis.assistant.ProviderConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Picks a Gemini model by itself, so adding a Gemini key is enough. The model "auto" (the default for new Gemini models)
 * is resolved from the models the key can use, and a fixed model that Google has retired (HTTP 404) is replaced the
 * same way. A model ID typed in by hand is used as it is while it works.
 */
object GeminiModels {
    const val AUTO = "auto"

    fun isAuto(model: String) = model.isBlank() || model.equals(AUTO, ignoreCase = true)

    fun isGemini(config: ProviderConfig) = config.preset.id == "gemini"

    /** Models that can't hold a conversation with tools, or are meant for something else. */
    private val NOT_FOR_CHAT = listOf(
        "tts", "image", "embedding", "embed", "live", "audio", "native", "vision", "aqa", "computer-use", "robotics",
        "learnlm", "gemma", "imagen", "veo", "exp-", "-exp", "thinking", "deep-research",
    )

    /**
     * The best general model among [ids] ("gemini-2.5-flash" or "models/gemini-2.5-flash"): stable before preview, then
     * the newest version, then Flash (quick enough for a voice assistant) before Pro before Flash-Lite. Null if none fit.
     */
    fun pick(ids: List<String>): String? = ids
        .map { it.removePrefix("models/").trim() }
        .filter { id -> id.startsWith("gemini-") && NOT_FOR_CHAT.none { it in id } }
        .distinct()
        .sortedWith(
            compareBy<String> { if ("preview" in it || "latest" in it) 1 else 0 }
                .thenByDescending { version(it) }
                .thenBy { tier(it) }
                .thenBy { it.length },
        )
        .firstOrNull()

    private fun version(id: String): Double =
        Regex("""^gemini-(\d+(?:\.\d+)?)""").find(id)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

    private fun tier(id: String): Int = when {
        "flash-lite" in id -> 2
        "flash" in id -> 0
        "pro" in id -> 1
        else -> 3
    }

    /** Resolved models per key, so the list is fetched once every few hours, not on every request. */
    private val cache = ConcurrentHashMap<String, Pair<String, Long>>()
    private const val CACHE_MS = 6 * 60 * 60_000L

    /** The speech model already picked for [apiKey], if it was picked recently. */
    fun cachedSpeech(apiKey: String): String? =
        cache["tts:" + apiKey.hashCode()]?.takeIf { SystemClock.elapsedRealtime() - it.second < CACHE_MS }?.first

    /** Forgets the speech model picked for [apiKey] (it stopped working). */
    fun forgetSpeech(apiKey: String) { cache.remove("tts:" + apiKey.hashCode()) }

    /** Forgets the model picked for [config]'s key (it stopped working), so the next [resolve] asks Google again. */
    fun forget(config: ProviderConfig) { cache.remove(config.apiKey.hashCode().toString()) }

    /** The model to use for [config]: the best one the key can use that hasn't hit its limit. Throws when there is none. */
    fun resolve(http: OkHttpClient, config: ProviderConfig): String {
        val cacheKey = config.apiKey.hashCode().toString()
        cache[cacheKey]?.let { (model, at) ->
            if (SystemClock.elapsedRealtime() - at < CACHE_MS && !isLimited(config, model)) return model
        }
        val ids = chatModels(http, config)
        val model = pick(ids.filterNot { isLimited(config, it) }) ?: pick(ids)
            ?: throw IOException("None of the Gemini models for this key can chat.")
        cache[cacheKey] = model to SystemClock.elapsedRealtime()
        return model
    }

    /** The models [config]'s key can generate content with, fetched once every few hours. */
    private fun chatModels(http: OkHttpClient, config: ProviderConfig): List<String> {
        val key = config.apiKey.hashCode().toString()
        lists[key]?.let { (ids, at) -> if (SystemClock.elapsedRealtime() - at < CACHE_MS) return ids }
        // The OpenAI-compatible address ends in /openai; the model list with each model's abilities is next to it.
        val ids = listModels(http, config.baseUrl.trimEnd('/').removeSuffix("/openai"), config.apiKey).map { it.removePrefix("models/") }
        lists[key] = ids to SystemClock.elapsedRealtime()
        return ids
    }
    private val lists = ConcurrentHashMap<String, Pair<List<String>, Long>>()

    // ---- Rate limits ----
    //
    // The free tier allows a few requests a minute and a few hundred a day, counted per model. A phone task makes one
    // request per step, so a busy day can use a model up. Another Gemini model has its own allowance, so Jarvis moves to
    // it instead of stopping.

    /** What a "429 Too Many Requests" said: whether the daily allowance is gone, and how long to wait if it said. */
    data class Limit(val perDay: Boolean, val retryAfterMs: Long?)

    fun parseLimit(body: String, retryAfterHeader: String?): Limit {
        val perDay = Regex("""per\s*day|PerDay""", RegexOption.IGNORE_CASE).containsMatchIn(body)
        val delay = Regex(""""retryDelay"\s*:\s*"(\d+(?:\.\d+)?)s"""").find(body)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: retryAfterHeader?.trim()?.toDoubleOrNull()
        return Limit(perDay, delay?.let { (it * 1000).toLong() })
    }

    private val limited = ConcurrentHashMap<String, Long>()
    private fun limitKey(config: ProviderConfig, model: String) = "${config.apiKey.hashCode()}|${model.removePrefix("models/")}"

    fun markLimited(config: ProviderConfig, model: String, forMs: Long) {
        limited[limitKey(config, model)] = SystemClock.elapsedRealtime() + forMs
    }

    fun isLimited(config: ProviderConfig, model: String): Boolean =
        (limited[limitKey(config, model)] ?: 0L) > SystemClock.elapsedRealtime()

    /** Another chat model for this key that hasn't hit its limit, or null. */
    fun alternative(http: OkHttpClient, config: ProviderConfig, current: String): String? =
        pick(chatModels(http, config).filter { it != current.removePrefix("models/") && !isLimited(config, it) })

    /** Milliseconds until the daily allowance comes back (midnight Pacific time). */
    fun untilDailyReset(nowMs: Long = System.currentTimeMillis()): Long {
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/Los_Angeles"))
        c.timeInMillis = nowMs
        c.add(java.util.Calendar.DAY_OF_YEAR, 1)
        c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0)
        return (c.timeInMillis - nowMs).coerceAtLeast(60_000L)
    }

    /** What Jarvis says when every model is out of requests. */
    fun limitMessage(limit: Limit): String =
        if (limit.perDay) "Your Gemini key has used up today's free requests on every model it can use. They come back at " +
            "midnight Pacific time. A paid Gemini key, or a second model in Jarvis, avoids this."
        else "Gemini is getting too many requests from your key right now. Give it a minute and try again."

    /**
     * The best speech model among [ids] ("gemini-2.5-flash-preview-tts"): stable before preview, the newest version, then
     * Flash (quicker to start talking) before Pro.
     */
    fun pickSpeech(ids: List<String>): String? = ids
        .map { it.removePrefix("models/").trim() }
        .filter { it.startsWith("gemini-") && "tts" in it }
        .distinct()
        .sortedWith(
            compareBy<String> { if ("preview" in it) 1 else 0 }
                .thenByDescending { version(it) }
                .thenBy { tier(it) },
        )
        .firstOrNull()

    /** The speech model for a Gemini voice whose model is "auto". [base] is the API address (…/v1beta). */
    fun resolveSpeech(http: OkHttpClient, base: String, apiKey: String): String {
        val cacheKey = "tts:" + apiKey.hashCode()
        cache[cacheKey]?.let { (model, at) -> if (SystemClock.elapsedRealtime() - at < CACHE_MS) return model }
        val model = pickSpeech(listModels(http, base.trimEnd('/'), apiKey)) ?: throw IOException("This Gemini key has no speech model.")
        cache[cacheKey] = model to SystemClock.elapsedRealtime()
        return model
    }

    /** The names of the models [apiKey] can use to generate content, from the API at [base] (…/v1beta). */
    private fun listModels(http: OkHttpClient, base: String, apiKey: String): List<String> {
        val request = Request.Builder().url("$base/models?pageSize=1000").header("x-goog-api-key", apiKey).get().build()
        return http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("Couldn't list Gemini models (HTTP ${resp.code}): ${text.take(300)}")
            val models = JSONObject(text).optJSONArray("models") ?: throw IOException("Gemini returned no models.")
            (0 until models.length()).map { models.getJSONObject(it) }.filter { m ->
                val methods = m.optJSONArray("supportedGenerationMethods")
                methods == null || (0 until methods.length()).any { methods.optString(it) == "generateContent" }
            }.map { it.optString("name") }
        }
    }
}
