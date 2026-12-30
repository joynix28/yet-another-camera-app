// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.ai.AiException
import io.github.joynix28.camera.ai.AiProblem
import io.github.joynix28.camera.ai.Task
import io.github.joynix28.camera.save.Facts
import io.github.joynix28.camera.save.Shotted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** Reads a picture, upright, no larger than asked. */
fun read(ctx: Context, u: Uri, most: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, u)) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val m = maxOf(i.size.width, i.size.height); if (m > most) { val k = most / m.toFloat(); d.setTargetSize((i.size.width * k).toInt(), (i.size.height * k).toInt()) } }

@Composable
fun ReviewScreen(deck: Deck, back: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var again by remember { mutableStateOf(0) }; val all by produceState<List<Shotted>?>(null, again) { value = withContext(Dispatchers.IO) { deck.store.list() } }
    var touch by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }; val redoing by deck.redoing.collectAsStateWithLifecycle(); LaunchedEffect(redoing == null) { if (redoing == null) again++ }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) touch = u to (ctx.contentResolver.getType(u)?.startsWith("video") == true) }
    var ai by remember { mutableStateOf<Shotted?>(null) }; var sphere by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Ink.black).tap {}) {
        val l = all; if (l == null) return@Box
        if (l.isEmpty()) { Column(Modifier.align(Alignment.Center).padding(40.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { Glyph(R.drawable.ic_photo, 44.dp, Ink.faint); Say(stringResource(R.string.no_photos), size = 17, color = Ink.soft) } }
        val pager = rememberPagerState { l.size }; val now = l.getOrNull(pager.currentPage); LaunchedEffect(pager.currentPage) { sphere = false; sure = false }
        HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 14.dp, key = { l[it].uri.toString() }, userScrollEnabled = !sphere) { i -> Shown(l[i], sphere && i == pager.currentPage) }
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))).statusBarsPadding().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_back, stringResource(R.string.back), turns = false, onClick = back)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) { if (now != null) { Say(android.text.format.DateUtils.formatDateTime(ctx, now.time, android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_ABBREV_ALL or android.text.format.DateUtils.FORMAT_NO_YEAR), size = 14, weight = FontWeight.SemiBold, lines = 1); Say("${pager.currentPage + 1} / ${l.size}", size = 12, color = Ink.soft, lines = 1) } }
            Chip(stringResource(R.string.rt_other), false, icon = R.drawable.ic_photo) { pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
            if (now != null) RoundButton(R.drawable.ic_open, stringResource(R.string.open_gallery), turns = false) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(now.uri, if (now.film) "video/*" else "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }
        }
        if (now != null) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val about by produceState("", now.uri) { value = ""; value = withContext(Dispatchers.IO) { about(deck, now) } }
            Say(about, Modifier.padding(bottom = 8.dp), 12, Ink.soft, lines = 1)
            Row(Modifier.fillMaxWidth()) {
                if (now.sphere) Act(R.drawable.ic_globe, stringResource(if (sphere) R.string.see_flat else R.string.see_sphere), if (sphere) Ink.sun else Ink.white) { sphere = !sphere }
                if (!now.sphere) Act(R.drawable.ic_palette, stringResource(R.string.effects), Ink.sun) { touch = now.uri to now.film }
                if (!now.film) Act(R.drawable.ic_wand, stringResource(R.string.ai_edit), Ink.mint) { ai = now }
                Act(R.drawable.ic_share, stringResource(R.string.share)) { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(if (now.film) "video/*" else "image/*").putExtra(Intent.EXTRA_STREAM, now.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
                Act(R.drawable.ic_trash, stringResource(if (sure) R.string.delete_sure else R.string.delete), if (sure) Ink.red else Ink.white) { if (!sure) sure = true else scope.launch { withContext(Dispatchers.IO) { deck.store.delete(now.uri) }; sure = false; again++ } }
            }
        }
    }
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 70.dp), Alignment.TopCenter) { Redoing(deck, Modifier) }
    touch?.let { (u, f) -> RetouchScreen(deck, u, f, { touch = null }) { again++ } }
    ai?.let { x -> EditSheet(deck, x, { ai = null }) { again++ } }
}

