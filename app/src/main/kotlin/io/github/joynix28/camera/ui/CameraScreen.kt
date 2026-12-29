// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.ai.AiProblem
import io.github.joynix28.camera.cam.Globe
import io.github.joynix28.camera.cam.Hand
import io.github.joynix28.camera.cam.Trouble
import io.github.joynix28.camera.core.DuoFiles
import io.github.joynix28.camera.core.DuoLook
import io.github.joynix28.camera.core.Exposure
import io.github.joynix28.camera.core.Flash
import io.github.joynix28.camera.core.Grid
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Lenses
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Ratio
import io.github.joynix28.camera.core.Targets
import io.github.joynix28.camera.core.TrailStyle
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraScreen(deck: Deck, here: Boolean, locked: Boolean, onReview: () -> Unit, onSettings: () -> Unit) {
    val s = deck.settings; val turn by deck.motion.turn.collectAsStateWithLifecycle()
    val mode by deck.mode.collectAsStateWithLifecycle(); val state by deck.engine.state.collectAsStateWithLifecycle(); val duo by deck.duo.state.collectAsStateWithLifecycle(); val globe by deck.globe.state.collectAsStateWithLifecycle()
    val double by deck.double.collectAsStateWithLifecycle(); val filming = state.filming || duo.filming; val busy = filming || globe.running
    var sheet by remember { mutableStateOf(false) }; var modes by remember { mutableStateOf(false) }; val view = LocalView.current
    val front by deck.front.collectAsStateWithLifecycle(); val flash by s.flash.flow.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalTurn provides turn) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Ink.black)) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            // Upright: the short side of the sensor is the width of the screen.
            val shape = if (double) 9f / 16 else state.view.height.toFloat() / state.view.width
            val high = maxWidth / shape; val tall = shape < .7f; val y = if (tall) (top - 8.dp).coerceAtLeast(0.dp).coerceAtMost((maxHeight - high).coerceAtLeast(0.dp)) else top + 58.dp
            Box(Modifier.offset(y = y).fillMaxWidth().height(high.coerceAtMost(maxHeight)).clip(RoundedCornerShape(if (tall) 20.dp else 12.dp))) {
                Finder(deck, double, mode); if (!double) Marks(deck, mode, here); if (globe.running) Dots(deck); if (double) Inset(deck)
                Blink(state.shots + duo.shots)
            }
            if (tall) { Box(Modifier.fillMaxWidth().height(top + 96.dp).background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent)))); Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(300.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000), Ink.black)))) }
            // ---- top
            Row(Modifier.padding(top = top).height(58.dp).fillMaxWidth().padding(horizontal = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (filming) FilmClock(state.filmedSince.takeIf { state.filming } ?: duo.since, state.filmedBefore, state.paused)
                else if (globe.running) Say(stringResource(R.string.sphere_count, globe.done.size, globe.aims.size), size = 17, weight = FontWeight.SemiBold)
                else {
                    if (mode.kind == Kind.STILL || mode == Mode.VIDEO) FlashButton(flash, mode, front) { s.flash.value = it } else Spacer(Modifier.width(44.dp))
                    TimerButton(deck); Format(deck, mode)
                    val live by deck.live.state.collectAsStateWithLifecycle(); val coach by deck.coaching.collectAsStateWithLifecycle()
                    RoundButton(if (live.on) R.drawable.ic_voice else R.drawable.ic_coach, stringResource(R.string.ai_title), size = 44.dp, tint = if (live.on || coach) Ink.black else Ink.mint, back = if (live.on || coach) Ink.mint else Color.Transparent) { sheet = true }
                    RoundButton(R.drawable.ic_gear, stringResource(R.string.settings), size = 44.dp, back = Color.Transparent, onClick = onSettings)
                }
            }
            // ---- bottom
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Bubbles(deck, mode, { sheet = true }); Spacer(Modifier.height(10.dp))
                if (!globe.running && !globe.building) { if (mode == Mode.DUO) DuoChoices(deck, duo.filming) else if (mode.kind != Kind.SPHERE && mode != Mode.SLOW) ZoomPills(deck) }
                AnimatedVisibility(mode == Mode.PRO && !busy) { ProWheels(deck) }
                AnimatedVisibility(mode == Mode.TRAILS && state.work == null) { TrailChoices(deck) }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(46.dp)) { androidx.compose.animation.AnimatedVisibility(!busy && state.work == null, enter = fadeIn(), exit = fadeOut()) { ModeStrip(deck, mode) { modes = true } } }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 30.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    if (state.filming) RoundButton(if (state.paused) R.drawable.ic_play else R.drawable.ic_pause, stringResource(if (state.paused) R.string.resume else R.string.pause), size = 58.dp, back = Ink.raised) { deck.engine.filmPause() }
                    else if (globe.running) RoundButton(R.drawable.ic_close, stringResource(R.string.cancel), size = 58.dp, back = Ink.raised) { deck.globe.cancel() }
                    else Thumb(deck, locked, duo.filming, onReview)
                    ShutterButton(deck, mode, filming, globe.running, state.work, state.ready || duo.ready, state.row) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); deck.shutter() }
                    if (filming && (state.filming && mode == Mode.VIDEO || duo.filming)) RoundButton(R.drawable.ic_mode_auto, stringResource(R.string.photo_too), size = 58.dp, back = Ink.raised) { if (duo.filming) deck.duo.shoot() else deck.engine.shoot() }
                    else if (mode == Mode.DUO) RoundButton(R.drawable.ic_swap, stringResource(R.string.swap), size = 58.dp, back = Ink.raised) { deck.flip() }
                    else RoundButton(R.drawable.ic_flip, stringResource(R.string.flip), size = 58.dp, back = Ink.raised, enabled = !busy && mode.kind != Kind.SPHERE) { deck.flip() }
                }
            }
            Count(deck); Hint(mode, here && !busy)
            if (globe.building) Working(stringResource(R.string.sphere_building))
            if (duo.refused && double) Refused(deck)
            FrontLight(front && (flash == Flash.ON || flash == Flash.TORCH) && here && !double)
        }
    }
    if (sheet) AiSheet(deck) { sheet = false }
    if (modes) ModesSheet(deck, mode) { modes = false }
}

