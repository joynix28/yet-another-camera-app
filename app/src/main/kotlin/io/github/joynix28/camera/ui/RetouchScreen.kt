// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.core.Dress
import io.github.joynix28.camera.core.PhotoFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The effects of the viewfinder on a photo or a film that is already there. The first one is never touched. */
@Composable
internal fun RetouchScreen(deck: Deck, u: Uri, film: Boolean, close: () -> Unit, done: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val d = remember(u) { Dress.fresh() }; var tab by remember { mutableStateOf(Tab.STYLE) }; var before by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf(false) }
    val base by produceState<Bitmap?>(null, u) { value = withContext(Dispatchers.IO) { runCatching { if (film) deck.redo.still(u, 1280) else read(ctx, u, 1440) }.getOrNull() }.also { wrong = it == null } }
    val small = remember(base) { base?.let { b -> val k = 128f / maxOf(b.width, b.height); Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(16), (b.height * k).toInt().coerceAtLeast(16), true) } }
    val facts by produceState(io.github.joynix28.camera.save.Facts(), u) { value = withContext(Dispatchers.IO) { deck.redo.facts(u, System.currentTimeMillis()) } }
    // The same lab as for the real one, on a small copy: what is seen is what will be saved.
    val shown by produceState<Bitmap?>(null, base, facts) { val b = base ?: return@produceState; merge(*(d.all + deck.settings.signature).map { s -> s.flow.map { } }.toTypedArray()).collectLatest { delay(24); value = if (d.bare) b else withContext(Dispatchers.Default) { runCatching { deck.redo.taste(b, deck.paint(d, true), if (film) io.github.joynix28.camera.core.Border.NONE else d.border.value, facts, deck.settings.signature.value) }.getOrDefault(b) } } }
    BackHandler { if (!busy) close() }
    Column(Modifier.fillMaxSize().background(Ink.black).tap {}.statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_back, stringResource(R.string.back), turns = false) { if (!busy) close() }; Say(stringResource(R.string.hold_before), size = 12, color = Ink.faint)
            Chip(stringResource(R.string.rt_save), true, icon = R.drawable.ic_check) { if (busy || base == null) return@Chip; if (d.bare) { close(); return@Chip }; busy = true
                scope.launch { val b = deck.paint(d, true)
                    if (film) { deck.again(u, b, false); close() }
                    else { val ok = withContext(Dispatchers.IO) { runCatching { deck.redo.photo(u, b, deck.settings.quality.value, deck.settings.format.value == PhotoFormat.ULTRA_HDR, d.border.value, deck.settings.signature.value) }.onSuccess(deck.engine::saved).onFailure { io.github.joynix28.camera.cam.Journal.note("! retouch", it) }.isSuccess }; busy = false; if (ok) { done(); close() } else android.widget.Toast.makeText(ctx, R.string.e_save, android.widget.Toast.LENGTH_LONG).show() } } }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(18.dp)).pointerInput(Unit) { detectTapGestures(onPress = { before = true; tryAwaitRelease(); before = false }) }, Alignment.Center) {
            val p = if (before) base else shown ?: base; if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else if (wrong) Say(stringResource(R.string.rt_wrong), color = Ink.soft) else CircularProgressIndicator(color = Ink.sun)
            if (busy) Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Ink.panel).padding(22.dp)) { CircularProgressIndicator(color = Ink.sun) }
        }
        if (film) Say(stringResource(R.string.rt_film), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), 12, Ink.soft)
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(12.dp)) { Tabs(Tab.entries.filter { !film || it != Tab.FRAME }, tab, Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { tab = it }; Box(Modifier.fillMaxWidth().height(208.dp)) { Wardrobe(deck, d, tab, small, null, if (film) null else base) } }
    }
}

/** A film is being painted again: how far it is, wherever one looks. */
@Composable
internal fun Redoing(deck: Deck, modifier: Modifier) { val p by deck.redoing.collectAsStateWithLifecycle(); val v = p ?: return
    Row(modifier.clip(RoundedCornerShape(20.dp)).background(Ink.panel).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { CircularProgressIndicator({ v }, color = Ink.sun, trackColor = Ink.raised, modifier = Modifier.height(24.dp)); Say(stringResource(R.string.rt_going, (v * 100).toInt()), size = 14, weight = FontWeight.Medium); RoundButton(R.drawable.ic_close, stringResource(R.string.cancel), size = 36.dp, tint = Ink.soft, back = Ink.panel, turns = false) { deck.redoStop() } } }
