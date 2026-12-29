// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.save

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import io.github.joynix28.camera.core.Border
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** What goes around a finished photo. Drawn head up. */
internal object Borders {
    /** The name the phone is sold under, when its maker says it; never the one its owner gave it. */
    val phone: String by lazy { (runCatching { Runtime.getRuntime().exec(arrayOf("getprop", "ro.product.marketname")).inputStream.bufferedReader().readLine()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: Build.MODEL.let { m -> val b = Build.MANUFACTURER.replaceFirstChar(Char::uppercase); if (m.startsWith(b, true)) m else "$b $m" }).take(32) }

    fun numbers(f: Facts): String = listOfNotNull(if (f.mm > 0) "${f.mm} mm" else null, if (f.aperture > 0) "f/" + "%.1f".format(Locale.US, f.aperture).removeSuffix(".0") else null, if (f.exposure > 0) speed(f.exposure) else null, if (f.iso > 0) "ISO ${f.iso}" else null).joinToString("   ")
    fun speed(ns: Long): String { val s = ns / 1e9; return if (s >= .3) "%.1f s".format(Locale.US, s) else "1/${(1 / s).roundToInt()} s" }

    /** A new picture; the one given is let go when it is no longer needed. */
    fun draw(b: Bitmap, kind: Border, f: Facts, name: String): Bitmap {
        if (kind == Border.NONE) return b; val s = minOf(b.width, b.height); val day = Date(f.time)
        if (kind == Border.DATE) { val o = if (b.isMutable) b else b.copy(Bitmap.Config.ARGB_8888, true).also { b.recycle() }; val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = s * .042f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textAlign = Paint.Align.RIGHT; letterSpacing = .06f }
            val t = SimpleDateFormat("''yy  M  d", Locale.US).format(day); val x = o.width - s * .055f; val y = o.height - s * .06f; val c = Canvas(o); p.color = Color.argb(150, 255, 60, 0); p.setShadowLayer(s * .012f, 0f, 0f, Color.argb(220, 255, 70, 0)); c.drawText(t, x, y, p); p.clearShadowLayer(); p.color = Color.rgb(255, 168, 84); c.drawText(t, x, y, p); return o }
        val side = when (kind) { Border.INSTANT -> (s * .055f).toInt(); Border.WHITE -> (s * .04f).toInt(); else -> 0 }; val foot = when (kind) { Border.INSTANT -> (s * .2f).toInt(); Border.WHITE -> side; else -> (s * .118f).toInt() }
        val o = Bitmap.createBitmap(b.width + side * 2, b.height + side + foot, Bitmap.Config.ARGB_8888); val c = Canvas(o); c.drawColor(if (kind == Border.INSTANT) Color.rgb(250, 248, 243) else Color.WHITE); c.drawBitmap(b, side.toFloat(), side.toFloat(), null); val low = side + b.height.toFloat(); b.recycle()
        if (kind != Border.CAPTION) return o
        val m = s * .045f; val mid = low + foot / 2f; val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(24, 24, 26); textSize = foot * .27f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }; val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(132, 132, 138); textSize = foot * .19f; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
        val date = SimpleDateFormat("yyyy.MM.dd  HH:mm", Locale.US).format(day); val n = numbers(f); val right = maxOf(bold.measureText(n) * .86f, thin.measureText(date)); val room = o.width - m * 3 - right
        // The name gives way when the photo is narrow.
        val t = Paint(bold); while (t.measureText(name) > room && t.textSize > foot * .14f) t.textSize *= .95f; c.drawText(name, m, mid - (t.ascent() + t.descent()) / 2, t)
        bold.textSize *= .86f; bold.textAlign = Paint.Align.RIGHT; thin.textAlign = Paint.Align.RIGHT; val x = o.width - m; if (n.isEmpty()) c.drawText(date, x, mid - (thin.ascent() + thin.descent()) / 2, thin) else { c.drawText(n, x, mid - foot * .05f, bold); c.drawText(date, x, mid + foot * .22f, thin) }
        return o
    }
}
