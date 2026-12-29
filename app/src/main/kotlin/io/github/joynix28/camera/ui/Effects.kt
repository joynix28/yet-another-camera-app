// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.core.Adjust
import io.github.joynix28.camera.core.Aperture
import io.github.joynix28.camera.core.Bokeh
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Looks
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Setting
import io.github.joynix28.camera.core.Shelf
import io.github.joynix28.camera.core.Style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Every mode where a picture can be painted. */
internal fun canStyle(m: Mode) = m.kind != Kind.SPHERE && m != Mode.SCAN && m != Mode.SLOW && m != Mode.DUO
private fun blurs(m: Mode) = m == Mode.PORTRAIT || m == Mode.CINEMA

/** Always in sight, on the picture: it says which style is on. */
@Composable
internal fun EffectsButton(deck: Deck, mode: Mode, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val st by deck.style(mode).flow.collectAsStateWithLifecycle(); val f by deck.stop(mode).flow.collectAsStateWithLifecycle(); val name = stringResource(R.string.effects)
    Row(modifier.padding(10.dp).height(32.dp).springy(.05f).clip(CircleShape).background(if (open) Ink.sun else Color(0x80000000)).tap(name, onClick = onClick).semantics { contentDescription = name }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = if (open) Ink.black else if (st != Style.NATURAL) Ink.sun else Ink.white; Glyph(R.drawable.ic_palette, 16.dp, c); Spacer(Modifier.width(7.dp)); Say(stringResource(st.title) + if (blurs(mode) && f < 16f) "  ${Aperture.words(f)}" else "", size = 12, color = c, weight = FontWeight.SemiBold, lines = 1)
    }
}

private enum class Tab(val title: Int, val icon: Int) { STYLE(R.string.s_style, R.drawable.ic_palette), FACE(R.string.fx_face, R.drawable.ic_face), BLUR(R.string.fx_aperture, R.drawable.ic_aperture), LIGHT(R.string.fx_light, R.drawable.ic_sun) }

/** Styles, face, aperture, light. What is moved shows at once in the viewfinder above. */
@Composable
internal fun Effects(deck: Deck, mode: Mode, close: () -> Unit) {
    val tabs = Tab.entries.filter { it != Tab.BLUR || blurs(mode) }; var tab by remember { mutableStateOf(if (mode == Mode.PORTRAIT) Tab.BLUR else Tab.STYLE) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xF2101114)).tap {}.navigationBarsPadding().padding(top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            for (t in tabs) { val on = t == tab; Row(Modifier.height(38.dp).springy(.05f).clip(CircleShape).background(if (on) Ink.raised else Color.Transparent).tap(stringResource(t.title)) { tab = t }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(t.icon, 17.dp, if (on) Ink.sun else Ink.soft); Spacer(Modifier.width(6.dp)); Say(stringResource(t.title), size = 13, color = if (on) Ink.white else Ink.soft, weight = FontWeight.SemiBold, lines = 1) } }
            Spacer(Modifier.weight(1f)); RoundButton(R.drawable.ic_check, stringResource(R.string.close), size = 38.dp, tint = Ink.black, back = Ink.sun, turns = false, onClick = close)
        }
        Box(Modifier.fillMaxWidth().height(208.dp)) { when (tab) { Tab.STYLE -> Styles(deck, mode); Tab.FACE -> Face(deck); Tab.BLUR -> Blur(deck, mode); Tab.LIGHT -> Light(deck) } }
    }
}

@Composable
private fun Styles(deck: Deck, mode: Mode) {
    val set = deck.style(mode); val now by set.flow.collectAsStateWithLifecycle(); var shelf by remember { mutableStateOf(now.shelf) }; val view = LocalView.current
    // The scene itself, once in each style: a name says little, a picture says it all.
    val base by produceState<Bitmap?>(null) { value = deck.engine.sample() }
    val all by produceState<Map<Style, ImageBitmap>>(emptyMap(), base) { val b = base; if (b != null) value = withContext(Dispatchers.Default) { val w = b.width; val h = b.height; val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }; val c = FloatArray(3)
        Style.entries.associateWith { s -> val o = IntArray(px.size) { i -> val p = px[i]; c[0] = (p shr 16 and 255) / 255f; c[1] = (p shr 8 and 255) / 255f; c[2] = (p and 255) / 255f; if (s != Style.NATURAL) Looks.paint(c, s.grade, 1f, Adjust()); (0xFF shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt() }; Bitmap.createBitmap(o, w, h, Bitmap.Config.ARGB_8888).asImageBitmap() } } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(18.dp)) { for ((s, t) in listOf(Shelf.COLOUR to R.string.fx_colour, Shelf.CINEMA to R.string.fx_cinema, Shelf.MONO to R.string.fx_mono)) Say(stringResource(t), Modifier.tap(stringResource(t)) { shelf = s }.padding(vertical = 4.dp), 14, if (s == shelf) Ink.sun else Ink.soft, FontWeight.SemiBold) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { for (s in Style.entries.filter { it == Style.NATURAL || it.shelf == shelf }) { val on = s == now; val n = stringResource(s.title)
            Column(Modifier.width(72.dp).springy(.05f).tap(n) { set.value = s; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp, 86.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised).then(if (on) Modifier.border(2.5.dp, Ink.sun, RoundedCornerShape(16.dp)) else Modifier)) { all[s]?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                Spacer(Modifier.height(5.dp)); Say(n, size = 11, color = if (on) Ink.sun else Ink.soft, weight = FontWeight.SemiBold, lines = 1, style = TextStyle(textAlign = TextAlign.Center)) } } }
        if (now != Style.NATURAL) Dial(R.string.fx_strength, deck.settings.strength, 0f..1f)
    }
}

