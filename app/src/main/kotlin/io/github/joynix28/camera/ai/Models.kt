// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ai

/** One model as Google lists it. */
data class Model(val id: String, val methods: Set<String>)
enum class Task { LOOK, THINK, LIVE, IMAGE }

/**
 * Google renames and retires its models every few months: none is written in stone here. The list is asked with the
 * user's own key, and the newest of the right family is taken. Pure.
 */
object Models {
    /** In case the list cannot be read. */
    val fallback = mapOf(
        Task.LOOK to listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.6-flash"),
        Task.THINK to listOf("gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite"),
        Task.LIVE to listOf("gemini-live-1", "gemini-4-live", "gemini-3.8-live", "gemini-3.1-flash-live-preview"),
        Task.IMAGE to listOf("gemini-nano-banana-2.1", "gemini-3.1-flash-image", "gemini-3.1-flash-lite-image"),
    )
    private val number = Regex("(\\d+(?:\\.\\d+)?)")
    private val elsewhere = listOf("tts", "embedding", "transcribe", "translate", "robotics", "computer-use", "deep-research", "audio-preview")

    fun fits(m: Model, t: Task): Boolean {
        val id = m.id; if (!id.startsWith("gemini")) return false
        val image = "image" in id || "banana" in id; val live = "bidiGenerateContent" in m.methods || "-live" in id
        return when (t) {
            Task.LIVE -> live && !image && listOf("translate", "transcribe", "duplex", "robotics", "thinking").none { it in id }
            Task.IMAGE -> image && !live
            else -> !image && !live && "flash" in id && elsewhere.none { it in id } && ("generateContent" in m.methods || m.methods.isEmpty())
        }
    }

    /** The best first. A model chosen by the user comes before all. */
    fun rank(all: List<Model>, t: Task, chosen: String = ""): List<String> {
        val here = all.filter { fits(it, t) }.map { it.id }.distinct()
        val sorted = here.sortedWith(compareByDescending<String> { family(it, t) }.thenByDescending { version(it) }.thenBy { "preview" in it || "exp" in it }.thenBy { it.length })
        return (listOf(chosen).filter { it.isNotBlank() } + sorted.ifEmpty { fallback.getValue(t) }).distinct().take(6)
    }

    private fun family(id: String, t: Task): Int = when (t) {
        Task.LOOK -> if ("lite" in id) 1 else 0                       // asked every few seconds: quick and light
        Task.THINK -> if ("lite" in id) 0 else 1
        Task.LIVE -> if (id.startsWith("gemini-live")) 1 else 0
        Task.IMAGE -> when { "pro" in id -> 0; "lite" in id -> 1; "banana" in id -> 3; else -> 2 } // the dearest only when it is chosen
    }
    private fun version(id: String): Double = number.find(id)?.value?.toDoubleOrNull()?.takeIf { it < 100 } ?: 0.0
}