// -------------------------------------------------------------------- viewfinder

@Composable
private fun Finder(deck: Deck, double: Boolean, mode: Mode) {
    val state by deck.engine.state.collectAsStateWithLifecycle(); val size = state.view
    val zoom by deck.zoom.collectAsStateWithLifecycle(); val ev by deck.ev.collectAsStateWithLifecycle()
    var ring by remember { mutableStateOf<Offset?>(null) }; var rung by remember { mutableLongStateOf(0L) }; val view = LocalView.current
    LaunchedEffect(mode) { ring = null }
    LaunchedEffect(rung, state.holding, ev) { if (ring != null && !state.holding) { delay(4500); ring = null } }
    key(double) {
        AndroidView({ c -> SurfaceView(c).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) = Unit
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { if (double) { if (w == 1080 && hh == 1920) deck.duoSurface(h.surface, w, hh) } else deck.engine.screen(h.surface, w, hh) }
                override fun surfaceDestroyed(h: SurfaceHolder) { if (double) deck.duoSurface(null, 0, 0) else deck.engine.screen(null, 0, 0) }
            })
            if (double) holder.setFixedSize(1080, 1920)
        } }, Modifier.fillMaxSize().semantics { contentDescription = "viewfinder" }, update = { v -> if (!double && size.width > 4) v.holder.setFixedSize(size.width, size.height) })
    }
    if (double) return
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown(); var pinched = false; var moved = Offset.Zero; val from = SystemClock.uptimeMillis(); var held = false; var up = false
            while (true) {
                val e = if (!held && !pinched && moved.getDistance() < viewConfiguration.touchSlop) withTimeoutOrNull(450 - (SystemClock.uptimeMillis() - from).coerceAtMost(449)) { awaitPointerEvent() } else awaitPointerEvent()
                if (e == null) { held = true; ring = first.position; rung++; view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); deck.engine.touch(first.position.x / this.size.width, first.position.y / this.size.height, true); continue }
                if (e.changes.count { it.pressed } >= 2) { pinched = true; val k = e.calculateZoom(); if (k != 1f) deck.zoom(deck.zoom.value * k); e.changes.forEach { it.consume() } }
                else e.changes.firstOrNull()?.let { moved += it.positionChange() }
                if (e.changes.none { it.pressed }) { up = true; break }
            }
            if (up && !pinched && !held) {
                if (moved.getDistance() < viewConfiguration.touchSlop * 1.5f) { ring = first.position; rung++; deck.release(); deck.engine.touch(first.position.x / this.size.width, first.position.y / this.size.height, false) }
                else if (abs(moved.x) > 120 && abs(moved.x) > abs(moved.y) * 1.8f) { val l = Mode.shown(Mode.order(deck.settings.order.value), deck.settings.hidden.value).filter(deck::can); val i = l.indexOf(deck.mode.value); l.getOrNull(if (moved.x < 0) i + 1 else i - 1)?.let(deck::mode) }
            }
        }
    })
    ring?.let { FocusRing(deck, it, rung, state.holding) }
}

/** Where the finger landed, and a sun to slide for more or less light. */
@Composable
private fun FocusRing(deck: Deck, at: Offset, n: Long, held: Boolean) {
    val grow = remember(n) { Animatable(1.35f) }; LaunchedEffect(n) { grow.animateTo(1f, spring(.55f, 420f)) }; val ev by deck.ev.collectAsStateWithLifecycle(); var drag by remember(n) { mutableFloatStateOf(0f) }; val d = LocalDensity.current; val view = LocalView.current
    val r = with(d) { 38.dp.toPx() }
    Canvas(Modifier.offset { IntOffset((at.x - r).roundToInt(), (at.y - r).roundToInt()) }.size(76.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value }) { drawCircle(Color(0x55000000), size.minDimension / 2 - 1, style = Stroke(5.dp.toPx())); drawCircle(if (held) Ink.sun else Ink.white, size.minDimension / 2 - 2.dp.toPx(), style = Stroke(2.dp.toPx())) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val right = with(d) { at.x.toDp() } + 96.dp < maxWidth; val x = with(d) { at.x.toDp() } + if (right) 46.dp else (-94).dp; val yy = (with(d) { at.y.toDp() } - 80.dp).coerceIn(0.dp, (maxHeight - 160.dp).coerceAtLeast(0.dp))
        Box(Modifier.offset(x, yy).size(48.dp, 160.dp).pointerInput(n) { val stepPx = 13.dp.toPx(); detectVerticalDragGestures { c, dy -> c.consume(); drag -= dy; val k = (drag / stepPx).toInt(); if (k != 0) { drag -= k * stepPx; deck.ev(deck.ev.value + k); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } } }, Alignment.Center) {
            Box(Modifier.width(2.dp).height(132.dp).background(Color(0x66FFFFFF), CircleShape)); val stops = deck.evStops(); Glyph(R.drawable.ic_sun, 26.dp, Ink.sun, Modifier.offset(y = (-(stops / 3f) * 54).coerceIn(-60f, 60f).dp)); if (ev != 0) Say((if (stops > 0) "+" else "") + "%.1f".format(stops), Modifier.align(Alignment.BottomCenter), 11, Ink.sun, FontWeight.Bold)
        }
        if (held) Row(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).clip(CircleShape).background(Ink.sun).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_lock, 14.dp, Ink.black); Say(" " + stringResource(R.string.locked_focus), size = 13, color = Ink.black, weight = FontWeight.SemiBold) }
    }
}

