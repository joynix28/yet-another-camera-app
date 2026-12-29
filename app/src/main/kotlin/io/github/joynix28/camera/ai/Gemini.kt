// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ai

import android.util.Base64
import io.github.joynix28.camera.core.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class AiProblem { NO_KEY, NO_NET, BAD_KEYS, QUOTA, PAID, REFUSED, FAILED }
class AiException(val problem: AiProblem, detail: String = "") : Exception(detail)
class Answer(val text: String, val image: ByteArray?, val mime: String)

/** Google AI Studio's service, spoken to directly. Tries every key and every fitting model before it gives up. */
class Gemini(private val keys: Keys, private val settings: Settings, private val net: Net) {
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    val rota = Rota(System::currentTimeMillis)
    private val _models = MutableStateFlow<List<Model>>(emptyList()); val models: StateFlow<List<Model>> = _models
    private var asked = 0L

    fun chosen(t: Task) = when (t) { Task.LIVE -> settings.modelLive.value; Task.IMAGE -> settings.modelImage.value; else -> settings.modelText.value }
    suspend fun ranked(t: Task): List<String> { if (_models.value.isEmpty() && System.currentTimeMillis() - asked > 60_000) runCatching { list() }; return Models.rank(_models.value, t, chosen(t)) }

    /** The models this key may use. Also a way to try a key: nothing is counted for it. */
    suspend fun list(key: Int? = null): Int = withContext(Dispatchers.IO) {
        ready(); asked = System.currentTimeMillis(); var last = 0; val out = LinkedHashMap<String, Model>()
        for (k in key?.let(::listOf) ?: (0 until keys.count.value).toList()) {
            var page = ""; do {
                val (code, body) = call(Request.Builder().url("$BASE/models?pageSize=1000" + if (page.isEmpty()) "" else "&pageToken=$page").header("x-goog-api-key", keys.get(k) ?: ""))
                last = code; if (code != 200) { rota.refused(k, "", Rota.read(code, body), Rota.wait(body)); break }
                val o = JSONObject(body); val a = o.optJSONArray("models") ?: JSONArray(); for (i in 0 until a.length()) { val m = a.getJSONObject(i); val id = m.getString("name").removePrefix("models/"); val s = m.optJSONArray("supportedGenerationMethods"); out[id] = Model(id, s?.let { (0 until it.length()).map(it::getString).toSet() }.orEmpty()) }
                page = o.optString("nextPageToken")
            } while (page.isNotEmpty())
            if (last == 200) break
        }
        if (out.isNotEmpty()) _models.value = out.values.toList(); last
    }

    private fun ready() { if (keys.count.value == 0) throw AiException(AiProblem.NO_KEY); if (!net.open()) throw AiException(AiProblem.NO_NET) }

    /** @param jpegs pictures, upright */
    suspend fun ask(task: Task, text: String, jpegs: List<ByteArray>, system: String? = null, json: Boolean = false): Answer {
        val parts = JSONArray(); jpegs.forEach { parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", b64(it)))) }; parts.put(JSONObject().put("text", text))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts))); system?.let { body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", it)))) }
        val conf = JSONObject(); if (json) conf.put("responseMimeType", "application/json"); if (task == Task.IMAGE) conf.put("responseModalities", JSONArray(listOf("TEXT", "IMAGE"))); if (conf.length() > 0) body.put("generationConfig", conf)
        // The newer way in, for image models that no longer answer to the older one.
        val other = if (task != Task.IMAGE) null else { m: String -> JSONObject().put("model", m).put("input", JSONArray().put(JSONObject().put("type", "text").put("text", text)).also { a -> jpegs.forEach { a.put(JSONObject().put("type", "image").put("mime_type", "image/jpeg").put("data", b64(it))) } }) }
        return turnBy(task) { key, model ->
            var (code, out) = call(Request.Builder().url("$BASE/models/$model:generateContent").header("x-goog-api-key", key).post(body.toString().toRequestBody(JSON)))
            if (other != null && (code == 404 || code == 400 && !out.contains("API_KEY"))) call(Request.Builder().url("$BASE/interactions").header("x-goog-api-key", key).post(other(model).toString().toRequestBody(JSON))).let { if (it.first == 200) { code = 200; out = it.second } }
            code to out
        }.let { Replies.read(it) }.also { if (task == Task.IMAGE && it.image == null) throw AiException(AiProblem.REFUSED, it.text) }
    }

    private suspend fun turnBy(task: Task, go: (String, String) -> Pair<Int, String>): String = withContext(Dispatchers.IO) {
        ready(); val models = ranked(task); var seen: Refusal? = null; var detail = ""; var free = false
        for ((k, m) in rota.order(keys.count.value, models).take(12)) {
            ensureActive(); val key = keys.get(k) ?: continue
            val (code, body) = try { go(key, m) } catch (e: IOException) { throw AiException(AiProblem.NO_NET, e.message ?: "") }
            if (code == 200) { rota.fine(k, m); return@withContext body }
            val r = Rota.read(code, body); seen = r; detail = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault("HTTP $code").take(300)
            if (body.contains("free_tier") && body.contains("limit: 0")) free = true
            rota.refused(k, m, r, Rota.wait(body)); if (r == Refusal.REQUEST) break
        }
        throw AiException(when { free && task == Task.IMAGE -> AiProblem.PAID; seen == Refusal.QUOTA -> if (task == Task.IMAGE) AiProblem.PAID else AiProblem.QUOTA; seen == Refusal.KEY -> AiProblem.BAD_KEYS; else -> AiProblem.FAILED }, detail)
    }

    private fun call(b: Request.Builder): Pair<Int, String> = http.newCall(b.build()).execute().use { it.code to (it.body?.string() ?: "") }

    companion object {
        const val HOST = "generativelanguage.googleapis.com"; private const val BASE = "https://$HOST/v1beta"; private val JSON = "application/json".toMediaType()
        fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    }
}

/** Reads what comes back, whichever of Google's two services wrote it. */
object Replies {
    fun read(body: String): Answer {
        val text = StringBuilder(); var img: String? = null; var mime = "image/png"
        fun walk(x: Any?) { when (x) {
            is JSONObject -> {
                if (x.optBoolean("thought")) return
                val d = x.optJSONObject("inlineData") ?: x.optJSONObject("inline_data"); if (d != null && d.optString("mimeType", d.optString("mime_type")).startsWith("image")) { img = d.getString("data"); mime = d.optString("mimeType", d.optString("mime_type")) }
                else if (x.optString("type") == "image" && x.has("data")) { img = x.getString("data"); mime = x.optString("mime_type", mime) }
                else { (x.opt("text") as? String)?.let(text::append); for (k in x.keys()) if (k !in setOf("text", "usageMetadata", "usage", "input", "system_instruction")) walk(x.opt(k)) }
            }
            is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
        } }
        walk(JSONObject(body)); return Answer(text.toString().trim(), img?.let { Base64.decode(it, Base64.DEFAULT) }, mime)
    }
}
