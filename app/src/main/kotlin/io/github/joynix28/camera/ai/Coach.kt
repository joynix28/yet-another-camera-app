// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ai

import io.github.joynix28.camera.core.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.util.Locale

/** What the coach says: a sentence, a mark, and a mode when another one would do better. */
data class Counsel(val text: String, val score: Int?, val mode: Mode?, val zoom: Float?)

/** Looks at the viewfinder every few seconds and says what to do, in plain words. */
class Coach(private val g: Gemini) {
    private val _said = MutableStateFlow<Counsel?>(null); val said: StateFlow<Counsel?> = _said
    private val _problem = MutableStateFlow<AiProblem?>(null); val problem: StateFlow<AiProblem?> = _problem
    private var before = ""

    suspend fun look(jpeg: ByteArray, mode: Mode, zoom: Float) {
        val lang = if (Locale.getDefault().language == "fr") "French" else "English"
        try {
            val a = g.ask(Task.LOOK, "Mode now: ${mode.name}. Zoom now: $zoom. Your last advice: \"$before\".", listOf(jpeg), PROMPT.format(lang), json = true)
            val c = parse(a.text) ?: return; before = c.text; _problem.value = null; _said.value = c
        } catch (e: AiException) { _problem.value = e.problem }
    }
    fun clear() { _said.value = null; _problem.value = null; before = "" }

    companion object {
        private val offered = Mode.entries.filter { it != Mode.PRO }
        fun parse(s: String): Counsel? = runCatching {
            val o = JSONObject(s.substring(s.indexOf('{'), s.lastIndexOf('}') + 1)); val t = o.optString("tip").trim(); if (t.isEmpty()) return null
            Counsel(t.take(160), if (o.has("score")) o.optInt("score", -1).takeIf { it in 0..10 } else null, offered.find { it.name == o.optString("mode") }, o.optDouble("zoom").takeIf { !it.isNaN() && it in .5..20.0 }?.toFloat())
        }.getOrNull()

        private val PROMPT = """
            You are a kind photography coach inside a phone camera. The user knows nothing about photography and holds the phone right now. You see the viewfinder.
            Give ONE thing to do now, the one that improves the photo the most: where to stand, how to hold or tilt the phone, what to leave out, where the light is, how to place the subject.
            At most 12 words, imperative, in %s, no jargon (no "ISO", "aperture", "rule of thirds"). If the photo is already good, say so and tell them to shoot. Do not repeat your last advice when it was followed.
            Answer in JSON only: {"tip": string, "score": integer 0-10 for the photo as framed now, "mode": one of ${offered.joinToString("|") { it.name }} only if clearly better than the mode now, else omit, "zoom": number only if zooming clearly helps, else omit}
        """.trimIndent()
    }
}