/** Lines, level, histogram, edges in focus. */
@Composable
private fun Marks(deck: Deck, mode: Mode, here: Boolean) {
    val s = deck.settings; val grid by s.grid.flow.collectAsStateWithLifecycle(); val level by s.level.flow.collectAsStateWithLifecycle(); val hist by s.histogram.flow.collectAsStateWithLifecycle(); val ratio by s.ratio.flow.collectAsStateWithLifecycle(); val look by deck.engine.look.collectAsStateWithLifecycle()
    val cam by deck.engine.state.collectAsStateWithLifecycle()
    look?.overlay?.let { o -> val c = cam.camera; if (c != null && (s.peaking.value && mode == Mode.PRO || s.zebra.value)) BoxWithConstraints(Modifier.fillMaxSize()) { // lies on its side like the sensor
        Image(o.asImageBitmap(), null, Modifier.align(Alignment.Center).requiredSize(maxHeight, maxWidth).graphicsLayer { rotationZ = c.turn.toFloat(); if (c.front) scaleY = -1f }, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None) } }
    Canvas(Modifier.fillMaxSize()) {
        val c = Color(0x59FFFFFF); val t = 1.dp.toPx()
        val (top, bottom) = if (ratio == Ratio.R11 && !mode.films && mode.kind != Kind.SPHERE) { val m = (size.height - size.width) / 2; drawRect(Color(0xB3000000), Offset.Zero, Size(size.width, m)); drawRect(Color(0xB3000000), Offset(0f, size.height - m), Size(size.width, m)); m to size.height - m } else 0f to size.height
        fun at(k: Float) { drawLine(c, Offset(size.width * k, top), Offset(size.width * k, bottom), t); drawLine(c, Offset(0f, top + (bottom - top) * k), Offset(size.width, top + (bottom - top) * k), t) }
        when (grid) { Grid.THIRDS -> { at(1 / 3f); at(2 / 3f) }; Grid.GOLDEN -> { at(.382f); at(.618f) }; Grid.CROSS -> at(.5f); Grid.NONE -> Unit }
    }
    if (level && here && mode.kind != Kind.SPHERE) Level(deck)
    if (hist) look?.let { l -> Canvas(Modifier.padding(12.dp).size(96.dp, 46.dp).clip(RoundedCornerShape(8.dp)).background(Ink.glass)) { val m = (4..67).maxOf { l.d[it] }.coerceAtLeast(.001f); val w = size.width / 64; for (i in 0 until 64) { val h = size.height * (l.d[4 + i] / m).coerceAtMost(1f); drawRect(if (i > 61) Ink.red else Ink.white, Offset(i * w, size.height - h), Size(w * .8f, h)) } } }
}

@Composable
private fun Level(deck: Deck) {
    val roll by deck.motion.roll.collectAsStateWithLifecycle(); val turn = LocalTurn.current; val good = abs(roll) < .6f; val near = abs(roll) < 12f && !(roll == 0f); var proud by remember { mutableStateOf(false) }; LaunchedEffect(good) { proud = good; if (good) { delay(1200); proud = false } }; val a by animateFloatAsState(if (near && !good || proud) 1f else 0f, label = "level") // straight: says so, then leaves
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = a }) { val l = size.width * .17f; val c = if (good) Ink.sun else Ink.white; drawContext.transform.rotate(roll - turn, center); drawLine(c, center - Offset(l, 0f), center + Offset(l, 0f), 2.dp.toPx(), StrokeCap.Round) }
}

@Composable
private fun Blink(n: Int) { val a = remember { Animatable(0f) }; LaunchedEffect(n) { if (n > 0) { a.snapTo(.75f); a.animateTo(0f, tween(140)) } }; Canvas(Modifier.fillMaxSize()) { if (a.value > 0) drawRect(Ink.black, alpha = a.value) } }

/** The points of the sphere, seen through the phone. */
@Composable
private fun Dots(deck: Deck) {
    val g by deck.globe.state.collectAsStateWithLifecycle(); val raw by deck.motion.rotation.collectAsStateWithLifecycle()
    Canvas(Modifier.fillMaxSize()) {
        val r = Targets.level(raw ?: return@Canvas, g.yaw); val a = Targets.ahead(r); val ring = 34.dp.toPx(); var near = 9f
        g.aims.forEachIndexed { i, aim -> if (i in g.done) return@forEachIndexed; val v = aim.vector(); near = minOf(near, Targets.angle(a, v)); val (x, y) = Targets.onScreen(v, r, g.fovX, g.fovY) ?: return@forEachIndexed; val c = Offset(x * size.width, y * size.height); val d = Targets.angle(a, v); val k = (1 - d * .8f).coerceIn(.35f, 1f); drawCircle(Color(0x66000000), 17.dp.toPx() * k, c); drawCircle(Ink.sun, 14.dp.toPx() * k, c) }
        val on = near < Globe.NEAR; drawCircle(Color(0x66000000), ring, center, style = Stroke(7.dp.toPx())); drawCircle(if (on) Ink.mint else Ink.white, ring, center, style = Stroke(3.5.dp.toPx()))
    }
    Say(stringResource(R.string.sphere_how), Modifier.fillMaxWidth().padding(20.dp), 15, Ink.white, FontWeight.Medium, style = androidx.compose.ui.text.TextStyle(textAlign = TextAlign.Center, shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 12f)))
}

/** The small picture of the two-camera mode follows the finger. */
@Composable
private fun Inset(deck: Deck) {
    val look by deck.settings.duoLook.flow.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().pointerInput(look) { if (look == DuoLook.INSET) detectDragGestures { c, d -> c.consume(); val s = deck.duo.state.value; deck.duo.inset(s.insetX + d.x / (size.width * .68f), s.insetY + d.y / (size.height * .75f)) } })
}

