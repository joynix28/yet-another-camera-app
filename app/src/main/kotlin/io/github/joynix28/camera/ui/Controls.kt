// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.core.Family
import io.github.joynix28.camera.core.Grid
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Level
import io.github.joynix28.camera.core.Lenses
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Quality
import io.github.joynix28.camera.core.Ratio
import io.github.joynix28.camera.core.Setting
import io.github.joynix28.camera.core.Steady
import io.github.joynix28.camera.core.Hdr
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** In one line, what the next photo or film will be. Opens the panel. */
@Composable
internal fun Status(deck: Deck, mode: Mode, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val s = deck.settings; val ratio by s.ratio.flow.collectAsStateWithLifecycle(); val h by s.filmHeight.flow.collectAsStateWithLifecycle(); val f by s.filmFps.flow.collectAsStateWithLifecycle(); val lapse by s.lapse.flow.collectAsStateWithLifecycle(); val q by s.engine.flow.collectAsStateWithLifecycle(); val mp by s.points.flow.collectAsStateWithLifecycle(); val t by s.timer.flow.collectAsStateWithLifecycle(); val st by deck.engine.state.collectAsStateWithLifecycle(); val raw by s.raw.flow.collectAsStateWithLifecycle()
    val bits = when (mode) {
        Mode.VIDEO, Mode.CINEMA -> remember(h, f, st.camera, mode) { deck.filmNow() }?.let { listOf(size(it.h), "${it.fps} fps") }.orEmpty(); Mode.SLOW -> remember(st.camera) { deck.filmNow() }?.let { listOf(size(it.h), "${it.fps} fps") }.orEmpty(); Mode.LAPSE -> listOf("$lapse×"); Mode.DUO -> listOf("HD"); Mode.SPHERE, Mode.PANORAMA -> listOf(stringResource(mode.title))
        else -> { val n = remember(q, mp, ratio, st.camera, mode) { deck.points() }; listOfNotNull(if (n > 0) "$n MP" else null, "${ratio.w}:${ratio.h}", if (mode == Mode.PRO) (if (raw) "RAW + DNG" else if (q != Quality.FAST && q != Quality.FUSION && deck.hasRaw) "RAW" else null) else if (st.lent) maker else if ((q == Quality.RAW || q == Quality.MAKER) && deck.hasRaw && mode != Mode.HIRES && mode != Mode.SCAN && mode != Mode.TRAILS) "RAW" else null) }
    } + listOfNotNull(if (t > 0) "$t s" else null)
    val a by animateFloatAsState(if (open) 180f else 0f, label = "arrow"); val name = stringResource(R.string.panel)
    Row(modifier.height(48.dp).springy(.05f).tap(name, onClick = onClick).semantics { contentDescription = name }.padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { for (b in bits) Say(b, size = 14, weight = FontWeight.SemiBold, color = if (b.startsWith("RAW") || b == maker || b.endsWith(" s")) Ink.sun else Ink.white, lines = 1); Glyph(R.drawable.ic_down, 16.dp, Ink.soft, Modifier.graphicsLayer { rotationZ = a }) }
}

/** A choice between a few things, all in sight. */
@Composable
internal fun <T> Segments(all: List<Pair<T, String>>, now: T, set: (T) -> Unit) = Row(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF26282F)).padding(3.dp)) { for ((x, n) in all) Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(11.dp)).background(if (x == now) Ink.white else Color.Transparent).tap(n) { set(x) }, Alignment.Center) { Say(n, size = 13, color = if (x == now) Ink.black else Ink.soft, weight = FontWeight.SemiBold, lines = 1) } }

@Composable private fun <T> Line(title: Int, s: Setting<T>, all: List<Pair<T, String>>) { val v by s.flow.collectAsStateWithLifecycle(); if (all.size > 1) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { Say(stringResource(title), size = 13, color = Ink.soft, weight = FontWeight.Medium); Segments(all, v) { s.value = it } } }

/** The brand, as its owner reads it on the box. */
internal val maker: String = android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
@Composable private fun <T> Pick(title: Int, v: T, set: (T) -> Unit, all: List<Pair<T, String>>) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { Say(stringResource(title), size = 13, color = Ink.soft, weight = FontWeight.Medium); Segments(all, v, set) }

