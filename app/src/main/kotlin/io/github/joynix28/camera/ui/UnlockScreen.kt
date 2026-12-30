// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.hunt.Find
import io.github.joynix28.camera.hunt.Gain
import io.github.joynix28.camera.hunt.Hunt
import io.github.joynix28.camera.hunt.Shell
import kotlinx.coroutines.launch

/** The maker's finishes, in words. What is only a number stays one. */
@Composable
private fun finish(key: String): Pair<String, String> { val n = key.substringAfter('.', ""); return when (key.substringBefore('.')) {
    "style" -> stringResource(R.string.x_style, maker, n) to stringResource(R.string.x_style_text); "log" -> "LOG" to stringResource(R.string.x_log_text); "movie" -> stringResource(R.string.x_movie) to stringResource(R.string.x_movie_text)
    "cinelook" -> "Cinelook" to stringResource(R.string.x_movie_text); "vhdr" -> stringResource(R.string.x_vhdr) to stringResource(R.string.x_vhdr_text); "night" -> stringResource(R.string.x_night) to stringResource(R.string.x_night_text)
    else -> stringResource(R.string.x_filter, n) to stringResource(R.string.x_filter_text) } }
@Composable
private fun named(g: Hunt.Goal?): String = if (g == null) stringResource(R.string.x_begin) else if (g.gain == Gain.SWITCH) (if (g.key == "filter") stringResource(R.string.x_filters) else finish(g.key).first) else listOfNotNull(g.label, g.lens).joinToString(" · ")