// -------------------------------------------------------------------- top

@Composable
private fun FlashButton(f: Flash, mode: Mode, front: Boolean, set: (Flash) -> Unit) {
    val all = if (mode == Mode.VIDEO) listOf(Flash.OFF, Flash.TORCH) else if (front) listOf(Flash.OFF, Flash.ON) else listOf(Flash.OFF, Flash.AUTO, Flash.ON, Flash.TORCH)
    val icon = when (f) { Flash.OFF -> R.drawable.ic_flash_off; Flash.AUTO -> R.drawable.ic_flash_auto; Flash.ON -> R.drawable.ic_flash_on; Flash.TORCH -> R.drawable.ic_torch }
    RoundButton(icon, stringResource(when (f) { Flash.OFF -> R.string.flash_off; Flash.AUTO -> R.string.flash_auto; Flash.ON -> R.string.flash_on; Flash.TORCH -> R.string.flash_torch }), size = 44.dp, tint = if (f == Flash.OFF) Ink.white else Ink.sun, back = Color.Transparent) { set(all[(all.indexOf(f) + 1) % all.size]) }
}

@Composable
private fun TimerButton(deck: Deck) {
    val t by deck.settings.timer.flow.collectAsStateWithLifecycle(); val name = stringResource(R.string.timer)
    if (t == 0) RoundButton(R.drawable.ic_timer, name, size = 44.dp, back = Color.Transparent) { deck.settings.timer.value = 3 }
    else Box(Modifier.size(44.dp).springy().tap(name) { deck.settings.timer.value = if (t == 3) 10 else 0 }.semantics { contentDescription = "$name $t s" }, Alignment.Center) { Say("${t}s", Modifier.upright(), 16, Ink.sun, FontWeight.Bold) }
}

/** The shape of the photo, or the size of the film. */
@Composable
private fun Format(deck: Deck, mode: Mode) {
    val s = deck.settings; val ratio by s.ratio.flow.collectAsStateWithLifecycle(); val h by s.filmHeight.flow.collectAsStateWithLifecycle(); val f by s.filmFps.flow.collectAsStateWithLifecycle(); val lapse by s.lapse.flow.collectAsStateWithLifecycle(); val st by deck.engine.state.collectAsStateWithLifecycle()
    val text = when (mode) { Mode.VIDEO -> remember(h, f, st.camera) { deck.filmNow() }?.let { "${size(it.h)} · ${it.fps}" }; Mode.SLOW -> remember(st.camera) { deck.filmNow() }?.let { "${size(it.h)} · ${it.fps / 30}×" }; Mode.LAPSE -> "${lapse}×"; Mode.DUO, Mode.SPHERE, Mode.PANORAMA -> null; else -> "${ratio.w}:${ratio.h}" }
    if (text == null) { Spacer(Modifier.width(44.dp)); return }; val name = stringResource(R.string.format)
    Box(Modifier.height(36.dp).springy().clip(CircleShape).border(1.dp, Color(0x66FFFFFF), CircleShape).tap(name) {
        when (mode) {
            Mode.VIDEO -> { val all = deck.films().filter { it.fps != 24 }; val now = deck.filmNow(); val n = all.getOrNull((all.indexOf(now) + 1) % all.size.coerceAtLeast(1)); if (n != null) { s.filmHeight.value = n.h; s.filmFps.value = n.fps } }
            Mode.LAPSE -> s.lapse.value = listOf(5, 10, 30, 60, 120, 300).let { l -> l[(l.indexOf(lapse) + 1) % l.size] }
            Mode.SLOW -> Unit
            else -> s.ratio.value = Ratio.entries[(ratio.ordinal + 1) % 3]
        }
    }.padding(horizontal = 14.dp), Alignment.Center) { Say(text, size = 14, weight = FontWeight.SemiBold, lines = 1) }
}
fun size(h: Int) = when (h) { 4320 -> "8K"; 2160 -> "4K"; 1080 -> "HD"; else -> "$h" }

@Composable
private fun FilmClock(since: Long, before: Long, paused: Boolean) {
    val now by produceState(SystemClock.elapsedRealtime(), since, paused) { while (true) { value = SystemClock.elapsedRealtime(); delay(200) } }; val t = ((before + if (paused) 0 else now - since) / 1000).coerceAtLeast(0)
    Row(Modifier.clip(CircleShape).background(if (paused) Ink.raised else Ink.red).padding(horizontal = 16.dp, vertical = 8.dp)) { Say("%02d:%02d".format(t / 60, t % 60), size = 17, weight = FontWeight.Bold) }
}

// -------------------------------------------------------------------- bottom

@Composable
private fun ZoomPills(deck: Deck) {
    val zoom by deck.zoom.collectAsStateWithLifecycle(); val st by deck.engine.state.collectAsStateWithLifecycle(); val steps = remember(st.camera) { deck.steps }; if (steps.size < 2) { if (zoom > 1.05f) Say(Lenses.label(zoom) + "×", weight = FontWeight.Bold, color = Ink.sun); return }
    val on = steps.lastOrNull { it.factor <= zoom * 1.02f } ?: steps.first()
    Row(Modifier.clip(CircleShape).background(Ink.glass).pointerInput(Unit) { detectHorizontalDragGestures { c, dx -> c.consume(); deck.zoom(deck.zoom.value * kotlin.math.exp(dx / 260f)) } }.padding(4.dp), Arrangement.spacedBy(4.dp)) { for (s in steps) { val me = s == on; val w by animateDpAsState(if (me) 50.dp else 40.dp, label = "pill"); Box(Modifier.size(w, 40.dp).springy().clip(CircleShape).background(if (me) Color(0x99000000) else Color.Transparent).tap("${s.label}×") { deck.step(s) }.semantics { contentDescription = "zoom ${s.label}" }, Alignment.Center) { Say(if (me) Lenses.label(zoom) + "×" else s.label, Modifier.upright(), if (me) 15 else 13, if (me) Ink.sun else Ink.white, FontWeight.Bold, 1) } } }
}

