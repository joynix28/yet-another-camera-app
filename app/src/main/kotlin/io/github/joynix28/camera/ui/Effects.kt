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
import io.github.joynix28.camera.core.Back
import io.github.joynix28.camera.core.Bokeh
import io.github.joynix28.camera.core.Border
import io.github.joynix28.camera.core.Cube
import io.github.joynix28.camera.core.Dress
import io.github.joynix28.camera.core.Glam
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Looks
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Setting
import io.github.joynix28.camera.core.Shelf
import io.github.joynix28.camera.core.Skin
import io.github.joynix28.camera.core.Style
import io.github.joynix28.camera.core.Toy
import io.github.joynix28.camera.core.Trick
import io.github.joynix28.camera.core.Worn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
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
    val st by deck.style(mode).flow.collectAsStateWithLifecycle(); val f by deck.stop(mode).flow.collectAsStateWithLifecycle(); val name = stringResource(R.string.effects); val g by deck.settings.visage.glam.flow.collectAsStateWithLifecycle(); val w by deck.settings.visage.worn.flow.collectAsStateWithLifecycle(); val bk by deck.settings.back.flow.collectAsStateWithLifecycle(); val tr by deck.settings.trick.flow.collectAsStateWithLifecycle()
    Row(modifier.padding(10.dp).height(32.dp).springy(.05f).clip(CircleShape).background(if (open) Ink.sun else Color(0x80000000)).tap(name, onClick = onClick).semantics { contentDescription = name }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = if (open) Ink.black else if (st != Style.NATURAL || !coloursOnly(mode) && (g != Glam.NONE || w != Worn.NONE || bk != Back.NONE || tr != Trick.NONE)) Ink.sun else Ink.white; Glyph(R.drawable.ic_palette, 16.dp, c); Spacer(Modifier.width(7.dp)); Say(stringResource(st.title) + if (blurs(mode) && f < 16f) "  ${Aperture.words(f)}" else "", size = 12, color = c, weight = FontWeight.SemiBold, lines = 1)
    }
}

internal enum class Tab(val title: Int, val icon: Int) { STYLE(R.string.s_style, R.drawable.ic_palette), FACE(R.string.fx_face, R.drawable.ic_face), BEHIND(R.string.fx_back, R.drawable.ic_behind), FUN(R.string.fx_fun, R.drawable.ic_wand), BLUR(R.string.fx_aperture, R.drawable.ic_aperture), LIGHT(R.string.fx_light, R.drawable.ic_sun), FRAME(R.string.fx_frame, R.drawable.ic_photo), MINE(R.string.fx_mine, R.drawable.ic_star) }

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
internal fun Wardrobe(deck: Deck, d: Dress, tab: Tab, base: Bitmap?, mode: Mode?, /** The same, large enough to find a face in. */ whole: Bitmap? = null) = when (tab) { Tab.STYLE -> Styles(deck, d, base); Tab.FACE -> Visages(deck, d, mode, whole); Tab.BEHIND -> Behind(deck, d, mode, whole); Tab.FUN -> Fun(deck, d, mode, whole); Tab.BLUR -> Blur(deck, d, mode); Tab.LIGHT -> Light(deck, d, mode); Tab.FRAME -> Frames(deck, d); Tab.MINE -> Mine(deck, d, mode) }