/** Every lens and how many points its sensor has. What is chosen here stays, whatever the zoom and the mode. */
@Composable
private fun Eyes(deck: Deck) { val all = remember { deck.rig.lenses }; if (all.size < 2) return; val pinned by deck.pinned.collectAsStateWithLifecycle(); val eye by deck.eye.collectAsStateWithLifecycle(); val main = deck.rig.main?.mm ?: 24f
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { Say(stringResource(R.string.p_lens), size = 13, color = Ink.soft, weight = FontWeight.Medium); val l = listOf("" to stringResource(R.string.auto_short)) + all.map { it.id to (if (it.front) stringResource(R.string.lens_front) else Lenses.label(it.mm / main) + "×") }; Segments(l, if (pinned) eye ?: "" else "") { id -> if (id.isEmpty()) deck.auto() else all.find { it.id == id }?.let(deck::look) }
        all.find { it.id == eye && pinned }?.let { c -> Say("${lensName(deck, c)} · ${c.mm.roundToInt()} mm · f/${c.aperture} · ${deck.sensor(c)} MP", size = 12, color = Ink.faint) } } }

/** What is changed often, for this mode and nothing else. */
@Composable
internal fun Panel(deck: Deck, mode: Mode, onSettings: () -> Unit) {
    val s = deck.settings; val off = stringResource(R.string.off); val c = deck.lens(); val photo = !mode.films && mode.kind != Kind.SPHERE; val q by s.engine.flow.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0xF517181C)).tap {}.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        if (photo) {
            Eyes(deck)
            if (mode != Mode.HIRES) Line(R.string.s_ratio, s.ratio, Ratio.entries.map { it to "${it.w}:${it.h}" })
            val offered = deck.lender && mode != Mode.PRO && mode != Mode.HIRES; val silent by s.makerSilent.flow.collectAsStateWithLifecycle(); val lends = offered && silent != android.os.Build.DISPLAY; val entire = mode == Mode.HIRES && deck.entire(); if (entire) Say(stringResource(R.string.x_entire), size = 13, color = Ink.mint); if (!entire && mode in io.github.joynix28.camera.cam.Plan.RAWS) { Pick(R.string.s_engine, if (q == Quality.MAKER && !lends) (if (deck.hasRaw) Quality.RAW else Quality.FUSION) else q, deck::choose, listOfNotNull(if (offered) Quality.MAKER to maker else null, if (mode != Mode.HIRES) Quality.FAST to stringResource(R.string.q_fast) else null, Quality.FUSION to stringResource(R.string.q_fusion), if (deck.hasRaw) Quality.RAW to "RAW" else null)); Say(stringResource(when (if (q == Quality.MAKER && !lends) (if (deck.hasRaw) Quality.RAW else Quality.FUSION) else q) { Quality.MAKER -> R.string.q_maker_text; Quality.FAST -> R.string.q_fast_text; Quality.FUSION -> R.string.q_fusion_text; Quality.RAW -> R.string.q_raw_text }), size = 12, color = Ink.faint) }
            if (mode != Mode.HIRES) Line(R.string.s_points, s.points, listOf(0 to stringResource(R.string.auto_short), 3 to "3", 8 to "8", 12 to "12", 25 to "25", 50 to "50")) else Line(R.string.s_points, s.points, listOf(25 to "25 MP", 50 to "50 MP")); Say(stringResource(R.string.s_points_text), size = 12, color = Ink.faint)
            if (mode in setOf(Mode.AUTO, Mode.PORTRAIT, Mode.MACRO, Mode.HIRES, Mode.PRO)) Line(R.string.p_hdr, s.hdr, listOf(Hdr.OFF to off, Hdr.AUTO to stringResource(R.string.auto_short), Hdr.ON to stringResource(R.string.on)))
            if (mode == Mode.AUTO) { Line(R.string.p_freeze, s.freeze, listOf(false to stringResource(R.string.auto_short), true to stringResource(R.string.p_freeze_on))) }
            val three = listOf(Level.LOW to stringResource(R.string.l_low), Level.MID to stringResource(R.string.l_mid), Level.HIGH to stringResource(R.string.l_high)); if (mode in io.github.joynix28.camera.cam.Plan.RAWS && q != Quality.FAST) { Line(R.string.s_sharp, s.sharp, three); Line(R.string.s_clean, s.clean, three); Line(R.string.s_contrast, s.contrast, three) }
            if (mode in setOf(Mode.AUTO, Mode.PORTRAIT, Mode.NIGHT, Mode.MACRO)) Line(R.string.p_moving, s.moving, listOf(false to off, true to stringResource(R.string.on)))
            Line(R.string.timer, s.timer, listOf(0 to off, 3 to "3 s", 10 to "10 s"))
        }
        if (mode == Mode.CINEMA) { Line(R.string.s_size, s.filmHeight, deck.films().filter { !it.open }.map { it.h }.distinct().map { it to size(it) }); Line(R.string.p_bars, s.cineBars, listOf(false to "16:9", true to "2.39:1")); Say(stringResource(R.string.p_cinema_text), size = 12, color = Ink.faint) }
        if (mode == Mode.VIDEO) {
            val all = deck.films(); val h by s.filmHeight.flow.collectAsStateWithLifecycle(); Line(R.string.s_size, s.filmHeight, all.map { it.h }.distinct().map { it to size(it) }); Line(R.string.s_fps, s.filmFps, all.filter { it.h == h }.map { it.fps }.distinct().sorted().map { it to "$it" })
            Line(R.string.s_steady, s.steady, listOf(Steady.OFF to off, Steady.NORMAL to stringResource(R.string.st_normal)) + if (c != null && 2 in c.steady) listOf(Steady.STRONG to stringResource(R.string.st_strong)) else emptyList())
            if (c?.hlg == true) Line(R.string.s_hdr, s.filmHdr, listOf(false to off, true to stringResource(R.string.on)))
        }
        if (mode == Mode.LAPSE) Line(R.string.s_speed, s.lapse, listOf(5, 10, 30, 60, 120, 300).map { it to "$it×" })
        Line(R.string.s_grid, s.grid, listOf(Grid.NONE to off, Grid.THIRDS to stringResource(R.string.g_thirds), Grid.GOLDEN to stringResource(R.string.g_golden), Grid.CROSS to stringResource(R.string.g_cross)))
        Row(Modifier.fillMaxWidth().springy(.03f).clip(RoundedCornerShape(16.dp)).background(Ink.raised).tap(stringResource(R.string.settings), onClick = onSettings).padding(14.dp), Arrangement.Center, Alignment.CenterVertically) { Glyph(R.drawable.ic_gear, 20.dp); Spacer(Modifier.width(10.dp)); Say(stringResource(R.string.settings), size = 15, weight = FontWeight.SemiBold) }
    }
}