@Composable
private fun ModeStrip(deck: Deck, mode: Mode, onAll: () -> Unit) {
    val order by deck.settings.order.flow.collectAsStateWithLifecycle(); val hidden by deck.settings.hidden.flow.collectAsStateWithLifecycle(); val all = remember(order, hidden, mode) { Mode.shown(Mode.order(order), hidden).filter(deck::can).let { if (mode in it) it else it + mode } }
    val list = rememberLazyListState(); val i = all.indexOf(mode); val view = LocalView.current
    LaunchedEffect(i, all.size) { val info = list.layoutInfo; val w = info.viewportSize.width; val it = info.visibleItemsInfo.find { it.index == i }; if (it != null) list.animateScrollToItem(i, -(w - it.size) / 2) else list.animateScrollToItem(i, -w / 3) }
    LazyRow(Modifier.fillMaxWidth(), list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(all, key = { _, m -> m.name }) { _, m -> val me = m == mode; val name = stringResource(m.title); Box(Modifier.height(44.dp).clip(CircleShape).background(if (me) Ink.raised else Color.Transparent).tap(name) { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); deck.mode(m) }.padding(horizontal = 15.dp), Alignment.Center) { Say(name, size = 15, color = if (me) Ink.sun else Ink.soft, weight = if (me) FontWeight.Bold else FontWeight.Medium, lines = 1) } }
        item(key = "all") { RoundButton(R.drawable.ic_plus, stringResource(R.string.all_modes), size = 40.dp, tint = Ink.soft, back = Color.Transparent, onClick = onAll) }
    }
}

@Composable
private fun ShutterButton(deck: Deck, mode: Mode, filming: Boolean, running: Boolean, work: Float?, ready: Boolean, row: Int, onClick: () -> Unit) {
    val film = mode.films; val square by animateFloatAsState(if (filming || running || (mode == Mode.TRAILS && work != null)) 1f else 0f, spring(.7f, 500f), label = "square"); val name = stringResource(if (filming || running) R.string.stop else if (film) R.string.film else R.string.shoot); val p by animateFloatAsState(work ?: 0f, label = "work")
    Box(Modifier.size(84.dp).springy(.08f).pointerInput(mode) { detectTapGestures(onPress = { val quick = kotlinx.coroutines.withTimeoutOrNull(380) { tryAwaitRelease() }; if (quick == true) onClick() else if (quick == null) { if (deck.hold()) { tryAwaitRelease(); deck.letGo() } else { if (tryAwaitRelease()) onClick() } } }) }.semantics { contentDescription = name; role = Role.Button; onClick { onClick(); true } }.graphicsLayer { alpha = if (ready) 1f else .5f }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = 4.dp.toPx(); drawCircle(if (work == null) Ink.white else Color(0x55FFFFFF), size.minDimension / 2 - t / 2, style = Stroke(t)); if (work != null) drawArc(Ink.sun, -90f, 360 * p.coerceAtLeast(.02f), false, Offset(t / 2, t / 2), Size(size.width - t, size.height - t), style = Stroke(t, cap = StrokeCap.Round))
            val full = size.width - 16.dp.toPx(); val s = full + (30.dp.toPx() - full) * square; val r = s / 2 + (7.dp.toPx() - s / 2) * square; drawRoundRect(if (film) Ink.red else Ink.white, Offset((size.width - s) / 2, (size.height - s) / 2), Size(s, s), CornerRadius(r))
        }
        if (row > 0) Say("$row", Modifier.upright(), 26, Ink.black, FontWeight.Bold)
    }
}

@Composable
private fun Thumb(deck: Deck, locked: Boolean, off: Boolean, onClick: () -> Unit) {
    val a by deck.engine.last.collectAsStateWithLifecycle(); val b by deck.duo.last.collectAsStateWithLifecycle(); val ctx = LocalContext.current
    val pic by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a, b, locked) { value = if (locked && a == null && b == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { deck.store.list(1).firstOrNull()?.let { x -> runCatching { ctx.contentResolver.loadThumbnail(x.uri, android.util.Size(220, 220), null).asImageBitmap() }.getOrNull() } } }
    val pop = remember { Animatable(1f) }; LaunchedEffect(pic) { if (pic != null) { pop.snapTo(.72f); pop.animateTo(1f, spring(.5f, 500f)) } }; val name = stringResource(R.string.last_photos)
    Box(Modifier.size(58.dp).springy().graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(Ink.raised).tap(name, !locked && !off, onClick).semantics { contentDescription = name }, Alignment.Center) { val p = pic; if (p != null) Image(p, null, Modifier.fillMaxSize().upright(), contentScale = ContentScale.Crop) else Glyph(R.drawable.ic_photo, 24.dp, Ink.faint) }
}

@Composable
private fun TrailChoices(deck: Deck) {
    val s = deck.settings; val sec by s.trailSeconds.flow.collectAsStateWithLifecycle(); val st by s.trailStyle.flow.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Chip(stringResource(R.string.trail_lights), st == TrailStyle.LIGHTS, icon = R.drawable.ic_mode_trails) { s.trailStyle.value = TrailStyle.LIGHTS }; Chip(stringResource(R.string.trail_water), st == TrailStyle.WATER, icon = R.drawable.ic_drop) { s.trailStyle.value = TrailStyle.WATER }; for (n in listOf(2, 4, 8, 15, 30)) Chip("$n s", sec == n) { s.trailSeconds.value = n } }
}