/** What can be done with the picture: all in sight, whatever the language. */
@Composable
private fun RowScope.Act(icon: Int, name: String, colour: Color = Ink.white, onClick: () -> Unit) = Column(Modifier.weight(1f).springy(.05f).clip(RoundedCornerShape(16.dp)).tap(name, onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Glyph(icon, 24.dp, colour); Spacer(Modifier.height(6.dp)); Say(name, size = 12, color = colour, weight = FontWeight.SemiBold, lines = 1) }

/** Its size, then how it was taken. */
private fun about(deck: Deck, x: Shotted): String = runCatching {
    val points = x.w.toLong() * x.h; val size = if (points <= 0) null else if (x.film) "${maxOf(x.w, x.h)} × ${minOf(x.w, x.h)}" else if (points < 950_000) "${x.w} × ${x.h}" else (points / 1e6).let { if (it < 9.95) "%.1f MP".format(it) else "${it.roundToInt()} MP" }
    listOfNotNull(size, if (x.film) null else io.github.joynix28.camera.save.Borders.numbers(deck.redo.facts(x.uri, x.time)).takeIf { it.isNotEmpty() }).joinToString("   ")
}.getOrDefault("")

@Composable
private fun Shown(x: Shotted, sphere: Boolean) {
    val ctx = LocalContext.current
    val b by produceState<Bitmap?>(null, x.uri) { value = withContext(Dispatchers.IO) { runCatching { if (x.film) ctx.contentResolver.loadThumbnail(x.uri, android.util.Size(1080, 1920), null) else read(ctx, x.uri, if (x.sphere) 4096 else 2560) }.getOrNull() } }
    val p = b; if (p == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Ink.sun) }; return }
    if (sphere) { SphereView(p, Modifier.fillMaxSize()); return }
    var zoom by remember { mutableFloatStateOf(1f) }; var off by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().pointerInput(x.uri) { detectTapGestures(onDoubleTap = { if (zoom > 1.1f) { zoom = 1f; off = Offset.Zero } else zoom = 2.6f }, onTap = { if (x.film) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(x.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }) }
        .pointerInput(x.uri) { awaitEachGesture { awaitFirstDown(false); do { val e = awaitPointerEvent(); if (e.changes.count { it.pressed } > 1 || zoom > 1.02f) { zoom = (zoom * e.calculateZoom()).coerceIn(1f, 8f); val m = Offset(size.width * (zoom - 1) / 2, size.height * (zoom - 1) / 2); val o = off + e.calculatePan(); off = Offset(o.x.coerceIn(-m.x, m.x), o.y.coerceIn(-m.y, m.y)); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed }); if (zoom < 1.05f) { zoom = 1f; off = Offset.Zero } } }, Alignment.Center) {
        Image(p.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = off.x; translationY = off.y }, contentScale = ContentScale.Fit)
        if (x.film) RoundButton(R.drawable.ic_play, stringResource(R.string.play), size = 76.dp, turns = false) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(x.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }
    }
}

