// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import io.github.joynix28.camera.core.Border
import io.github.joynix28.camera.core.Cube
import io.github.joynix28.camera.core.Dress
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Looks
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Setting
import io.github.joynix28.camera.core.Shelf
import io.github.joynix28.camera.core.Skin
import io.github.joynix28.camera.core.Style
import io.github.joynix28.camera.core.Trick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Every mode where a picture can be painted. */
internal fun canStyle(m: Mode) = m != Mode.SCAN
/** Two pictures at once, or many joined into one: their colours can be chosen, not the rest. */
private fun coloursOnly(m: Mode) = m.kind == Kind.SPHERE || m == Mode.DUO
private fun blurs(m: Mode) = m == Mode.PORTRAIT || m == Mode.CINEMA

/** Always in sight, on the picture: it says which style is on. */
@Composable
internal fun EffectsButton(deck: Deck, mode: Mode, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val st by deck.style(mode).flow.collectAsStateWithLifecycle(); val f by deck.stop(mode).flow.collectAsStateWithLifecycle(); val name = stringResource(R.string.effects)
    Row(modifier.padding(10.dp).height(32.dp).springy(.05f).clip(CircleShape).background(if (open) Ink.sun else Color(0x80000000)).tap(name, onClick = onClick).semantics { contentDescription = name }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = if (open) Ink.black else if (st != Style.NATURAL) Ink.sun else Ink.white; Glyph(R.drawable.ic_palette, 16.dp, c); Spacer(Modifier.width(7.dp)); Say(stringResource(st.title) + if (blurs(mode) && f < 16f) "  ${Aperture.words(f)}" else "", size = 12, color = c, weight = FontWeight.SemiBold, lines = 1)
    }
}

internal enum class Tab(val title: Int, val icon: Int) { STYLE(R.string.s_style, R.drawable.ic_palette), FACE(R.string.fx_face, R.drawable.ic_face), FUN(R.string.fx_fun, R.drawable.ic_wand), BLUR(R.string.fx_aperture, R.drawable.ic_aperture), LIGHT(R.string.fx_light, R.drawable.ic_sun), FRAME(R.string.fx_frame, R.drawable.ic_photo), MINE(R.string.fx_mine, R.drawable.ic_star) }

/** Styles, face, aperture, light. What is moved shows at once in the viewfinder above. */
@Composable
internal fun Effects(deck: Deck, mode: Mode, close: () -> Unit) {
    val d = remember(mode) { deck.settings.dress(mode) }; val base by produceState<Bitmap?>(null) { value = (if (mode == Mode.DUO) deck.duo.sample() else deck.engine.sample()) ?: deck.grab()?.let { Bitmap.createScaledBitmap(it, 96, 128, true) }; deck.trying(true) }; androidx.compose.runtime.DisposableEffect(Unit) { onDispose { deck.trying(false) } }
    val tabs = Tab.entries.filter { if (coloursOnly(mode)) it == Tab.STYLE || it == Tab.LIGHT || it == Tab.MINE else (it != Tab.BLUR || blurs(mode)) && (it != Tab.FRAME || !mode.films) }; var tab by remember { mutableStateOf(if (mode == Mode.PORTRAIT) Tab.BLUR else Tab.STYLE) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF101114)).tap {}.navigationBarsPadding().padding(top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Tabs(tabs, tab, Modifier.weight(1f)) { tab = it }; Snap(deck, mode); RoundButton(R.drawable.ic_check, stringResource(R.string.close), size = 38.dp, tint = Ink.black, back = Ink.sun, turns = false, onClick = close) }
        if (mode == Mode.SLOW) Say(stringResource(R.string.fx_slow), Modifier.padding(horizontal = 20.dp), 12, Ink.soft)
        Box(Modifier.fillMaxWidth().height(208.dp)) { Wardrobe(deck, d, tab, base, mode) }
    }
}