@Composable
private fun Face(deck: Deck) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { val s = deck.settings
    Say(stringResource(R.string.fx_face_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint); Dial(R.string.fx_smooth, s.smooth2, 0f..1f); Dial(R.string.fx_glow, s.glow, 0f..1f); Dial(R.string.fx_even, s.even, 0f..1f) }

@Composable
private fun Blur(deck: Deck, mode: Mode) {
    val set = deck.stop(mode); val f by set.flow.collectAsStateWithLifecycle(); val b by deck.settings.bokeh.flow.collectAsStateWithLifecycle(); val bars by deck.settings.cineBars.flow.collectAsStateWithLifecycle(); val l = Aperture.stops; val i = l.indices.minBy { kotlin.math.abs(l[it] - f) }; val view = LocalView.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Say(if (f >= 16f) stringResource(R.string.fx_all_sharp) else Aperture.words(f), size = 26, color = Ink.sun, weight = FontWeight.Bold)
        Slide(1f - i / (l.size - 1f)) { v -> val n = l[((1 - v) * (l.size - 1)).roundToInt()]; if (n != set.value) { set.value = n; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for ((x, t) in listOf(Bokeh.ROUND to R.string.bk_round, Bokeh.HEXAGON to R.string.bk_hexagon, Bokeh.CINEMA to R.string.bk_cinema)) Chip(stringResource(t), x == b) { deck.settings.bokeh.value = x }; if (mode == Mode.CINEMA) Chip("2.39:1", bars) { deck.settings.cineBars.value = !bars } }
        Say(stringResource(R.string.fx_aperture_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint, style = TextStyle(textAlign = TextAlign.Center))
    }
}

@Composable
private fun Light(deck: Deck) { val s = deck.settings; val ev by deck.ev.collectAsStateWithLifecycle(); val c = deck.lens()
    Column(Modifier.verticalScrollable()) {
        if (c != null && c.evs.upper > c.evs.lower) Dial(stringResource(R.string.fx_exposure), "%+.1f".format(deck.evStops()), (ev - c.evs.lower).toFloat() / (c.evs.upper - c.evs.lower)) { deck.ev((c.evs.lower + it * (c.evs.upper - c.evs.lower)).roundToInt()) }
        Dial(R.string.fx_shadows, s.shadows, -1f..1f); Dial(R.string.fx_lights, s.lights, -1f..1f); Dial(R.string.s_contrast, s.punch, -1f..1f); Dial(R.string.fx_saturation, s.colour, -1f..1f); Dial(R.string.fx_warmth, s.warm, -1f..1f)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.Center) { Chip(stringResource(R.string.reset), false) { deck.release(); for (x in listOf(s.shadows, s.lights, s.punch, s.colour, s.warm)) x.value = 0f } }
    } }

/** A name, a slider, a number. The middle, or zero, is easy to find again. */
@Composable
private fun Dial(title: Int, s: Setting<Float>, r: ClosedFloatingPointRange<Float>) { val v by s.flow.collectAsStateWithLifecycle(); val span = r.endInclusive - r.start; Dial(stringResource(title), (if (r.start < 0 && v > 0) "+" else "") + "${(v * 100).roundToInt()}", (v - r.start) / span) { x -> val n = r.start + x * span; s.value = if (kotlin.math.abs(n) < .04f) 0f else (n * 100).roundToInt() / 100f } }
@Composable
private fun Dial(title: String, number: String, v: Float, set: (Float) -> Unit) = Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) { Say(title, Modifier.width(96.dp), 13, Ink.soft, FontWeight.Medium, 1); Slide(v, Modifier.weight(1f), set); Say(number, Modifier.width(40.dp), 13, Ink.white, FontWeight.SemiBold, 1, TextStyle(textAlign = TextAlign.End)) }

internal val Style.title: Int get() = when (this) { Style.NATURAL -> R.string.y_natural; Style.VIBRANT -> R.string.y_vibrant; Style.VIVID -> R.string.y_vivid; Style.CLASSIC -> R.string.y_classic; Style.SOFT -> R.string.y_soft; Style.WARM -> R.string.y_warm; Style.COOL -> R.string.y_cool; Style.GOLD -> R.string.y_gold; Style.FILM -> R.string.y_film; Style.RETRO -> R.string.y_retro
    Style.CINE -> R.string.y_cine; Style.CINE_DARK -> R.string.y_cine_dark; Style.CINE_DREAM -> R.string.y_cine_dream; Style.CINE_NEON -> R.string.y_cine_neon; Style.CINE_CODE -> R.string.y_cine_code; Style.CINE_DESERT -> R.string.y_cine_desert; Style.BLACK_WHITE -> R.string.y_bw; Style.MONO_HARD -> R.string.y_mono_hard; Style.MONO_SOFT -> R.string.y_mono_soft; Style.SEPIA -> R.string.y_sepia }
