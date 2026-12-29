// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The last things the camera did, kept on the phone and only sent if the user shares the check-up. Nothing about the photos. */
internal object Journal {
    private val lines = ArrayDeque<String>(); private var file: File? = null; private val clock = SimpleDateFormat("dd HH:mm:ss.SSS", Locale.US)
    fun open(dir: File) = synchronized(lines) { val f = File(dir, "journal.txt"); file = f; runCatching { if (f.exists()) f.readLines().takeLast(MOST / 2).forEach(lines::addLast) }; lines.addLast("---- start") }
    fun note(s: String, e: Throwable? = null) { val t = s + (e?.let { ": $it" } ?: ""); Log.i("Journal", t); synchronized(lines) { lines.addLast("${clock.format(Date())} $t"); while (lines.size > MOST) lines.removeFirst(); if (e != null || t.startsWith("!")) save() } }
    fun save() = synchronized(lines) { runCatching { file?.writeText(lines.joinToString("\n")) }; Unit }
    fun text(): String = synchronized(lines) { lines.joinToString("\n") }
    private const val MOST = 240
}