@Composable
private fun DuoChoices(deck: Deck, filming: Boolean) {
    val s = deck.settings; val look by s.duoLook.flow.collectAsStateWithLifecycle(); val files by s.duoFiles.flow.collectAsStateWithLifecycle(); val st by deck.duo.state.collectAsStateWithLifecycle(); if (filming) return
    val pairs = remember { deck.duo.pairs }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (pairs.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp)) { for (p in pairs) Chip(pairName(deck, p), p == st.pair) { s.duoPair.value = "${p.first}+${p.second}" } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp)) { Chip(stringResource(R.string.duo_inset), look == DuoLook.INSET) { s.duoLook.value = DuoLook.INSET }; Chip(stringResource(R.string.duo_stacked), look == DuoLook.STACKED) { s.duoLook.value = DuoLook.STACKED }; Chip(stringResource(R.string.duo_side), look == DuoLook.SIDE) { s.duoLook.value = DuoLook.SIDE }; Chip(stringResource(when (files) { DuoFiles.ONE -> R.string.duo_one; DuoFiles.TWO -> R.string.duo_two; DuoFiles.ALL -> R.string.duo_all }), files != DuoFiles.ONE, icon = R.drawable.ic_mode_video) { s.duoFiles.value = DuoFiles.entries[(files.ordinal + 1) % 3] } }
    }
}
@Composable
private fun pairName(deck: Deck, p: Pair<String, String>): String { val main = deck.rig.main?.mm ?: 24f; @Composable fun one(id: String): String { val c = deck.rig.cam(id) ?: return id; return if (c.front) stringResource(R.string.lens_front) else if (c.mm <= 0 || abs(c.mm / main - 1) < .15f) "1×" else Lenses.label(c.mm / main) + "×" }; return one(p.first) + " + " + one(p.second) }

private enum class Wheel { LENS, LIGHT, ISO, TIME, FOCUS, WHITE }

@Composable
private fun ProWheels(deck: Deck) {
    val h by deck.hand.collectAsStateWithLifecycle(); val ev by deck.ev.collectAsStateWithLifecycle(); val r by deck.engine.reading.collectAsStateWithLifecycle(); val c = deck.lens() ?: return; var open by remember { mutableStateOf<Wheel?>(null) }; val auto = stringResource(R.string.auto_short); val raw by deck.settings.raw.flow.collectAsStateWithLifecycle()
    val whites = listOf(null to auto, 2 to stringResource(R.string.wb_bulb), 3 to stringResource(R.string.wb_tube), 5 to stringResource(R.string.wb_sun), 6 to stringResource(R.string.wb_cloud), 8 to stringResource(R.string.wb_shade))
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
        when (open) {
            Wheel.LENS -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp)) { val now = deck.step.collectAsStateWithLifecycle().value; Chip(auto, now == null || now.camera == deck.rig.main?.id && deck.rig.main?.physical?.isNotEmpty() == true) { deck.auto() }; for (l in deck.rig.lenses) Chip(lensName(deck, l), now?.camera == l.id && now.zoom == 1f && now == deck.eye(l)) { deck.look(l) } }
            Wheel.LIGHT -> Slide((ev - c.evs.lower).toFloat() / (c.evs.upper - c.evs.lower).coerceAtLeast(1)) { deck.ev((c.evs.lower + it * (c.evs.upper - c.evs.lower)).roundToInt()) }
            Wheel.ISO -> Choices(listOf(null) + Exposure.isos(c.isos!!.lower..c.isos.upper), h.iso, { it?.toString() ?: auto }) { deck.hand(h.copy(iso = it)) }
            Wheel.TIME -> Choices(listOf(null) + Exposure.times(c.times!!.lower..c.times.upper), h.time, { it?.let(Exposure::words) ?: auto }) { deck.hand(h.copy(time = it)) }
            Wheel.FOCUS -> Row(verticalAlignment = Alignment.CenterVertically) { Chip(auto, h.focus == null, Modifier.padding(start = 14.dp)) { deck.hand(h.copy(focus = null)) }; Slide(1 - kotlin.math.sqrt((h.focus ?: r.focus) / c.nearest.coerceAtLeast(.1f)).coerceIn(0f, 1f)) { deck.hand(h.copy(focus = (1 - it) * (1 - it) * c.nearest)) } }
            Wheel.WHITE -> Choices(whites.map { it.first }, h.white, { w -> whites.first { it.first == w }.second }) { deck.hand(h.copy(white = it)) }
            null -> Unit
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp), Arrangement.spacedBy(4.dp)) {
            fun flip(w: Wheel) { open = if (open == w) null else w }
            if (deck.rig.lenses.size > 1) Cell(stringResource(R.string.pro_lens), "${c.mm.roundToInt()} mm", open == Wheel.LENS, false) { flip(Wheel.LENS) }
            Cell(stringResource(R.string.pro_light), "%+.1f".format(deck.evStops()), open == Wheel.LIGHT, ev != 0) { flip(Wheel.LIGHT) }
            if (c.manual) { Cell("ISO", "${h.iso ?: r.iso}", open == Wheel.ISO, h.iso != null) { flip(Wheel.ISO) }; Cell(stringResource(R.string.pro_time), Exposure.words(h.time ?: r.time), open == Wheel.TIME, h.time != null) { flip(Wheel.TIME) } }
            if (c.nearest > 0) Cell(stringResource(R.string.pro_focus), (h.focus ?: r.focus).let { if (it < .05f) "∞" else if (it > 1) "${(100 / it).roundToInt()} cm" else "%.1f m".format(1 / it) }, open == Wheel.FOCUS, h.focus != null) { flip(Wheel.FOCUS) }
            Cell(stringResource(R.string.pro_white), whites.first { it.first == h.white }.second, open == Wheel.WHITE, h.white != null) { flip(Wheel.WHITE) }
            if (c.raw) Cell("RAW", if (raw) stringResource(R.string.on) else stringResource(R.string.off), false, raw) { deck.settings.raw.value = !raw }
            if (h != Hand() || ev != 0) Cell(stringResource(R.string.reset), "↺", false, false) { deck.hand(Hand()); deck.release(); open = null }
        }
    }
}
/** What it is, for somebody who does not count in millimetres. */
@Composable private fun lensName(deck: Deck, c: io.github.joynix28.camera.cam.Cam): String { val m = deck.rig.main?.mm ?: 24f; val f = c.mm / m; return stringResource(if (c.front) R.string.lens_front else if (f < .8f) R.string.lens_wide else if (f > 1.4f) R.string.lens_tele else R.string.lens_main) + " ${c.mm.roundToInt()} mm" }
@Composable private fun Cell(name: String, value: String, open: Boolean, set: Boolean, onClick: () -> Unit) = Column(Modifier.widthIn(min = 62.dp).springy(.05f).clip(RoundedCornerShape(14.dp)).background(if (open) Ink.raised else Color.Transparent).tap("$name $value", onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) { Say(name, size = 11, color = Ink.soft, lines = 1); Say(value, size = 14, color = if (set) Ink.sun else Ink.white, weight = FontWeight.SemiBold, lines = 1) }
@Composable private fun <T> Choices(all: List<T>, now: T, name: (T) -> String, set: (T) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp)) { for (x in all) Chip(name(x), x == now) { set(x) } }
@Composable fun Slide(v: Float, modifier: Modifier = Modifier, set: (Float) -> Unit) = Slider(v, set, modifier.padding(horizontal = 20.dp).height(44.dp), colors = SliderDefaults.colors(Ink.sun, Ink.sun, inactiveTrackColor = Ink.raised))