@Composable
private fun Styles(deck: Deck, d: Dress, base: Bitmap?) {
    val set = d.style; val now by set.flow.collectAsStateWithLifecycle(); var shelf by remember { mutableStateOf(now.shelf) }; val view = LocalView.current
    // The scene itself, once in each style: a name says little, a picture says it all.
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val wrong = stringResource(R.string.lut_wrong); var mine by remember { mutableStateOf(deck.own) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { if (deck.bring(u, set)) mine = deck.own else android.widget.Toast.makeText(ctx, wrong, android.widget.Toast.LENGTH_LONG).show() } }
    val all by produceState<Map<Style, ImageBitmap>>(emptyMap(), base, mine) { val b = base; if (b != null) value = withContext(Dispatchers.Default) { val w = b.width; val h = b.height; val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }; val c = FloatArray(3)
        Style.entries.associateWith { s -> val o = IntArray(px.size) { i -> val p = px[i]; c[0] = (p shr 16 and 255) / 255f; c[1] = (p shr 8 and 255) / 255f; c[2] = (p and 255) / 255f; val t = mine; if (s == Style.OWN && t != null) Cube.at(t, c[0], c[1], c[2]).copyInto(c) else if (s != Style.NATURAL) Looks.paint(c, s.grade, 1f, Adjust()); (0xFF shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt() }; Bitmap.createBitmap(o, w, h, Bitmap.Config.ARGB_8888).asImageBitmap() } } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Shelves(listOf(Shelf.COLOUR to R.string.fx_colour, Shelf.FILM to R.string.fx_films, Shelf.CINEMA to R.string.fx_cinema, Shelf.MOOD to R.string.fx_mood, Shelf.MONO to R.string.fx_mono), shelf) { shelf = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { for (s in Style.entries.filter { (it == Style.NATURAL || it.shelf == shelf) && (it != Style.OWN || mine != null) }) { val on = s == now; val n = stringResource(s.title)
            Column(Modifier.follow(on).width(72.dp).springy(.05f).tap(n) { set.value = s; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp, 86.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised).then(if (on) Modifier.border(2.5.dp, Ink.sun, RoundedCornerShape(16.dp)) else Modifier)) { all[s]?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                Spacer(Modifier.height(5.dp)); Say(n, size = 11, color = if (on) Ink.sun else Ink.soft, weight = FontWeight.SemiBold, lines = 1, style = TextStyle(textAlign = TextAlign.Center)) } }
            if (shelf == Shelf.COLOUR) { val n = stringResource(R.string.lut_add); Column(Modifier.width(72.dp).springy(.05f).tap(n) { ask.launch(arrayOf("*/*")) }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(72.dp, 86.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised), Alignment.Center) { Glyph(R.drawable.ic_plus, 24.dp, Ink.soft) }; Spacer(Modifier.height(5.dp)); Say(n, size = 11, color = Ink.soft, weight = FontWeight.SemiBold, lines = 1) } } }
        if (now != Style.NATURAL) Dial(R.string.fx_strength, d.strength, 0f..1f)
    }
}

/** A drawer has shelves: their names, one after the other. */
@Composable
private fun <T> Shelves(all: List<Pair<T, Int>>, now: T, pick: (T) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), Arrangement.spacedBy(18.dp)) { for ((s, t) in all) { val n = stringResource(t); Say(n, Modifier.follow(s == now).tap(n) { pick(s) }.padding(vertical = 4.dp), 14, if (s == now) Ink.sun else Ink.soft, FontWeight.SemiBold) } }

private enum class Part(val title: Int) { SKIN(R.string.fc_skin), MAKEUP(R.string.fc_makeup), WORN(R.string.fc_worn), LOOK(R.string.fc_look), SHAPE(R.string.fc_shape) }
@Composable
private fun Visages(deck: Deck, d: Dress, mode: Mode?, whole: Bitmap?) { var part by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Part.SKIN) }; val v = d.visage
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Shelves(Part.entries.map { it to it.title }, part) { part = it }
        Column(Modifier.verticalScrollable(), Arrangement.spacedBy(4.dp)) { when (part) {
            Part.SKIN -> Skins(d)
            Part.MAKEUP -> Makeup(deck, v, mode, whole)
            Part.WORN -> Wearing(deck, v, mode)
            Part.LOOK -> { val i by v.iris.flow.collectAsStateWithLifecycle(); Discs(Glam.irises, i) { v.iris.value = it }; Dial(R.string.fc_bright, v.bright, 0f..1f); Dial(R.string.fc_teeth, v.teeth, 0f..1f); Dial(R.string.fc_smile, v.smile, 0f..1f) }
            Part.SHAPE -> { Dial(R.string.fc_slim, v.slim, -1f..1f); Dial(R.string.fc_chin, v.chin, -1f..1f); Dial(R.string.fc_eyes, v.eyes, -1f..1f); Dial(R.string.fc_nose, v.nose, -1f..1f); Dial(R.string.fc_lips, v.lips, -1f..1f); Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.Center) { Chip(stringResource(R.string.reset), false) { for (x in listOf(v.slim, v.chin, v.eyes, v.nose, v.lips)) x.value = 0f } } } } } } }