/** Which camera is looking, always in sight. Touch it to choose another. */
@Composable
internal fun LensTag(deck: Deck, active: String?, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val st by deck.engine.state.collectAsStateWithLifecycle(); val pinned by deck.pinned.collectAsStateWithLifecycle(); val eye by deck.eye.collectAsStateWithLifecycle(); val c = remember(active, st.camera) { deck.seeing(active) } ?: return; val name = lensName(deck, c)
    Column(modifier.padding(10.dp), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.height(32.dp).springy(.05f).clip(CircleShape).background(Color(0x80000000)).tap(name, onClick = onClick).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { if (pinned) { Glyph(R.drawable.ic_lock, 12.dp, Ink.sun); Spacer(Modifier.width(6.dp)) }; Say(name, size = 12, weight = FontWeight.SemiBold, lines = 1); Say("  ${c.mm.roundToInt()} mm  f/${c.aperture}", size = 12, color = Ink.soft, lines = 1) }
        AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) { Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xF017181C)).padding(6.dp)) {
            @Composable fun one(t: String, d: String, on: Boolean, go: () -> Unit) = Row(Modifier.width(264.dp).clip(RoundedCornerShape(15.dp)).background(if (on) Ink.raised else Color.Transparent).tap(t) { go(); onClick() }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Say(t, size = 14, weight = FontWeight.SemiBold, color = if (on) Ink.sun else Ink.white); Say(d, size = 12, color = Ink.soft) }
            one(stringResource(R.string.lens_auto), "", !pinned) { deck.auto() }; for (l in deck.rig.lenses) one(lensName(deck, l), "${l.mm.roundToInt()} mm · f/${l.aperture} · ${deck.sensor(l)} MP", pinned && eye == l.id) { deck.look(l) }
        } }
    }
}

