// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue

data class LiveState(val on: Boolean = false, val connected: Boolean = false, val speaking: Boolean = false, val muted: Boolean = false, val heard: String = "", val said: String = "", val problem: AiProblem? = null)

/**
 * Talks with Gemini while it watches the viewfinder: one picture a second, the voice both ways, and it can work the camera
 * when it is asked to. When a key is used up in the middle, the next one takes over.
 */
class Live(private val ctx: Context, private val keys: Keys, private val g: Gemini, private val net: Net, private val scope: CoroutineScope) {
    private val _s = MutableStateFlow(LiveState()); val state: StateFlow<LiveState> = _s
    private var ws: WebSocket? = null; private var run: Job? = null; private var mic: Job? = null; private var voice: Job? = null
    private var handle: String? = null; private var handleKey = -1; private var turnOver = true
    private val out = LinkedBlockingQueue<ByteArray>()

    /** @param frame the viewfinder now. @param act does what is asked and says how it went */
    fun start(frame: suspend () -> ByteArray?, act: suspend (String, JSONObject) -> String) {
        if (_s.value.on) return; _s.value = LiveState(on = true); handle = null
        run = scope.launch(Dispatchers.IO) {
            var misses = 0
            while (isActive && _s.value.on) {
                if (keys.count.value == 0) { fail(AiProblem.NO_KEY); break }
                if (!net.open()) { fail(AiProblem.NO_NET); break }
                val (k, m) = g.rota.order(keys.count.value, g.ranked(Task.LIVE)).firstOrNull() ?: run { fail(AiProblem.QUOTA); null } ?: break
                val call = Call(k, m, act); val end = call.talk(frame) ?: Refusal.NETWORK
                if (!isActive || !_s.value.on) break
                g.rota.refused(k, m, end); misses = if (call.worked) 0 else misses + 1
                if (misses > 8) { fail(when (end) { Refusal.QUOTA -> AiProblem.QUOTA; Refusal.KEY -> AiProblem.BAD_KEYS; Refusal.NETWORK -> AiProblem.NO_NET; else -> AiProblem.FAILED }); break }
                delay(400L * misses)
            }
        }
    }
    fun stop() { _s.update { it.copy(on = false, connected = false) }; ws?.close(1000, null); ws = null; run?.cancel(); quiet() }
    fun mute(m: Boolean) = _s.update { it.copy(muted = m) }
    private fun fail(p: AiProblem) { quiet(); _s.value = LiveState(problem = p) }
    private fun quiet() { mic?.cancel(); mic = null; voice?.cancel(); voice = null; out.clear() }