/** Colours to choose from. The first one is none of them. */
@Composable
private fun Discs(all: List<Int>, now: Int, pick: (Int) -> Unit) { val view = LocalView.current; val none = stringResource(R.string.fc_as_is)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp), Arrangement.spacedBy(9.dp)) { for (i in 0..all.size) { val on = i == now; val c = if (i == 0) Ink.raised else Color(0xFF000000.toInt() or all[i - 1])
        Box(Modifier.follow(on).size(32.dp).springy(.08f).then(if (on) Modifier.border(2.5.dp, Ink.sun, CircleShape) else Modifier).padding(if (on) 4.dp else 1.dp).clip(CircleShape).background(c).tap(if (i == 0) none else "$i") { pick(i); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, Alignment.Center) { if (i == 0) Glyph(R.drawable.ic_close, 14.dp, Ink.soft) } } } }

/** A picture to choose by, and its name. */
@Composable
private fun Card(name: String, on: Boolean, pick: () -> Unit, wide: Int = 64, tall: Int = 64, inside: @Composable () -> Unit) { val view = LocalView.current
    Column(Modifier.follow(on).width(wide.dp).springy(.05f).tap(name) { pick(); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(wide.dp, tall.dp).clip(RoundedCornerShape(16.dp)).background(Ink.raised).then(if (on) Modifier.border(2.5.dp, Ink.sun, RoundedCornerShape(16.dp)) else Modifier), Alignment.Center) { inside() }
        Spacer(Modifier.height(4.dp)); Say(name, size = 11, color = if (on) Ink.sun else Ink.soft, weight = FontWeight.SemiBold, lines = 1, style = TextStyle(textAlign = TextAlign.Center)) } }

/** Each look on the very face that is in front of the lens, as soon as there is one. */
@Composable
private fun Makeup(deck: Deck, v: io.github.joynix28.camera.core.Visage, mode: Mode?, whole: Bitmap?) {
    val now by v.glam.flow.collectAsStateWithLifecycle(); val stick by v.stick.flow.collectAsStateWithLifecycle()
    val tried by produceState<List<ImageBitmap>?>(null, whole) { while (value == null) { val b = whole ?: if (mode == null) null else deck.engine.sample(540, 720); value = if (b == null) null else withContext(Dispatchers.Default) { runCatching { deck.engine.people.tries(b, Glam.entries.map { it.kit }) }.getOrNull()?.map { it.asImageBitmap() } }; if (value == null) { if (mode == null && whole != null) break; kotlinx.coroutines.delay(1200) } } }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp)) { for (g in Glam.entries) Card(stringResource(g.title), g == now, { v.glam.value = g }) { val p = tried?.getOrNull(g.ordinal)
        if (p != null) androidx.compose.foundation.Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else if (g == Glam.NONE) Glyph(R.drawable.ic_face, 26.dp, Ink.soft)
        else Column(Modifier.size(40.dp), Arrangement.spacedBy(3.dp)) { for (c in listOf(g.kit.lid.takeIf { g.kit.lidK > 0 } ?: g.kit.blush, g.kit.lips)) Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(Color(c.r, c.g, c.b))) } } }
    Discs(Glam.sticks, stick) { v.stick.value = it }; Dial(R.string.fx_strength, v.glamK, 0f..1f)
}