// -------------------------------------------------------------------- what is said

/** One bubble at a time: trouble first, then a code, the voice, the coach, the plain advice. */
@Composable
private fun Bubbles(deck: Deck, mode: Mode, openAi: () -> Unit) {
    val ctx = LocalContext.current; val a by deck.engine.trouble.collectAsStateWithLifecycle(); val b by deck.duo.trouble.collectAsStateWithLifecycle(); val trouble: Trouble? = a ?: b; val code by deck.engine.code.collectAsStateWithLifecycle(); val live by deck.live.state.collectAsStateWithLifecycle(); val said by deck.coach.said.collectAsStateWithLifecycle(); val cp by deck.coach.problem.collectAsStateWithLifecycle(); val coaching by deck.coaching.collectAsStateWithLifecycle(); val tip by deck.tip.collectAsStateWithLifecycle()
    LaunchedEffect(trouble) { if (trouble != null) { delay(4500); deck.engine.trouble.value = null; deck.duo.trouble.value = null } }
    LaunchedEffect(code) { if (code != null) { delay(7000); deck.engine.codeSeen() } }
    data class Said(val key: String, val icon: Int, val text: String, val colour: Color, val button: String?, val act: () -> Unit)
    val say = when {
        trouble != null -> Said("e", R.drawable.ic_info, stringResource(trouble.words), Ink.red, null) {}
        code != null -> { val c = code!!; val web = c.startsWith("http", true); Said("q", R.drawable.ic_qr, c.take(90), Ink.sun, stringResource(if (web) R.string.open else R.string.copy)) { if (web) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c))) } else ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("QR", c)); deck.engine.codeSeen() } }
        live.problem != null -> Said("l", R.drawable.ic_voice, stringResource(live.problem!!.words), Ink.red, if (live.problem == AiProblem.NO_KEY) stringResource(R.string.a_add) else null, openAi)
        live.on -> Said("l", R.drawable.ic_voice, if (!live.connected) stringResource(R.string.live_wait) else live.said.ifBlank { stringResource(R.string.live_ready) }, Ink.mint, stringResource(R.string.stop)) { deck.talk() }
        coaching && cp != null -> Said("c", R.drawable.ic_coach, stringResource(cp!!.words), Ink.red, if (cp == AiProblem.NO_KEY) stringResource(R.string.a_add) else null, openAi)
        coaching -> { val c = said; val m = c?.mode?.takeIf { it != mode }; Said("c", R.drawable.ic_coach, (c?.score?.let { "$it/10  " } ?: "") + (c?.text ?: stringResource(R.string.coach_wait)), Ink.mint, m?.let { stringResource(it.title) }) { m?.let(deck::mode) } }
        tip != null -> { val m = tip!!.mode?.takeIf { it != mode }; Said("t", m?.icon ?: R.drawable.ic_coach, stringResource(tip!!.words), Ink.sun, m?.let { stringResource(it.title) }) { m?.let(deck::mode) } }
        else -> null
    }
    AnimatedContent(say, transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith (fadeOut() + slideOutVertically { it / 2 }) }, contentKey = { it?.key }, label = "bubble") { s ->
        if (s != null) Row(Modifier.padding(horizontal = 18.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xD915161A)).padding(start = 14.dp, end = if (s.button == null) 16.dp else 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(s.icon, 20.dp, s.colour); Spacer(Modifier.width(10.dp)); Say(s.text, Modifier.weight(1f, false).padding(vertical = 4.dp), 15, weight = FontWeight.Medium, lines = 4)
            s.button?.let { t -> Spacer(Modifier.width(10.dp)); Box(Modifier.height(36.dp).springy(.06f).clip(CircleShape).background(s.colour).tap(t, onClick = s.act).padding(horizontal = 14.dp), Alignment.Center) { Say(t, size = 14, color = Ink.black, weight = FontWeight.Bold, lines = 1) } }
        }
    }
}