/** The shutter lies under the panel: a small one stays within reach, to keep an effect as soon as it looks right. */
@Composable
private fun Snap(deck: Deck, mode: Mode) { val view = LocalView.current
    androidx.compose.foundation.Canvas(Modifier.size(38.dp).springy(.08f).tap(stringResource(if (mode.films) R.string.film else R.string.shoot)) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); deck.shutter() }) { val t = 2.5.dp.toPx(); drawCircle(Ink.white, size.minDimension / 2 - t / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(t)); drawCircle(if (mode.films) Ink.red else Ink.white, size.minDimension / 2 - 5.dp.toPx()) }
}

/** Every family of effects in sight, each with its name. */
@Composable
internal fun Tabs(tabs: List<Tab>, tab: Tab, modifier: Modifier, pick: (Tab) -> Unit) = Row(modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) { for (t in tabs) { val on = t == tab; val n = stringResource(t.title)
    Column(Modifier.follow(on).height(46.dp).widthIn(min = 42.dp).springy(.05f).clip(RoundedCornerShape(15.dp)).background(if (on) Ink.raised else Color.Transparent).tap(n) { pick(t) }.padding(horizontal = 5.dp), Arrangement.Center, Alignment.CenterHorizontally) { Glyph(t.icon, 19.dp, if (on) Ink.sun else Ink.soft); Spacer(Modifier.height(3.dp)); Say(n, size = 11, color = if (on) Ink.white else Ink.soft, weight = FontWeight.SemiBold, lines = 1) } } }

/** One drawer of choices. @param mode null for a picture that was already taken */
@Composable
internal fun Wardrobe(deck: Deck, d: Dress, tab: Tab, base: Bitmap?, mode: Mode?) = when (tab) { Tab.STYLE -> Styles(deck, d, base); Tab.FACE -> Face(d); Tab.FUN -> Fun(d); Tab.BLUR -> Blur(deck, d, mode); Tab.LIGHT -> Light(deck, d, mode); Tab.FRAME -> Frames(deck, d); Tab.MINE -> Mine(deck, d, mode) }

@Composable
private fun Styles(deck: Deck, d: Dress, base: Bitmap?) {
    val set = d.style; val now by set.flow.collectAsStateWithLifecycle(); var shelf by remember { mutableStateOf(now.shelf) }; val view = LocalView.current
    // The scene itself, once in each style: a name says little, a picture says it all.
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val wrong = stringResource(R.string.lut_wrong); var mine by remember { mutableStateOf(deck.own) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { if (deck.bring(u, set)) mine = deck.own else android.widget.Toast.makeText(ctx, wrong, android.widget.Toast.LENGTH_LONG).show() } }
    val all by produceState<Map<Style, ImageBitmap>>(emptyMap(), base, mine) { val b = base; if (b != null) value = withContext(Dispatchers.Default) { val w = b.width; val h = b.height; val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }; val c = FloatArray(3)
        Style.entries.associateWith { s -> val o = IntArray(px.size) { i -> val p = px[i]; c[0] = (p shr 16 and 255) / 255f; c[1] = (p shr 8 and 255) / 255f; c[2] = (p and 255) / 255f; val t = mine; if (s == Style.OWN && t != null) Cube.at(t, c[0], c[1], c[2]).copyInto(c) else if (s != Style.NATURAL) Looks.paint(c, s.grade, 1f, Adjust()); (0xFF shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt() }; Bitmap.createBitmap(o, w, h, Bitmap.Config.ARGB_8888).asImageBitmap() } } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), Arrangement.spacedBy(18.dp)) { for ((s, t) in listOf(Shelf.COLOUR to R.string.fx_colour, Shelf.FILM to R.string.fx_films, Shelf.CINEMA to R.string.fx_cinema, Shelf.MOOD to R.string.fx_mood, Shelf.MONO to R.string.fx_mono)) Say(stringResource(t), Modifier.follow(s == shelf).tap(stringResource(t)) { shelf = s }.padding(vertical = 4.dp), 14, if (s == shelf) Ink.sun else Ink.soft, FontWeight.SemiBold) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { for (s in Style.entries.filter { (it == Style.NATURAL || it.shelf == shelf) && (it != Style.OWN || mine != null) }) { val on = s == now; val n = stringResource(s.title)
            Column(Modifier.follow(on).width(72.dp).springy(.05f).tap(n) { set.value = s; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp, 86.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised).then(if (on) Modifier.border(2.5.dp, Ink.sun, RoundedCornerShape(16.dp)) else Modifier)) { all[s]?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                Spacer(Modifier.height(5.dp)); Say(n, size = 11, color = if (on) Ink.sun else Ink.soft, weight = FontWeight.SemiBold, lines = 1, style = TextStyle(textAlign = TextAlign.Center)) } }
            if (shelf == Shelf.COLOUR) { val n = stringResource(R.string.lut_add); Column(Modifier.width(72.dp).springy(.05f).tap(n) { ask.launch(arrayOf("*/*")) }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(72.dp, 86.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised), Alignment.Center) { Glyph(R.drawable.ic_plus, 24.dp, Ink.soft) }; Spacer(Modifier.height(5.dp)); Say(n, size = 11, color = Ink.soft, weight = FontWeight.SemiBold, lines = 1) } } }
        if (now != Style.NATURAL) Dial(R.string.fx_strength, d.strength, 0f..1f)
    }
}