@Composable
private fun Wearing(deck: Deck, v: io.github.joynix28.camera.core.Visage, mode: Mode?) { val now by v.worn.flow.collectAsStateWithLifecycle(); val here by produceState(true, now) { var n = 0; while (mode != null) { kotlinx.coroutines.delay(500); n = if (now == Worn.NONE || deck.engine.faces > 0) 0 else n + 1; value = n < 6 } }
    val small by produceState<Map<Worn, ImageBitmap>>(emptyMap()) { value = withContext(Dispatchers.Default) { Worn.entries.mapNotNull { w -> (w.paint ?: w.parts.firstOrNull()?.sheet)?.let(deck.engine.people::sheet)?.let { b -> val k = 168f / maxOf(b.width, b.height); w to Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).asImageBitmap() } }.toMap() } }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp)) { for (w in Worn.entries) if (w != Worn.YEAR || Worn.year()) Card(stringResource(w.title), w == now, { v.worn.value = w }) { val p = small[w]; if (p != null) androidx.compose.foundation.Image(p, null, Modifier.fillMaxSize().padding(if (w.paint == null) 9.dp else 3.dp), contentScale = ContentScale.Fit) else if (w == Worn.NONE) Glyph(R.drawable.ic_face, 26.dp, Ink.soft) } }
    Say(stringResource(if (here) R.string.fc_worn_text else R.string.fc_nobody), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), 12, if (here) Ink.faint else Ink.sun) }
internal val Glam.title: Int get() = when (this) { Glam.NONE -> R.string.fc_as_is; Glam.BARE -> R.string.gl_bare; Glam.SOFT -> R.string.gl_soft; Glam.FRESH -> R.string.gl_fresh; Glam.NUDE -> R.string.gl_nude; Glam.RED -> R.string.gl_red; Glam.GLAM -> R.string.gl_glam; Glam.SMOKY -> R.string.gl_smoky; Glam.GOLD -> R.string.gl_gold; Glam.PLUM -> R.string.gl_plum; Glam.POP -> R.string.gl_pop; Glam.DOLL -> R.string.gl_doll; Glam.NIGHT -> R.string.gl_night }
internal val Worn.title: Int get() = when (this) { Worn.NONE -> R.string.fc_as_is; Worn.YEAR -> R.string.wn_year; Worn.SUN -> R.string.wn_sun; Worn.ROUND -> R.string.wn_round; Worn.HEARTS -> R.string.wn_hearts; Worn.CAT -> R.string.wn_cat; Worn.BUNNY -> R.string.wn_bunny; Worn.CROWN -> R.string.wn_crown; Worn.FLOWERS -> R.string.wn_flowers; Worn.PARTY -> R.string.wn_party; Worn.BONNET -> R.string.wn_bonnet; Worn.HORNS -> R.string.wn_horns; Worn.HALO -> R.string.wn_halo; Worn.MOUSTACHE -> R.string.wn_moustache; Worn.BUTTERFLY -> R.string.wn_butterfly; Worn.TIGER -> R.string.wn_tiger; Worn.GEMS -> R.string.wn_gems }

@Composable
private fun Skins(s: Dress) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { val a by s.smooth.flow.collectAsStateWithLifecycle(); val b by s.glow.flow.collectAsStateWithLifecycle(); val c by s.even.flow.collectAsStateWithLifecycle()
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for ((x, t) in listOf(Skin.NONE to R.string.off, Skin.NATURAL to R.string.sk_natural, Skin.LUMINOUS to R.string.sk_luminous, Skin.DEWY to R.string.sk_dewy, Skin.MATTE to R.string.sk_matte)) Chip(stringResource(t), a == x.smooth && b == x.glow && c == x.even) { s.smooth.value = x.smooth; s.glow.value = x.glow; s.even.value = x.even } }
    Dial(R.string.fx_smooth, s.smooth, 0f..1f); Dial(R.string.fx_glow, s.glow, 0f..1f); Dial(R.string.fx_even, s.even, 0f..1f); Say(stringResource(R.string.fx_face_text), Modifier.padding(horizontal = 20.dp), 11, Ink.faint, lines = 1) }