/** Looks for what the phone hides, shows what was found, and lets the user turn it on. Shizuku helps, and is not needed. */
@Composable
internal fun Unlock(deck: Deck) {
    val h by deck.hunt.state.collectAsStateWithLifecycle(); val finds by deck.hunt.finds.collectAsStateWithLifecycle(); val step by deck.shell.step.collectAsStateWithLifecycle(); val learning by deck.hunt.learning.collectAsStateWithLifecycle()
    val ctx = LocalContext.current; val uri = LocalUriHandler.current; val scope = rememberCoroutineScope(); var said by remember { mutableStateOf<Int?>(null) }; val own = remember { ctx.packageManager.getLaunchIntentForPackage("com.android.camera") }
    // Back from Shizuku or from the maker's app: what changed there is looked at again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { deck.shell.look(); if (learning) scope.launch { val n = deck.hunt.learned() ?: return@launch; said = if (n > 0) R.string.x_learnt else R.string.x_learnt_none; if (n > 0) deck.hunt.start() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 30.dp), Arrangement.spacedBy(12.dp)) {
        Say(stringResource(R.string.x_text), Modifier.padding(horizontal = 6.dp), color = Ink.soft)
        if (h.running) Part(R.string.x_going) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Say(named(h.what), size = 17, weight = FontWeight.SemiBold, color = Ink.sun, lines = 1); Say("${h.step} / ${h.steps}", size = 14, color = Ink.soft) }
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Ink.raised)) { Box(Modifier.fillMaxWidth(if (h.steps == 0) 0f else (h.step / h.steps.toFloat()).coerceIn(0f, 1f)).fillMaxHeight().background(Ink.sun)) }
            for (l in h.lines.filter { it.good }) Found(l.what, l.more); Say(stringResource(R.string.x_hold), size = 14, color = Ink.soft); BigButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), strong = false) { deck.hunt.stop() }
        } else {
            BigButton(stringResource(if (deck.hunt.ever) R.string.x_again else R.string.x_go), Modifier.fillMaxWidth(), R.drawable.ic_scope) { said = null; deck.hunt.start() }
            Say(stringResource(if (h.stuck) R.string.x_stuck else R.string.x_warn), Modifier.padding(horizontal = 6.dp), 14, if (h.stuck) Ink.red else Ink.soft)
            if (h.done && finds.isEmpty()) Say(stringResource(R.string.x_nothing), Modifier.padding(horizontal = 6.dp), 15, Ink.sun)
        }
        said?.let { Say(stringResource(it), Modifier.padding(horizontal = 6.dp), 15, if (it == R.string.x_learnt) Ink.mint else Ink.sun) }
        val made = finds.filter { it.gain != Gain.SWITCH }; val sets = finds.filter { it.gain == Gain.SWITCH }
        if (made.isNotEmpty()) Part(R.string.x_found) { for (f in made) Found(words(deck, f), f.note); Say(stringResource(R.string.x_found_text), size = 13, color = Ink.faint) }
        if (sets.isNotEmpty()) Part(R.string.x_sets) { val on by deck.settings.extras.flow.collectAsStateWithLifecycle(); Say(stringResource(R.string.x_sets_text), size = 14, color = Ink.soft)
            for (f in sets) { val (t, d) = finish(f.key); val kind = f.key.substringBefore('.'); Switchable(t, d, f.key in on) { yes -> deck.settings.extras.value = if (yes) on.filter { it.substringBefore('.') != kind }.toSet() + f.key else on - f.key } } }
        Part(R.string.x_shizuku) {
            Say(stringResource(R.string.x_shizuku_text, maker), size = 14, color = Ink.soft)
            when (step) {
                Shell.Step.ABSENT -> { Say(stringResource(R.string.x_absent), size = 14); BigButton(stringResource(R.string.x_get), Modifier.fillMaxWidth(), R.drawable.ic_open, strong = false) { uri.openUri(Shell.GET) } }
                Shell.Step.ASLEEP -> { Say(stringResource(R.string.x_asleep), size = 14); BigButton(stringResource(R.string.x_open), Modifier.fillMaxWidth(), R.drawable.ic_open, strong = false) { deck.shell.openIt() } }
                Shell.Step.ASK -> BigButton(stringResource(R.string.x_allow), Modifier.fillMaxWidth(), R.drawable.ic_check) { deck.shell.ask() }
                Shell.Step.NO -> { Say(stringResource(R.string.x_no), size = 14, color = Ink.sun); BigButton(stringResource(R.string.x_open), Modifier.fillMaxWidth(), R.drawable.ic_open, strong = false) { deck.shell.openIt() } }
                Shell.Step.READY -> { Row(verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_check, 18.dp, Ink.mint); Spacer(Modifier.width(10.dp)); Say(stringResource(R.string.x_ready), size = 15, color = Ink.mint) }
                    if (own != null && !h.running) { Say(stringResource(R.string.x_learn_text, maker), size = 14, color = Ink.soft); BigButton(stringResource(R.string.x_learn, maker), Modifier.fillMaxWidth(), R.drawable.ic_scope) { scope.launch { if (deck.hunt.learn()) ctx.startActivity(own.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) else said = R.string.x_helper } } } }
            }
        }
        if (deck.hunt.ever && !h.running) BigButton(stringResource(R.string.report_share), Modifier.fillMaxWidth(), R.drawable.ic_share, strong = false) { scope.launch { sendReport(ctx, deck) } }
    }
    LaunchedEffect(Unit) { deck.shell.look() }
}
@Composable private fun Found(t: String, more: String) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_check, 18.dp, Ink.mint); Spacer(Modifier.width(12.dp)); Say(t, Modifier.weight(1f), 15, weight = FontWeight.SemiBold, lines = 1); Say(more, size = 13, color = Ink.soft, lines = 1) }
private fun words(deck: Deck, f: Find): String { val c = deck.rig.cam(f.lens); val m = deck.rig.main; val l = if (c == null || m == null || c.id == m.id) null else if (c.front) "selfie" else io.github.joynix28.camera.core.Lenses.label(c.mm / m.mm) + "×"
    return listOfNotNull(if (f.gain == Gain.PHOTO) "${Math.round(f.way.w * f.way.h.toLong() / 1e6)} MP" else "${size(f.way.h)} · ${f.way.fps} fps", l).joinToString(" · ") }