    private inner class Call(val key: Int, val model: String, val act: suspend (String, JSONObject) -> String) : WebSocketListener() {
        @Volatile var end: Refusal? = null; @Volatile var over = false; @Volatile var ready = false; @Volatile var worked = false

        suspend fun talk(frame: suspend () -> ByteArray?): Refusal? {
            val k = keys.get(key) ?: return Refusal.KEY
            val s = g.http.newWebSocket(Request.Builder().url("wss://${Gemini.HOST}/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent").header("x-goog-api-key", k).build(), this); ws = s
            try {
                val from = System.currentTimeMillis(); while (!ready && !over) { delay(50); if (System.currentTimeMillis() - from > 12_000) return Refusal.NETWORK }
                while (!over && _s.value.on) { frame()?.let { s.send(JSONObject().put("realtimeInput", JSONObject().put("video", blob("image/jpeg", it))).toString()) }; delay(if (net.way() == Way.PAID) 2000 else 1000) }
            } finally { quiet(); s.close(1000, null) }
            if (worked && end == null) { g.rota.fine(key, model); return Refusal.NETWORK }
            return end
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            val fr = Locale.getDefault().language == "fr"
            val setup = JSONObject().put("model", "models/$model").put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")).put("mediaResolution", "MEDIA_RESOLUTION_MEDIUM"))
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", PROMPT.format(if (fr) "French" else "English")))))
                .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", TOOLS))).put("inputAudioTranscription", JSONObject()).put("outputAudioTranscription", JSONObject())
                .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject())).put("sessionResumption", JSONObject().apply { if (handleKey == key) handle?.let { put("handle", it) } })
            webSocket.send(JSONObject().put("setup", setup).toString())
        }
        override fun onMessage(webSocket: WebSocket, text: String) = read(webSocket, text)
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = read(webSocket, bytes.utf8())
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { if (end == null && code != 1000) end = reason(reason); over = true; webSocket.close(1000, null) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { if (end == null) end = response?.let { Rota.read(it.code, runCatching { it.body?.string() }.getOrNull() ?: "") } ?: Refusal.NETWORK; over = true }
        private fun reason(r: String) = when { r.contains("quota", true) || r.contains("exhausted", true) || r.contains("billing", true) -> Refusal.QUOTA; r.contains("key", true) -> Refusal.KEY; r.contains("not found", true) || r.contains("not supported", true) || r.contains("model", true) -> Refusal.MODEL; r.contains("unavailable", true) || r.contains("overload", true) -> Refusal.CROWDED; else -> Refusal.MODEL }

        private fun read(s: WebSocket, text: String) {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            if (o.has("setupComplete")) { ready = true; worked = true; _s.update { it.copy(connected = true, problem = null) }; mic = listen(s); voice = speak() }
            o.optJSONObject("sessionResumptionUpdate")?.let { if (it.optBoolean("resumable")) { handle = it.optString("newHandle").ifEmpty { null }; handleKey = key } }
            if (o.has("goAway")) over = true // connected again at once, where it was
            o.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { a -> scope.launch { val r = JSONArray(); for (i in 0 until a.length()) { val f = a.getJSONObject(i); val said = runCatching { act(f.getString("name"), f.optJSONObject("args") ?: JSONObject()) }.getOrElse { "failed: ${it.message}" }; r.put(JSONObject().put("id", f.optString("id")).put("name", f.getString("name")).put("response", JSONObject().put("result", said))) }; s.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", r)).toString()) } }
            val c = o.optJSONObject("serverContent") ?: return
            if (c.optBoolean("interrupted")) { out.clear(); out.add(ByteArray(0)) }
            c.optJSONObject("inputTranscription")?.optString("text")?.let { t -> if (t.isNotEmpty()) _s.update { it.copy(heard = (it.heard + t).takeLast(200)) } }
            c.optJSONObject("outputTranscription")?.optString("text")?.let { t -> if (t.isNotEmpty()) { val new = turnOver; turnOver = false; _s.update { it.copy(said = if (new) t else (it.said + t).takeLast(400), heard = "") } } }
            c.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { p -> for (i in 0 until p.length()) p.getJSONObject(i).optJSONObject("inlineData")?.let { d -> if (d.optString("mimeType").startsWith("audio")) out.add(Base64.decode(d.getString("data"), Base64.DEFAULT)) } }
            if (c.optBoolean("turnComplete")) turnOver = true
        }

        @SuppressLint("MissingPermission")
        private fun listen(s: WebSocket) = scope.launch(Dispatchers.IO) {
            val n = 3200; val r = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(n * 2, AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))) }.getOrNull() ?: return@launch
            val echo = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(r.audioSessionId)?.apply { enabled = true } else null
            try { r.startRecording(); val b = ByteArray(n); while (isActive && !over) { val k = r.read(b, 0, n); if (k > 0 && !_s.value.muted) s.send(JSONObject().put("realtimeInput", JSONObject().put("audio", blob("audio/pcm;rate=16000", b.copyOf(k)))).toString()) } } catch (_: IllegalStateException) { } finally { echo?.release(); runCatching { r.stop() }; r.release() }
        }

        private fun speak() = scope.launch(Dispatchers.IO) {
            val min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val t = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(maxOf(min, 9600)).build()
            val am = ctx.getSystemService(AudioManager::class.java); val focus = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).build(); am.requestAudioFocus(focus)
            try { t.play(); while (isActive && !over) { val b = out.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS); if (b == null) { if (_s.value.speaking) _s.update { it.copy(speaking = false) }; continue }; if (b.isEmpty()) { t.pause(); t.flush(); t.play() } else { if (!_s.value.speaking) _s.update { it.copy(speaking = true) }; t.write(b, 0, b.size) } } } finally { runCatching { t.stop() }; t.release(); am.abandonAudioFocusRequest(focus) }
        }
    }

    companion object {
        private fun blob(mime: String, b: ByteArray) = JSONObject().put("data", Gemini.b64(b)).put("mimeType", mime)
        private fun tool(name: String, what: String, vararg p: Triple<String, String, String>) = JSONObject().put("name", name).put("description", what).apply { if (p.isNotEmpty()) put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply { p.forEach { put(it.first, JSONObject().put("type", it.second).put("description", it.third)) } }).put("required", JSONArray(p.map { it.first }))) }
        private val TOOLS = JSONArray().put(tool("take_photo", "Takes the photo now, or starts and stops filming in a film mode.")).put(tool("set_mode", "Changes the camera mode.", Triple("mode", "STRING", io.github.joynix28.camera.core.Mode.entries.joinToString("|") { it.name })))
            .put(tool("set_zoom", "Changes the zoom. 1 is normal, 0.6 wide, 3 close.", Triple("zoom", "NUMBER", "0.5 to 20"))).put(tool("set_brightness", "Makes the picture lighter or darker.", Triple("steps", "NUMBER", "-3 to 3, 0 is normal"))).put(tool("set_flash", "Flash or lamp.", Triple("flash", "STRING", "OFF|AUTO|ON|TORCH"))).put(tool("switch_camera", "Front camera or back camera.")).put(tool("set_timer", "Delay before the photo.", Triple("seconds", "INTEGER", "0, 3 or 10")))
        private const val PROMPT = "You are the voice of a phone camera, helping somebody who knows nothing about photography. You see the viewfinder, about one picture a second. Speak %s, warmly and very briefly: one or two short sentences, no jargon. Say what to change to get a better photo, answer questions about what is seen, read or translate text when asked. Work the camera with the tools when the user asks for it, and only take a photo when they ask. Do not describe the scene unasked, and stay silent when nobody speaks to you."
    }
}