/** What the mode is for, for a moment, when it is chosen. */
@Composable
private fun Hint(mode: Mode, here: Boolean) {
    var up by remember { mutableStateOf(false) }; var first by remember { mutableStateOf(true) }; LaunchedEffect(mode) { if (first && mode == Mode.AUTO) { first = false; return@LaunchedEffect }; first = false; up = true; delay(2600); up = false }
    Box(Modifier.fillMaxSize().padding(bottom = 60.dp), Alignment.Center) { AnimatedVisibility(up && here, enter = fadeIn() + scaleIn(initialScale = .9f), exit = fadeOut() + scaleOut(targetScale = .95f)) { Column(Modifier.upright().widthIn(max = 280.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xB3000000)).padding(22.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Glyph(mode.icon, 34.dp, Ink.sun); Say(stringResource(mode.title), size = 20, weight = FontWeight.Bold); Say(stringResource(mode.about), size = 15, color = Ink.soft, style = androidx.compose.ui.text.TextStyle(textAlign = TextAlign.Center)) } } }
}

@Composable
private fun Count(deck: Deck) { val n by deck.countdown.collectAsStateWithLifecycle(); if (n > 0) Box(Modifier.fillMaxSize().padding(bottom = 160.dp), Alignment.Center) { val a = remember(n) { Animatable(1.4f) }; LaunchedEffect(n) { a.animateTo(1f, spring(.5f, 300f)) }; Say("$n", Modifier.upright().graphicsLayer { scaleX = a.value; scaleY = a.value }, 130, Ink.white, FontWeight.Bold, style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 30f))) } }

@Composable
fun Working(text: String) = Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }, Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { androidx.compose.material3.CircularProgressIndicator(color = Ink.sun); Spacer(Modifier.height(18.dp)); Say(text, size = 17, weight = FontWeight.Medium) } }

@Composable
private fun Refused(deck: Deck) = Box(Modifier.fillMaxSize().padding(bottom = 230.dp), Alignment.Center) { Column(Modifier.padding(30.dp).clip(RoundedCornerShape(26.dp)).background(Ink.panel).padding(22.dp), Arrangement.spacedBy(12.dp)) { Say(stringResource(R.string.duo_refused_title), size = 19, weight = FontWeight.Bold); Say(stringResource(R.string.duo_refused), color = Ink.soft) } }

/** In front, the screen is the lamp. */
@Composable
private fun FrontLight(on: Boolean) {
    val act = LocalActivity.current; DisposableEffect(on) { val w = act?.window; if (on) w?.let { it.attributes = it.attributes.apply { screenBrightness = 1f } }; onDispose { w?.let { it.attributes = it.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } } } }
    if (on) Canvas(Modifier.fillMaxSize()) { val t = 30.dp.toPx(); drawRoundRect(Color(0xFFFFF1DC), Offset(t / 2, t / 2), Size(size.width - t, size.height - t), CornerRadius(40.dp.toPx()), Stroke(t)) }
}

@Composable
private fun ModesSheet(deck: Deck, mode: Mode, close: () -> Unit) = ModalBottomSheet(close, containerColor = Ink.panel) {
    Column(Modifier.padding(horizontal = 18.dp).navigationBarsPadding().verticalScrollable(), Arrangement.spacedBy(4.dp)) { for (m in Mode.order(deck.settings.order.value).filter(deck::can)) Row(Modifier.fillMaxWidth().springy(.02f).clip(RoundedCornerShape(18.dp)).background(if (m == mode) Ink.raised else Color.Transparent).tap(stringResource(m.title)) { deck.mode(m); close() }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(m.icon, 26.dp, Ink.sun); Spacer(Modifier.width(16.dp)); Column { Say(stringResource(m.title), size = 16, weight = FontWeight.SemiBold); Say(stringResource(m.about), size = 14, color = Ink.soft) } } }
}
@Composable fun Modifier.verticalScrollable(): Modifier = verticalScroll(rememberScrollState())

/** The coach and the voice. */
@Composable
private fun AiSheet(deck: Deck, close: () -> Unit) {
    val s = deck.settings; val n by deck.keys.count.collectAsStateWithLifecycle(); val agreed by s.aiAgreed.flow.collectAsStateWithLifecycle(); val coaching by deck.coaching.collectAsStateWithLifecycle(); val live by deck.live.state.collectAsStateWithLifecycle(); val tips by s.tips.flow.collectAsStateWithLifecycle()
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) { deck.talk(); close() } }
    ModalBottomSheet(close, containerColor = Ink.panel) {
        Column(Modifier.padding(horizontal = 22.dp).navigationBarsPadding().padding(bottom = 18.dp), Arrangement.spacedBy(16.dp)) {
            Say(stringResource(R.string.ai_title), size = 24, weight = FontWeight.Bold)
            Switchable(stringResource(R.string.tips_title), stringResource(R.string.tips_text), tips) { s.tips.value = it }
            if (n == 0) KeyBox(deck)
            else if (!agreed) { Say(stringResource(R.string.ai_consent), color = Ink.soft); BigButton(stringResource(R.string.ai_agree), Modifier.fillMaxWidth(), R.drawable.ic_check, colour = Ink.mint) { s.aiAgreed.value = true } }
            else {
                Switchable(stringResource(R.string.coach_title), stringResource(R.string.coach_text), coaching) { if (live.on) deck.talk(); deck.coaching.value = it; if (it) close() }
                BigButton(stringResource(if (live.on) R.string.live_stop else R.string.live_start), Modifier.fillMaxWidth(), R.drawable.ic_voice, colour = Ink.mint) { if (live.on) deck.talk() else if (deck.allowed(Manifest.permission.RECORD_AUDIO)) { deck.talk(); close() } else mic.launch(Manifest.permission.RECORD_AUDIO) }
                Say(stringResource(R.string.live_text), size = 14, color = Ink.soft)
            }
        }
    }
}