private class Wish(val icon: Int, val name: Int, val order: String)
/** Pictures: Gemini draws a new one. The people must stay themselves. */
private val edits = listOf(
    Wish(R.drawable.ic_sharp, R.string.w_better, "Improve this photo as a professional photo editor would: balanced light, natural colours, clean noise, a little more depth. Keep the scene and framing exactly as they are."),
    Wish(R.drawable.ic_eraser, R.string.w_people, "Remove the passers-by, clutter and distracting objects in the background, and fill in naturally what was behind them. Keep the main subject exactly as it is."),
    Wish(R.drawable.ic_sun, R.string.w_light, "Relight this photo with soft, warm golden-hour light coming from the side. Keep everything else identical."),
    Wish(R.drawable.ic_cloud, R.string.w_sky, "Replace the dull sky with a beautiful natural sky with light clouds, and match the light of the scene to it. Keep everything else identical."),
    Wish(R.drawable.ic_focus, R.string.w_sharp, "Restore this photo: remove blur, noise and compression, recover natural detail. Do not invent text or change faces."),
    Wish(R.drawable.ic_drop, R.string.w_reflect, "Remove the reflections, glare, dust and stains from this photo. Keep everything else identical."),
)
/** Words: free of charge with a free key. */
private val questions = listOf(
    Wish(R.drawable.ic_star, R.string.w_critic, "Look at this photo as a kind photography teacher talking to a beginner. In at most 5 short lines: what works, what to do better next time, and which phone camera setting or position would have helped. No jargon."),
    Wish(R.drawable.ic_info, R.string.w_what, "Tell what is in this photo: name the place, plant, animal, dish, object or monument if you can recognise it, and two or three useful facts. Say so when you are not sure. Do not identify people."),
    Wish(R.drawable.ic_text, R.string.w_read, "Copy out all the text visible in this photo, exactly, keeping its lines. Nothing else."),
    Wish(R.drawable.ic_translate, R.string.w_translate, "Translate all the text visible in this photo. Give only the translation, keeping the layout of the lines."),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditSheet(deck: Deck, x: Shotted, close: () -> Unit, done: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val n by deck.keys.count.collectAsStateWithLifecycle(); val agreed by deck.settings.aiAgreed.flow.collectAsStateWithLifecycle()
    var own by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<Pair<AiProblem, String>?>(null) }; var words by remember { mutableStateOf<String?>(null) }; var made by remember { mutableStateOf<ByteArray?>(null) }; var before by remember { mutableStateOf(false) }
    val lang = if (java.util.Locale.getDefault().language == "fr") "French" else "English"
    fun go(order: String, picture: Boolean) { if (busy) return; busy = true; problem = null; words = null; made = null
        scope.launch { try {
            val jpeg = withContext(Dispatchers.IO) { ByteArrayOutputStream().also { read(ctx, x.uri, if (picture) 2048 else 1536).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
            if (picture) made = deck.gemini.ask(Task.IMAGE, "$order\nThe people in the photo must keep exactly their own faces, bodies and expressions. Photorealistic. Same framing and proportions.", listOf(jpeg)).image
            else words = deck.gemini.ask(Task.THINK, "$order\nAnswer in $lang, plain text without Markdown.", listOf(jpeg)).text
        } catch (e: AiException) { problem = e.problem to (e.message ?: "") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { problem = AiProblem.FAILED to (e.message ?: "") } finally { busy = false } }
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 18.dp), Arrangement.spacedBy(14.dp)) {
            Say(stringResource(R.string.ai_edit), size = 24, weight = FontWeight.Bold)
            if (n == 0) { KeyBox(deck); return@Column }
            if (!agreed) { Say(stringResource(R.string.ai_consent), color = Ink.soft); BigButton(stringResource(R.string.ai_agree), Modifier.fillMaxWidth(), R.drawable.ic_check, colour = Ink.mint) { deck.settings.aiAgreed.value = true }; return@Column }
            made?.let { m ->
                val new = remember(m) { runCatching { android.graphics.BitmapFactory.decodeByteArray(m, 0, m.size) }.getOrNull() }; val old by produceState<Bitmap?>(null, x.uri) { value = withContext(Dispatchers.IO) { runCatching { read(ctx, x.uri, 1280) }.getOrNull() } }
                if (new != null) { Image((if (before) old ?: new else new).asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(18.dp)).pointerInput(Unit) { detectTapGestures(onPress = { before = true; tryAwaitRelease(); before = false }) }, contentScale = ContentScale.Fit); Say(stringResource(R.string.hold_before), size = 13, color = Ink.soft)
                    BigButton(stringResource(R.string.keep_new), Modifier.fillMaxWidth(), R.drawable.ic_check, colour = Ink.mint) { scope.launch { withContext(Dispatchers.IO) { val t = System.currentTimeMillis(); runCatching { deck.store.bitmap(new, deck.store.name("IMG_", t, "_AI"), 95, Facts(t, note = "Edited with Google Gemini")) } }; done(); close() } } }
            }
            words?.let { t -> SelectionContainer { Say(t, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.raised).padding(16.dp), 16) }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip(stringResource(R.string.copy), false) { ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("text", t)) } } }
            problem?.let { (p, d) -> Say(stringResource(p.words), color = Ink.red); if (d.isNotBlank()) Say(d, size = 12, color = Ink.faint, lines = 4) }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = Ink.mint); Spacer(Modifier.width(16.dp)); Say(stringResource(R.string.ai_working), color = Ink.soft) }
            else {
                Say(stringResource(R.string.ask_words), size = 14, color = Ink.soft, weight = FontWeight.Medium); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (w in questions) Chip(stringResource(w.name), false, icon = w.icon) { go(w.order, false) } }
                Say(stringResource(R.string.ask_picture), size = 14, color = Ink.soft, weight = FontWeight.Medium); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (w in edits) Chip(stringResource(w.name), false, icon = w.icon) { go(w.order, true) } }
                OutlinedTextField(own, { own = it }, Modifier.fillMaxWidth(), label = { Say(stringResource(R.string.own_wish), size = 14, color = Ink.soft) }, shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ink.mint, cursorColor = Ink.mint, unfocusedBorderColor = Ink.line), trailingIcon = { if (own.isNotBlank()) RoundButton(R.drawable.ic_send, stringResource(R.string.send), size = 44.dp, tint = Ink.mint, back = Ink.panel, turns = false) { go(own, true) } })
            }
        }
    }
}