@Composable
private fun Face(s: Dress) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { val a by s.smooth.flow.collectAsStateWithLifecycle(); val b by s.glow.flow.collectAsStateWithLifecycle(); val c by s.even.flow.collectAsStateWithLifecycle()
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for ((x, t) in listOf(Skin.NONE to R.string.off, Skin.NATURAL to R.string.sk_natural, Skin.LUMINOUS to R.string.sk_luminous, Skin.DEWY to R.string.sk_dewy, Skin.MATTE to R.string.sk_matte)) Chip(stringResource(t), a == x.smooth && b == x.glow && c == x.even) { s.smooth.value = x.smooth; s.glow.value = x.glow; s.even.value = x.even } }
    Dial(R.string.fx_smooth, s.smooth, 0f..1f); Dial(R.string.fx_glow, s.glow, 0f..1f); Dial(R.string.fx_even, s.even, 0f..1f); Say(stringResource(R.string.fx_face_text), Modifier.padding(horizontal = 20.dp), 11, Ink.faint, lines = 1) }

@Composable
private fun Fun(d: Dress) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { val now by d.trick.flow.collectAsStateWithLifecycle()
    for (l in Trick.entries.chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for (x in l) { val on = x == now; val n = stringResource(x.title); Box(Modifier.weight(1f).height(56.dp).springy(.05f).clip(RoundedCornerShape(16.dp)).background(if (on) Ink.sun else Ink.raised).tap(n) { d.trick.value = x }, Alignment.Center) { Say(n, size = 12, color = if (on) Ink.black else Ink.white, weight = FontWeight.SemiBold, lines = 1) } } }
    Say(stringResource(R.string.fx_fun_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint) }
internal val Trick.title: Int get() = when (this) { Trick.NONE -> R.string.off; Trick.MIRROR -> R.string.tr_mirror; Trick.FOUR -> R.string.tr_four; Trick.KALEIDO -> R.string.tr_kaleido; Trick.FISHEYE -> R.string.tr_fisheye; Trick.MOSAIC -> R.string.tr_mosaic; Trick.GLITCH -> R.string.tr_glitch; Trick.SKETCH -> R.string.tr_sketch }

@Composable
private fun Blur(deck: Deck, d: Dress, mode: Mode?) {
    val set = d.stop; val f by set.flow.collectAsStateWithLifecycle(); val b by d.bokeh.flow.collectAsStateWithLifecycle(); val bars by deck.settings.cineBars.flow.collectAsStateWithLifecycle(); val l = Aperture.stops; val i = l.indices.minBy { kotlin.math.abs(l[it] - f) }; val view = LocalView.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Say(if (f >= 16f) stringResource(R.string.fx_all_sharp) else Aperture.words(f), size = 26, color = Ink.sun, weight = FontWeight.Bold)
        Slide(1f - i / (l.size - 1f)) { v -> val n = l[((1 - v) * (l.size - 1)).roundToInt()]; if (n != set.value) { set.value = n; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for ((x, t) in listOf(Bokeh.ROUND to R.string.bk_round, Bokeh.HEXAGON to R.string.bk_hexagon, Bokeh.CINEMA to R.string.bk_cinema, Bokeh.SWIRL to R.string.bk_swirl)) Chip(stringResource(t), x == b) { d.bokeh.value = x }; if (mode == Mode.CINEMA) Chip("2.39:1", bars) { deck.settings.cineBars.value = !bars } }
        Say(stringResource(R.string.fx_aperture_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint, style = TextStyle(textAlign = TextAlign.Center))
    }
}

/** What goes around the photo, and what it says. */
@Composable
private fun Frames(deck: Deck, d: Dress) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { val now by d.border.flow.collectAsStateWithLifecycle(); val name by deck.settings.signature.flow.collectAsStateWithLifecycle()
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for ((x, t) in listOf(Border.NONE to R.string.off, Border.CAPTION to R.string.fr_caption, Border.INSTANT to R.string.fr_instant, Border.WHITE to R.string.fr_white, Border.DATE to R.string.fr_date)) Chip(stringResource(t), x == now, Modifier.follow(x == now)) { d.border.value = x } }
    if (now == Border.CAPTION) androidx.compose.material3.OutlinedTextField(name, { deck.settings.signature.value = it.take(32) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Say(io.github.joynix28.camera.save.Borders.phone, color = Ink.faint) }, label = { Say(stringResource(R.string.fr_name), size = 13, color = Ink.soft) }, singleLine = true, shape = RoundedCornerShape(18.dp))
    Say(stringResource(R.string.fr_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint) }

/** Looks the user made: the style, the light, the face, the aperture, the finish and the quality, all at once. */
@Composable
private fun Mine(deck: Deck, d: Dress, mode: Mode?) { val s = deck.settings; val all by s.saved.flow.collectAsStateWithLifecycle(); val looks = remember(all) { s.looks() }; var name by remember { mutableStateOf("") }; var drop by remember { mutableStateOf(false) }; val style = stringResource(d.style.value.title); val view = LocalView.current
    Column(Modifier.verticalScrollable().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        if (mode != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.OutlinedTextField(name, { name = it.take(24) }, Modifier.weight(1f), placeholder = { Say(style, color = Ink.faint) }, singleLine = true, shape = RoundedCornerShape(18.dp))
            Chip(stringResource(R.string.fx_keep), true, icon = R.drawable.ic_plus) { val base = name.trim().ifEmpty { style }; var n = base; var i = 2; if (name.isBlank()) while (looks.any { it.first == n }) n = "$base ${i++}"; s.keep(n); name = ""; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
        if (looks.isEmpty()) Say(stringResource(R.string.fx_mine_text), size = 13, color = Ink.soft)
        else { for (l in looks.chunked(3)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for ((n, o) in l) Box(Modifier.weight(1f).height(48.dp).springy(.05f).clip(RoundedCornerShape(16.dp)).background(if (drop) Color(0xFF4A1F1D) else Ink.raised).tap(n) { if (drop) s.forget(n) else if (mode != null) s.wear(o) else d.wear(o); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }.padding(horizontal = 8.dp), Alignment.Center) { Say(n, size = 13, weight = FontWeight.SemiBold, lines = 1) }; repeat(3 - l.size) { Spacer(Modifier.weight(1f)) } }
            Chip(stringResource(if (drop) R.string.fx_drop_on else R.string.delete), drop, icon = R.drawable.ic_trash) { drop = !drop } }
    } }

@Composable
private fun Light(deck: Deck, s: Dress, mode: Mode?) { val ev by deck.ev.collectAsStateWithLifecycle(); val c = deck.lens()
    Column(Modifier.verticalScrollable()) {
        if (mode != null && mode != Mode.DUO && c != null && c.evs.upper > c.evs.lower) Dial(stringResource(R.string.fx_exposure), "%+.1f".format(deck.evStops()), (ev - c.evs.lower).toFloat() / (c.evs.upper - c.evs.lower), -c.evs.lower.toFloat() / (c.evs.upper - c.evs.lower)) { deck.ev((c.evs.lower + it * (c.evs.upper - c.evs.lower)).roundToInt()) }
        Dial(R.string.fx_shadows, s.shadows, -1f..1f); Dial(R.string.fx_lights, s.lights, -1f..1f); Dial(R.string.s_contrast, s.punch, -1f..1f); Dial(R.string.fx_saturation, s.colour, -1f..1f); Dial(R.string.fx_warmth, s.warm, -1f..1f)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.Center) { Chip(stringResource(R.string.reset), false) { if (mode != null) deck.release(); for (x in listOf(s.shadows, s.lights, s.punch, s.colour, s.warm)) x.value = 0f } }
    } }

/** A name, a slider, a number. The middle, or zero, is easy to find again. */
@Composable
private fun Dial(title: Int, s: Setting<Float>, r: ClosedFloatingPointRange<Float>) { val v by s.flow.collectAsStateWithLifecycle(); val span = r.endInclusive - r.start; Dial(stringResource(title), (if (r.start < 0 && v > 0) "+" else "") + "${(v * 100).roundToInt()}", (v - r.start) / span, (-r.start / span).coerceIn(0f, 1f)) { x -> val n = r.start + x * span; s.value = if (kotlin.math.abs(n) < .06f) 0f else (n * 100).roundToInt() / 100f } }
@Composable
private fun Dial(title: String, number: String, v: Float, from: Float, set: (Float) -> Unit) = Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) { Say(title, Modifier.width(96.dp), 13, Ink.soft, FontWeight.Medium, 1); Slide(v, Modifier.weight(1f), from, set); Say(number, Modifier.width(40.dp), 13, Ink.white, FontWeight.SemiBold, 1, TextStyle(textAlign = TextAlign.End)) }

internal val Style.title: Int get() = when (this) { Style.NATURAL -> R.string.y_natural; Style.VIBRANT -> R.string.y_vibrant; Style.VIVID -> R.string.y_vivid; Style.CLASSIC -> R.string.y_classic; Style.SOFT -> R.string.y_soft; Style.WARM -> R.string.y_warm; Style.COOL -> R.string.y_cool; Style.GOLD -> R.string.y_gold; Style.OWN -> R.string.y_own; Style.FILM -> R.string.y_film; Style.FILM_SUN -> R.string.y_film_sun; Style.FILM_SKIN -> R.string.y_film_skin; Style.FILM_SLIDE -> R.string.y_film_slide; Style.FILM_CHROME -> R.string.y_film_chrome; Style.FILM_GREEN -> R.string.y_film_green; Style.FILM_INSTANT -> R.string.y_film_instant; Style.FILM_LOMO -> R.string.y_film_lomo; Style.FILM_EXPIRED -> R.string.y_film_expired; Style.RETRO -> R.string.y_retro; Style.CINE -> R.string.y_cine; Style.CINE_DARK -> R.string.y_cine_dark; Style.CINE_DREAM -> R.string.y_cine_dream; Style.CINE_NEON -> R.string.y_cine_neon; Style.CINE_CODE -> R.string.y_cine_code; Style.CINE_DESERT -> R.string.y_cine_desert; Style.DREAMY -> R.string.y_dreamy; Style.FRESH -> R.string.y_fresh; Style.FOOD -> R.string.y_food; Style.SUNSET -> R.string.y_sunset; Style.BLUE_HOUR -> R.string.y_blue_hour; Style.AUTUMN -> R.string.y_autumn; Style.FOREST -> R.string.y_forest; Style.NORDIC -> R.string.y_nordic; Style.MILK_TEA -> R.string.y_milk_tea; Style.PEACH -> R.string.y_peach; Style.CANDY -> R.string.y_candy; Style.STREET -> R.string.y_street; Style.TOKYO -> R.string.y_tokyo; Style.BLACK_WHITE -> R.string.y_bw; Style.MONO_HARD -> R.string.y_mono_hard; Style.MONO_SOFT -> R.string.y_mono_soft; Style.SEPIA -> R.string.y_sepia; Style.MONO_BLUE -> R.string.y_mono_blue }