/** Each of these on the very picture that is in front of the lens, or on the photo: one after the other, as they are drawn. */
@Composable
private fun tried(deck: Deck, mode: Mode?, whole: Bitmap?, names: List<String>, tint: Int = 0, /** These are drawn again when this changes. */ again: Any? = null, those: List<String> = emptyList()): Map<String, ImageBitmap> { val all = remember(whole) { androidx.compose.runtime.mutableStateMapOf<String, ImageBitmap>() }; var base by remember(whole) { mutableStateOf<Bitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(names, tint, whole, again) { if (base == null) base = (whole ?: if (mode == null) null else deck.engine.sample(192, 256))?.let { b -> val k = 256f / maxOf(b.width, b.height); if (k < 1) Bitmap.createScaledBitmap(b, (b.width * k).toInt() and 1.inv(), (b.height * k).toInt() and 1.inv(), true) else b }; val b = base ?: return@LaunchedEffect
        withContext(Dispatchers.Default) { runCatching { val p = deck.engine.people; for (t in Trick.entries) if (t.name in names && t.name !in all) all[t.name] = p.tryTrick(b, t.ordinal).asImageBitmap(); val left = names.filter { '/' in it && (it !in all || it in those) }; if (left.isNotEmpty()) p.tryScenes(b, left, tint, { !isActive }) { n, x -> all[n] = x.asImageBitmap() } }.onFailure { io.github.joynix28.camera.cam.Journal.note("! tries", it) } } }
    return all }

/** What is made of the whole picture. */
@Composable
private fun Fun(deck: Deck, d: Dress, mode: Mode?, whole: Bitmap?) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { val now by d.trick.flow.collectAsStateWithLifecycle(); var shelf by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(now.shelf) }; val here = remember(shelf) { Trick.entries.filter { it != Trick.NONE && it.shelf == shelf } }
    val shots = tried(deck, mode, whole, remember(here) { here.map { it.scene ?: it.name } }); Shelves(listOf(Toy.BEND to R.string.ty_bend, Toy.ART to R.string.ty_art, Toy.AIR to R.string.ty_air, Toy.BODY to R.string.ty_body, Toy.SIGHT to R.string.ty_sight), shelf) { shelf = it }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp)) { for (x in listOf(Trick.NONE) + here) Card(stringResource(x.title), x == now, { d.trick.value = x }, 76, 98) { val p = shots[x.scene ?: x.name]; if (p != null) androidx.compose.foundation.Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph(if (x == Trick.NONE) R.drawable.ic_photo else R.drawable.ic_wand, 24.dp, if (x == Trick.NONE) Ink.soft else Ink.faint) } }
    Say(stringResource(R.string.fx_fun_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint, lines = 2) }

/** What is put behind somebody, an animal or a thing. */
@Composable
private fun Behind(deck: Deck, d: Dress, mode: Mode?, whole: Bitmap?) { val now by d.back.flow.collectAsStateWithLifecycle(); val tint by d.tint.flow.collectAsStateWithLifecycle(); val names = remember { Back.entries.mapNotNull { it.scene } }; var mine by remember { mutableStateOf(0) }; val shots = tried(deck, mode, whole, names, tint, mine, remember { Back.entries.filter { it.tinted || it == Back.OWN }.mapNotNull { it.scene } }); val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) scope.launch { val b = withContext(Dispatchers.IO) { runCatching { io.github.joynix28.camera.ui.read(ctx, u, 2048) }.getOrNull() }; if (b != null) { withContext(Dispatchers.IO) { deck.engine.people.backdrop(b) }; mine++; d.back.value = Back.OWN } } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp)) { for (x in Back.entries) Card(stringResource(x.title), x == now, { if (x == Back.OWN && (now == Back.OWN || deck.engine.people.backdrop() == null)) ask.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else d.back.value = x }, 76, 98) {
            val p = x.scene?.let(shots::get); if (p != null && (x != Back.OWN || deck.engine.people.backdrop() != null)) androidx.compose.foundation.Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph(if (x == Back.NONE) R.drawable.ic_photo else if (x == Back.OWN) R.drawable.ic_plus else R.drawable.ic_behind, 24.dp, if (x == Back.NONE || x == Back.OWN) Ink.soft else Ink.faint) } }
        if (now.tinted) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp)) { val view = LocalView.current; for ((i, c) in Back.tints.withIndex()) { val on = i == tint; Box(Modifier.follow(on).size(32.dp).springy(.08f).then(if (on) Modifier.border(2.5.dp, Ink.sun, CircleShape) else Modifier).padding(if (on) 4.dp else 1.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or c)).tap("${i + 1}") { d.tint.value = i; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }) } }
        Say(stringResource(R.string.fx_back_text), Modifier.padding(horizontal = 20.dp), 12, Ink.faint, lines = 3) } }