/** Round numbers to touch, and a ruler that appears under the finger for everything in between. */
@Composable
internal fun ZoomBar(deck: Deck) {
    val zoom by deck.zoom.collectAsStateWithLifecycle(); val st by deck.engine.state.collectAsStateWithLifecycle(); val pinned by deck.pinned.collectAsStateWithLifecycle(); val front by deck.front.collectAsStateWithLifecycle(); val mode by deck.mode.collectAsStateWithLifecycle(); val stops = remember(st.camera, pinned, front, mode, st.filming) { deck.stops() }; if (stops.isEmpty()) return
    var ruler by remember { mutableStateOf(false) }; var settled by remember { mutableStateOf(true) }; val view = LocalView.current
    LaunchedEffect(zoom) { if (stops.any { abs(it - zoom) < .02f } && settled) return@LaunchedEffect; settled = false; ruler = true; delay(1300); ruler = false; settled = true }
    val range = remember(stops) { deck.range() }; val on = stops.lastOrNull { it <= zoom * 1.02f } ?: stops.first()
    Box(Modifier.fillMaxWidth().height(64.dp).pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { ruler = true; settled = false }) { c, dx -> c.consume(); val z = deck.zoom.value; deck.zoom(z * exp(-dx / (size.width * .28f))); if (deck.stops().any { (it - z) * (it - deck.zoom.value) < 0 }) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }, Alignment.BottomCenter) {
        AnimatedVisibility(!ruler, enter = fadeIn(), exit = fadeOut()) { Row(Modifier.clip(CircleShape).background(Color(0x59000000)).padding(4.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) { for (z in stops) { val me = z == on; Box(Modifier.size(if (me) 46.dp else 38.dp, 38.dp).springy().clip(CircleShape).background(if (me) Color(0xB3000000) else Color.Transparent).tap("${Lenses.label(z)}×") { settled = true; deck.zoom(z); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }.semantics { contentDescription = "zoom ${Lenses.label(z)}" }, Alignment.Center) { Say(if (me) Lenses.label(zoom) + "×" else Lenses.label(z), Modifier.upright(), if (me) 14 else 12, if (me) Ink.sun else Ink.white, FontWeight.Bold, 1) } } } }
        AnimatedVisibility(ruler, enter = fadeIn(), exit = fadeOut()) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Say(Lenses.label(zoom) + "×", Modifier.upright(), 24, Ink.sun, FontWeight.Bold, 1, TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 14f)))
            Canvas(Modifier.fillMaxWidth().height(28.dp)) { val unit = size.width * .28f; var v = (range.start * 10).roundToInt(); val end = (range.endInclusive * 10).roundToInt(); while (v <= end) { val z = v / 10f; val x = center.x + ln(z / zoom) * unit; val round = stops.any { abs(it - z) < .051f } || v == end; if (x in 0f..size.width) { val k = 1 - abs(x - center.x) / center.x; drawLine(if (round) Ink.sun else Ink.white, Offset(x, size.height), Offset(x, size.height - (if (round) 20 else 11).dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round, alpha = k.coerceIn(0f, 1f)) }; v += when { v < 20 -> 1; v < 50 -> 5; v < 100 -> 10; v < 300 -> 20; else -> 50 } }; drawLine(Ink.white, Offset(center.x, size.height), Offset(center.x, 0f), 2.6.dp.toPx(), StrokeCap.Round) }
        } }
    }
}

/** Four modes and a door to the others. */
@Composable
internal fun ModeBar(deck: Deck, mode: Mode, onMore: () -> Unit) {
    val view = LocalView.current
    @Composable fun word(t: String, on: Boolean, go: () -> Unit) = Box(Modifier.height(44.dp).springy(.05f).tap(t) { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); go() }.padding(horizontal = 11.dp), Alignment.Center) { Say(t, size = 15, color = if (on) Ink.sun else Ink.white, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1) }
    val names by deck.settings.bar.flow.collectAsStateWithLifecycle(); val all = remember(names) { deck.bar(names) }; val scroll = rememberScrollState(); val i = all.indexOf(mode); LaunchedEffect(i, scroll.maxValue) { if (i >= 0 && scroll.maxValue in 1..99_999) scroll.animateScrollTo(scroll.maxValue * i / all.size.coerceAtLeast(1)) }
    Box(Modifier.fillMaxWidth(), Alignment.Center) { Row(Modifier.horizontalScroll(scroll), Arrangement.Center, Alignment.CenterVertically) {
        if (i >= 0) { for (m in all) word(stringResource(m.title), m == mode) { deck.mode(m) }; word(stringResource(R.string.more), false, onMore) }
        else { Row(Modifier.height(40.dp).springy(.04f).clip(CircleShape).background(Ink.raised).tap(stringResource(R.string.close)) { deck.mode(Mode.AUTO) }.padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(mode.icon, 18.dp, Ink.sun); Spacer(Modifier.width(9.dp)); Say(stringResource(mode.title), size = 15, color = Ink.sun, weight = FontWeight.Bold); Spacer(Modifier.width(10.dp)); Glyph(R.drawable.ic_close, 14.dp, Ink.soft) }; Spacer(Modifier.width(6.dp)); word(stringResource(R.string.more), false, onMore) }
    } }
}

