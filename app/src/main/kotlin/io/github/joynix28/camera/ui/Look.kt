// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Ink {
    val black = Color(0xFF000000); val panel = Color(0xFF15161A); val raised = Color(0xFF202228); val line = Color(0x1FFFFFFF)
    val white = Color(0xFFF7F5F0); val soft = Color(0xB3F7F5F0); val faint = Color(0x73F7F5F0)
    /** The user's own choices, in the colour the user chose. */ var sun by mutableStateOf(Color(0xFFFFB547))
    val accents = listOf(0xFFFFB547, 0xFFFF7A45, 0xFFFF6B9D, 0xFFB79CFF, 0xFF6FB6FF, 0xFF7BE07B, 0xFFF7F5F0).map { Color(it) }
    /** What the machine says. */ val mint = Color(0xFF7CF5C4)
    val red = Color(0xFFFF453A); val glass = Color(0x66000000)
}

@Composable
fun CameraTheme(content: @Composable () -> Unit) = MaterialTheme(darkColorScheme(primary = Ink.sun, onPrimary = Ink.black, secondary = Ink.mint, background = Ink.black, surface = Ink.panel, surfaceContainer = Ink.panel, surfaceContainerHigh = Ink.raised, surfaceContainerLow = Ink.panel, onSurface = Ink.white, onSurfaceVariant = Ink.soft, onBackground = Ink.white, outline = Ink.line, error = Ink.red), content = content)

/** How the phone is held, in degrees: what is written turns with it, the screen does not. */
val LocalTurn = compositionLocalOf { 0 }

/** Always by the shortest way. */
@Composable
fun Modifier.upright(): Modifier {
    val turn = LocalTurn.current; var goal by remember { mutableFloatStateOf(-turn.toFloat()) }
    LaunchedEffect(turn) { val d = ((-turn - goal) % 360 + 540) % 360 - 180; goal += d }
    val a by animateFloatAsState(goal, spring(dampingRatio = .75f, stiffness = 260f), label = "upright"); return graphicsLayer { rotationZ = a }
}

/** Gives way under the finger at the instant it lands. */
@Composable
fun Modifier.springy(depth: Float = .1f): Modifier {
    val push = remember { Animatable(0f) }; var down by remember { mutableStateOf(false) }
    LaunchedEffect(down) { push.animateTo(if (down) 1f else 0f, if (down) spring(.8f, 2600f) else spring(.45f, 480f)) }
    return pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false, PointerEventPass.Initial); down = true; try { do { val e = awaitPointerEvent(PointerEventPass.Final) } while (e.changes.any { it.pressed }) } finally { down = false } } }.graphicsLayer { val k = 1 - depth * push.value; scaleX = k; scaleY = k }
}

@Composable
fun Modifier.tap(label: String? = null, enabled: Boolean = true, onClick: () -> Unit): Modifier = clickable(remember { MutableInteractionSource() }, null, enabled, label, Role.Button, onClick)

@Composable
fun Glyph(@DrawableRes id: Int, size: Dp = 24.dp, tint: Color = Ink.white, modifier: Modifier = Modifier) = Icon(painterResource(id), null, modifier.size(size), tint)

/** A round button with a picture. [label] is read aloud. */
@Composable
fun RoundButton(@DrawableRes id: Int, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, tint: Color = Ink.white, back: Color = Ink.glass, turns: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.size(size).springy().clip(CircleShape).background(back).tap(label, enabled, onClick).semantics { contentDescription = label }, Alignment.Center) { Glyph(id, size * .46f, if (enabled) tint else Ink.faint, if (turns) Modifier.upright() else Modifier) }

@Composable
fun Say(text: String, modifier: Modifier = Modifier, size: Int = 15, color: Color = Ink.white, weight: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, style: TextStyle = TextStyle(lineHeight = (size * 1.36f).sp)) = Text(text, modifier, color, fontSize = size.sp, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style)

/** In a row that scrolls, the choice that is made comes into sight, with a piece of its neighbour. */
@Composable
internal fun Modifier.follow(on: Boolean): Modifier {
    val r = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }; var s by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }; val more = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.toPx() }
    androidx.compose.runtime.LaunchedEffect(on, s) { if (on && s.width > 0) r.bringIntoView(androidx.compose.ui.geometry.Rect(-more, 0f, s.width + more, s.height.toFloat())) }
    return bringIntoViewRequester(r).onSizeChanged { s = it }
}

@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, colour: Color = Ink.sun, onClick: () -> Unit) =
    Row(modifier.springy(.05f).height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (on) colour else Ink.raised).tap(text, onClick = onClick).padding(horizontal = 16.dp).semantics { role = Role.Button }, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Glyph(icon, 18.dp, if (on) Ink.black else Ink.white); Spacer(Modifier.width(8.dp)) }
        Say(text, size = 14, color = if (on) Ink.black else Ink.white, weight = FontWeight.Medium, lines = 1)
    }

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, strong: Boolean = true, colour: Color = Ink.sun, enabled: Boolean = true, onClick: () -> Unit) =
    Row(modifier.springy(.04f).height(54.dp).clip(RoundedCornerShape(27.dp)).background(if (strong) (if (enabled) colour else Ink.raised) else Color.Transparent).then(if (strong) Modifier else Modifier.border(1.dp, Ink.line, RoundedCornerShape(27.dp))).tap(text, enabled, onClick).padding(horizontal = 22.dp), androidx.compose.foundation.layout.Arrangement.Center, Alignment.CenterVertically) {
        val c = if (strong && enabled) Ink.black else if (enabled) Ink.white else Ink.faint
        if (icon != null) { Glyph(icon, 20.dp, c); Spacer(Modifier.width(10.dp)) }; Say(text, size = 16, color = c, weight = FontWeight.SemiBold, lines = 1)
    }