internal val Back.title: Int get() = when (this) { Back.NONE -> R.string.bh_none; Back.SOFT -> R.string.bh_soft; Back.MONO -> R.string.bh_mono; Back.BLACK -> R.string.bh_black; Back.WHITE -> R.string.bh_white; Back.COLOUR -> R.string.bh_colour; Back.GLOW -> R.string.bh_glow; Back.STICKER -> R.string.bh_sticker; Back.RAYS -> R.string.bh_rays; Back.DAWN -> R.string.bh_dawn; Back.SKY -> R.string.bh_sky; Back.SPACE -> R.string.bh_space; Back.NORTH -> R.string.bh_north; Back.PARTY -> R.string.bh_party; Back.MATRIX -> R.string.bh_matrix; Back.SPEED -> R.string.bh_speed; Back.BURST -> R.string.bh_burst; Back.PIXELS -> R.string.bh_pixels; Back.CLONES -> R.string.bh_clones; Back.OWN -> R.string.bh_own }
internal val Trick.title: Int get() = when (this) { Trick.NONE -> R.string.off; Trick.MIRROR -> R.string.tr_mirror; Trick.FOUR -> R.string.tr_four; Trick.KALEIDO -> R.string.tr_kaleido; Trick.FISHEYE -> R.string.tr_fisheye; Trick.MOSAIC -> R.string.tr_mosaic; Trick.GLITCH -> R.string.tr_glitch; Trick.SKETCH -> R.string.tr_sketch
    Trick.PRISM -> R.string.tr_prism; Trick.RUSH -> R.string.tr_rush; Trick.TINY -> R.string.tr_tiny; Trick.COMIC -> R.string.tr_comic; Trick.PRESS -> R.string.tr_press; Trick.OIL -> R.string.tr_oil; Trick.WATER -> R.string.tr_water; Trick.PIXEL -> R.string.tr_pixel; Trick.NEON -> R.string.tr_neon; Trick.CODE -> R.string.tr_code; Trick.XRAY -> R.string.tr_xray; Trick.THERMAL -> R.string.tr_thermal; Trick.NIGHT -> R.string.tr_night; Trick.OLD -> R.string.tr_old; Trick.TAPE -> R.string.tr_tape
    Trick.FIREWORKS -> R.string.tr_fireworks; Trick.CONFETTI -> R.string.tr_confetti; Trick.SNOW -> R.string.tr_snow; Trick.RAIN -> R.string.tr_rain; Trick.HEARTS -> R.string.tr_hearts; Trick.SPARKS -> R.string.tr_sparks; Trick.STARS -> R.string.tr_stars; Trick.LEAK -> R.string.tr_leak; Trick.AQUA -> R.string.tr_aqua; Trick.GOLD -> R.string.tr_gold; Trick.STONE -> R.string.tr_stone; Trick.HOLO -> R.string.tr_holo; Trick.GHOST -> R.string.tr_ghost; Trick.CLOAK -> R.string.tr_cloak }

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
        Chip(stringResource(R.string.fx_none), false, icon = R.drawable.ic_close) { d.clear(); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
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