/** Every other mode, by family, each with what it is for. */
@Composable
internal fun Drawer(deck: Deck, mode: Mode, onSettings: () -> Unit, close: () -> Unit) = Column(Modifier.fillMaxSize().background(Color(0xFA08090B)).tap {}.statusBarsPadding().navigationBarsPadding()) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Say(stringResource(R.string.more), size = 28, weight = FontWeight.Bold); Row { RoundButton(R.drawable.ic_gear, stringResource(R.string.settings), back = Color.Transparent, turns = false, onClick = onSettings); RoundButton(R.drawable.ic_close, stringResource(R.string.close), back = Color.Transparent, turns = false, onClick = close) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 20.dp)) {
        for ((f, t) in listOf(Family.FILM to R.string.f_film, Family.AROUND to R.string.f_around, Family.CREATE to R.string.f_create, Family.FINE to R.string.f_fine)) { val under = deck.bar(); val l = Mode.entries.filter { it.family == f && deck.can(it) || f == Family.FILM && it.family == Family.MAIN && it !in under }; if (l.isEmpty()) continue
            Say(stringResource(t), Modifier.padding(start = 6.dp, top = 20.dp, bottom = 10.dp), 14, Ink.soft, FontWeight.SemiBold)
            for (pair in l.chunked(2)) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) { for (m in pair) Column(Modifier.weight(1f).height(128.dp).springy(.03f).clip(RoundedCornerShape(22.dp)).background(if (m == mode) Color(0xFF3A2E17) else Ink.panel).tap(stringResource(m.title)) { deck.mode(m); close() }.padding(16.dp), Arrangement.SpaceBetween) { Glyph(m.icon, 28.dp, Ink.sun); Column { Say(stringResource(m.title), size = 16, weight = FontWeight.SemiBold, lines = 1); Say(stringResource(m.about), size = 12, color = Ink.soft, lines = 2, style = TextStyle(lineHeight = 16.sp)) } }; if (pair.size == 1) Spacer(Modifier.weight(1f)) }
        }
        val found by deck.hunt.finds.collectAsStateWithLifecycle(); val u = stringResource(R.string.x_title); Row(Modifier.fillMaxWidth().padding(top = 20.dp).springy(.02f).clip(RoundedCornerShape(22.dp)).background(Ink.panel).tap(u) { deck.unlocking = true; onSettings(); close() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_scope, 24.dp, Ink.sun); Spacer(Modifier.width(14.dp)); Column { Say(u, size = 16, weight = FontWeight.SemiBold); Say(if (found.isEmpty()) stringResource(R.string.x_door) else stringResource(R.string.x_door_found, found.size), size = 12, color = Ink.soft) } }
        // What the phone keeps for itself, 50 million points or 4K at 60, is one touch away in its own camera.
        val ctx = androidx.compose.ui.platform.LocalContext.current; val own = remember { ctx.packageManager.getLaunchIntentForPackage("com.android.camera") }; if (own != null) { val t = stringResource(R.string.own_camera, maker); Row(Modifier.fillMaxWidth().padding(top = 10.dp).springy(.02f).clip(RoundedCornerShape(22.dp)).background(Ink.panel).tap(t) { runCatching { ctx.startActivity(own.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }; close() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_open, 24.dp, Ink.sun); Spacer(Modifier.width(14.dp)); Column { Say(t, size = 16, weight = FontWeight.SemiBold); Say(stringResource(R.string.own_camera_text, maker), size = 12, color = Ink.soft) } } }
    }
}

/** Several pictures are being taken: the only moment when holding still matters. */
@Composable
internal fun Still() = Box(Modifier.fillMaxSize().padding(bottom = 120.dp), Alignment.Center) { Say(stringResource(R.string.hold_still), Modifier.upright().clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 22.dp, vertical = 12.dp), 17, weight = FontWeight.SemiBold, style = TextStyle(textAlign = TextAlign.Center)) }
