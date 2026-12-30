// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.BuildConfig
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.ai.AiException
import io.github.joynix28.camera.ai.Keys
import io.github.joynix28.camera.ai.Model
import io.github.joynix28.camera.ai.Models
import io.github.joynix28.camera.ai.Task
import io.github.joynix28.camera.cam.Report
import io.github.joynix28.camera.cam.XiaomiTags
import io.github.joynix28.camera.core.Grid
import io.github.joynix28.camera.core.Level
import io.github.joynix28.camera.core.Mic
import io.github.joynix28.camera.core.NetUse
import io.github.joynix28.camera.core.PhotoFormat
import io.github.joynix28.camera.core.Setting
import io.github.joynix28.camera.core.Steady
import io.github.joynix28.camera.core.VolumeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val HOME = "https://github.com/joynix28/yet-another-camera-app"

@Composable
fun Switchable(title: String, text: String?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().tap(title) { set(!on) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Say(title, size = 16, weight = FontWeight.Medium); if (text != null) Say(text, size = 14, color = Ink.soft) }; Spacer(Modifier.width(14.dp))
    Switch(on, set, colors = SwitchDefaults.colors(checkedThumbColor = Ink.black, checkedTrackColor = Ink.sun, uncheckedThumbColor = Ink.soft, uncheckedTrackColor = Ink.raised, uncheckedBorderColor = Ink.line))
}
@Composable private fun Flag(s: Setting<Boolean>, title: Int, text: Int? = null) { val v by s.flow.collectAsStateWithLifecycle(); Switchable(stringResource(title), text?.let { stringResource(it) }, v) { s.value = it } }
@Composable private fun <T> Pick(s: Setting<T>, title: Int, all: List<Pair<T, String>>, text: Int? = null) { val v by s.flow.collectAsStateWithLifecycle(); Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(8.dp)) { Say(stringResource(title), size = 16, weight = FontWeight.Medium); if (text != null) Say(stringResource(text), size = 14, color = Ink.soft); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for ((x, n) in all) Chip(n, x == v) { s.value = x } } } }
@Composable internal fun Part(title: Int, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(top = 22.dp), Arrangement.spacedBy(8.dp)) { Say(stringResource(title), Modifier.padding(start = 6.dp), 14, Ink.sun, FontWeight.Bold); Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink.panel).padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) { content() } }
@Composable private fun Go(title: String, text: String?, icon: Int, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().springy(.02f).tap(title, onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, 22.dp, Ink.soft); Spacer(Modifier.width(16.dp)); Column(Modifier.weight(1f)) { Say(title, size = 16, weight = FontWeight.Medium); if (text != null) Say(text, size = 14, color = Ink.soft) } }

private enum class Sub { MAIN, REPORT, UNLOCK }

@Composable
fun SettingsScreen(deck: Deck, back: () -> Unit) {
    var sub by remember { mutableStateOf(if (deck.unlocking || deck.hunt.learning.value) Sub.UNLOCK else Sub.MAIN) }; androidx.compose.runtime.LaunchedEffect(Unit) { deck.unlocking = false }; androidx.activity.compose.BackHandler(sub != Sub.MAIN) { sub = Sub.MAIN }
    Column(Modifier.fillMaxSize().background(Ink.black).tap {}.statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(R.drawable.ic_back, stringResource(R.string.back), back = Ink.black, turns = false) { if (sub == Sub.MAIN) back() else sub = Sub.MAIN }; Say(stringResource(when (sub) { Sub.MAIN -> R.string.settings; Sub.REPORT -> R.string.s_report; Sub.UNLOCK -> R.string.x_title }), Modifier.padding(start = 6.dp), 24, weight = FontWeight.Bold) }
        when (sub) { Sub.MAIN -> Main(deck, back) { sub = it }; Sub.REPORT -> Checkup(deck); Sub.UNLOCK -> Unlock(deck) }
    }
}

@Composable
private fun Main(deck: Deck, back: () -> Unit, open: (Sub) -> Unit) {
    val s = deck.settings; val uri = LocalUriHandler.current; val on = stringResource(R.string.on); val off = stringResource(R.string.off); val count by deck.keys.count.collectAsStateWithLifecycle(); val main = deck.rig.main
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 30.dp)) {
        Part(R.string.x_title) { val found by deck.hunt.finds.collectAsStateWithLifecycle(); Go(stringResource(R.string.x_title), if (found.isEmpty()) stringResource(R.string.x_door) else stringResource(R.string.x_door_found, found.size), R.drawable.ic_scope) { open(Sub.UNLOCK) } }
        Part(R.string.s_mine) {
            val names by s.bar.flow.collectAsStateWithLifecycle(); val bar = remember(names) { deck.bar(names) }; Say(stringResource(R.string.s_bar), size = 16, weight = FontWeight.Medium); Say(stringResource(R.string.s_bar_text), size = 14, color = Ink.soft)
            // In the order they are touched. The Photo mode always stays: it is where the app opens.
            for (l in io.github.joynix28.camera.core.Mode.entries.filter(deck::can).chunked(3)) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (m in l) { val i = bar.indexOf(m); Chip((if (i >= 0) "${i + 1}  " else "") + stringResource(m.title), i >= 0) { val n = if (i >= 0) bar - m else if (bar.size < 7) bar + m else bar; if (io.github.joynix28.camera.core.Mode.AUTO in n) s.bar.value = n.joinToString(",") { it.name } } } }
            val a by s.accent.flow.collectAsStateWithLifecycle(); Say(stringResource(R.string.s_accent), Modifier.padding(top = 8.dp), 16, weight = FontWeight.Medium); Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp)) { Ink.accents.forEachIndexed { i, c -> androidx.compose.foundation.layout.Box(Modifier.size(if (i == a) 38.dp else 30.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c).tap("${i + 1}") { s.accent.value = i; Ink.sun = c }) } }
        }
        Part(R.string.s_photo) {
            Pick(s.format, R.string.s_format, buildList { add(PhotoFormat.JPEG to "JPEG"); if (main?.still(android.graphics.ImageFormat.HEIC, s.ratio.value) != null) add(PhotoFormat.HEIC to "HEIC"); if (android.os.Build.VERSION.SDK_INT >= 34) add(PhotoFormat.ULTRA_HDR to "Ultra HDR") }, R.string.s_format_text)
            Pick(s.quality, R.string.s_quality, listOf(85 to stringResource(R.string.q_light), 95 to stringResource(R.string.q_high), 100 to stringResource(R.string.q_max)))
            val three = listOf(Level.LOW to stringResource(R.string.l_low), Level.MID to stringResource(R.string.l_mid), Level.HIGH to stringResource(R.string.l_high)); Pick(s.sharp, R.string.s_sharp, three); Pick(s.clean, R.string.s_clean, three, R.string.s_clean_text); Pick(s.contrast, R.string.s_contrast, three)
            if (main?.raw == true) Flag(s.raw, R.string.s_dng, R.string.s_dng_text)
            Flag(s.moving, R.string.p_moving, R.string.p_moving_text)
            Flag(s.mirror, R.string.s_mirror, R.string.s_mirror_text)
            Flag(s.smiles, R.string.s_smiles, R.string.s_smiles_text); Flag(s.blinks, R.string.s_blinks)
            Pick(s.sphereWidth, R.string.s_sphere, listOf(4096 to stringResource(R.string.q_light), 6144 to stringResource(R.string.q_high), 8192 to stringResource(R.string.q_max)), R.string.s_sphere_text)
        }
        Part(R.string.s_film) {
            val all = remember { deck.films() }; val h = all.map { it.h }.distinct(); val f = all.map { it.fps }.distinct().sorted()
            if (h.isNotEmpty()) Pick(s.filmHeight, R.string.s_size, h.map { it to size(it) }); if (f.isNotEmpty()) Pick(s.filmFps, R.string.s_fps, f.map { it to "$it" }, R.string.s_fps_text)
            Pick(s.steady, R.string.s_steady, listOf(Steady.OFF to off, Steady.NORMAL to stringResource(R.string.st_normal)) + if (main != null && 2 in main.steady) listOf(Steady.STRONG to stringResource(R.string.st_strong)) else emptyList(), R.string.s_steady_text)
            Pick(s.mic, R.string.s_mic, listOf(Mic.STEREO to stringResource(R.string.mic_all), Mic.BACK to stringResource(R.string.mic_scene), Mic.FRONT to stringResource(R.string.mic_me), Mic.NONE to stringResource(R.string.mic_none)), R.string.s_mic_text)
            Flag(s.hevc, R.string.s_hevc, R.string.s_hevc_text); if (main?.hlg == true) Flag(s.filmHdr, R.string.s_hdr, R.string.s_hdr_text)
        }
        Part(R.string.s_finder) {
            Pick(s.grid, R.string.s_grid, listOf(Grid.NONE to off, Grid.THIRDS to stringResource(R.string.g_thirds), Grid.GOLDEN to stringResource(R.string.g_golden), Grid.CROSS to stringResource(R.string.g_cross)))
            Flag(s.level, R.string.s_level, R.string.s_level_text); Flag(s.tips, R.string.tips_title, R.string.tips_text); Flag(s.codes, R.string.s_codes); Flag(s.histogram, R.string.s_histogram, R.string.s_histogram_text); Flag(s.zebra, R.string.s_zebra, R.string.s_zebra_text); Flag(s.peaking, R.string.s_peaking, R.string.s_peaking_text); if (main?.rates?.any { it.upper == 60 } == true) Flag(s.smooth, R.string.s_smooth, R.string.s_smooth_text)
        }
        Part(R.string.s_habits) {
            Pick(s.volume, R.string.s_volume, listOf(VolumeKey.SHUTTER to stringResource(R.string.v_shutter), VolumeKey.ZOOM to "Zoom", VolumeKey.SOUND to stringResource(R.string.v_sound)))
            Flag(s.sound, R.string.s_sound); Flag(s.keepMode, R.string.s_keep, R.string.s_keep_text)
            val place by s.place.flow.collectAsStateWithLifecycle(); val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> s.place.value = r.values.any { it } }
            Switchable(stringResource(R.string.s_place), stringResource(R.string.s_place_text), place) { if (!it) s.place.value = false else if (deck.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) s.place.value = true else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }
        }
        Part(R.string.s_ai) {
            KeyBox(deck); Pick(s.aiNet, R.string.s_net, listOf(NetUse.ANY to stringResource(R.string.n_any), NetUse.WIFI to stringResource(R.string.n_wifi)), R.string.s_net_text)
            Pick(s.aiSeconds, R.string.s_every, listOf(4, 6, 10, 20).map { it to "$it s" }, R.string.s_every_text)
            if (count > 0) { ModelPick(deck, s.modelText, R.string.s_model_text, Task.THINK); ModelPick(deck, s.modelLive, R.string.s_model_live, Task.LIVE); ModelPick(deck, s.modelImage, R.string.s_model_image, Task.IMAGE) }
        }
        val tags = remember { main?.let(XiaomiTags::here).orEmpty() }; if (tags.isNotEmpty()) Part(R.string.s_xiaomi) {
            Say(stringResource(R.string.s_xiaomi_text), size = 14, color = Ink.soft); val now by s.tags.flow.collectAsStateWithLifecycle(); val st by deck.engine.state.collectAsStateWithLifecycle()
            for (t in tags) Switchable(t.name.removePrefix("com.").removePrefix("xiaomi.").removePrefix("org.codeaurora.qcamera3."), if (t.name in st.dropped) stringResource(R.string.s_xiaomi_refused) else null, t.name in now) { s.tags.value = if (it) now + t.name else now - t.name }
        }
        Part(R.string.s_about) {
            val scope = rememberCoroutineScope(); var said by remember { mutableStateOf<Int?>(null) }; var last by remember { mutableStateOf(0) }
            Go(stringResource(R.string.up_title), said?.let { stringResource(it, if (it == R.string.up_new) last else BuildConfig.MADE) } ?: stringResource(R.string.up_text, BuildConfig.MADE), R.drawable.ic_update) { if (said == R.string.up_new) uri.openUri(io.github.joynix28.camera.save.Update.APK) else scope.launch { said = R.string.up_going; said = withContext(Dispatchers.IO) { runCatching { io.github.joynix28.camera.save.Update.last() } }.fold({ last = it; if (io.github.joynix28.camera.save.Update.newer(it)) R.string.up_new else R.string.up_same }, { R.string.up_none }) } }
            Go(stringResource(R.string.trial_title), stringResource(R.string.trial_text), R.drawable.ic_check) { back(); deck.trial.start() }
            Go(stringResource(R.string.s_report), stringResource(R.string.s_report_text), R.drawable.ic_scope) { open(Sub.REPORT) }
            Go(stringResource(R.string.s_code), HOME.removePrefix("https://"), R.drawable.ic_open) { uri.openUri(HOME) }
            Say("Yet Another Camera ${BuildConfig.VERSION_NAME}, build ${BuildConfig.MADE}\n" + stringResource(R.string.s_license), size = 13, color = Ink.faint)
        }
    }
}

@Composable
private fun ModelPick(deck: Deck, s: Setting<String>, title: Int, t: Task) { val all by deck.gemini.models.collectAsStateWithLifecycle(); val auto = Models.rank(all, t); Pick(s, title, listOf("" to stringResource(R.string.model_auto, auto.first().removePrefix("gemini-"))) + (auto + all.filter { Models.fits(it, t) }.map(Model::id)).distinct().map { it to it.removePrefix("gemini-") }) }

/** Up to ten keys, tried one after the other. */
@Composable
fun KeyBox(deck: Deck) {
    val n by deck.keys.count.collectAsStateWithLifecycle(); var text by remember { mutableStateOf("") }; var said by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }; val scope = rememberCoroutineScope(); val uri = LocalUriHandler.current; var results by remember { mutableStateOf(mapOf<Int, Int>()) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Say(stringResource(R.string.keys_title, n, Keys.MOST), size = 16, weight = FontWeight.Medium); Say(stringResource(R.string.keys_text), size = 14, color = Ink.soft)
        for (i in 0 until n) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.raised).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_key, 18.dp, Ink.mint); Spacer(Modifier.width(12.dp)); val tail = remember(i, n) { deck.keys.tail(i) }; Say("${i + 1}  ····$tail", Modifier.weight(1f), 15, style = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace))
            results[i]?.let { Say(stringResource(if (it == 200) R.string.key_good else if (it == 429) R.string.key_tired else R.string.key_bad), size = 13, color = if (it == 200) Ink.mint else Ink.red) }; RoundButton(R.drawable.ic_trash, stringResource(R.string.delete), size = 44.dp, tint = Ink.soft, back = Ink.raised, turns = false) { deck.keys.remove(i); deck.gemini.rota.forget(); results = emptyMap() }
        }
        if (n < Keys.MOST) OutlinedTextField(text, { text = it.trim(); said = null }, Modifier.fillMaxWidth(), label = { Say(stringResource(R.string.key_label), size = 14, color = Ink.soft) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ink.mint, cursorColor = Ink.mint, unfocusedBorderColor = Ink.line))
        said?.let { (ok, t) -> Say(stringResource(t), size = 14, color = if (ok) Ink.mint else Ink.red) }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            if (text.isNotEmpty()) Chip(stringResource(R.string.key_add), true, icon = R.drawable.ic_plus, colour = Ink.mint) { said = when (deck.keys.add(text)) { Keys.Added.YES -> { text = ""; deck.gemini.rota.forget(); scope.launch { runCatching { deck.gemini.list() } }; true to R.string.key_yes }; Keys.Added.TWICE -> false to R.string.key_twice; Keys.Added.FULL -> false to R.string.key_full; Keys.Added.REFUSED -> false to R.string.key_refused } }
            Chip(stringResource(R.string.key_get), false, icon = R.drawable.ic_open) { uri.openUri("https://aistudio.google.com/apikey") }
            if (n > 0) Chip(stringResource(R.string.key_test), false, icon = R.drawable.ic_check) { scope.launch { results = emptyMap(); for (i in 0 until n) try { results = results + (i to deck.gemini.list(i)) } catch (e: AiException) { said = false to e.problem.words; break } catch (_: java.io.IOException) { said = false to R.string.a_no_net; break } } }
        }
    }
}

private fun report(ctx: android.content.Context, deck: Deck) = Report.text(ctx, deck.rig, deck.settings.run { "lens way ${lensWay.value}, maker lost ${makerLost.value} silent ${makerSilent.value.isNotEmpty()}, quality ${engine.value}, points ${points.value}, format ${format.value}, bar ${bar.value}" } + "\n\n=== trial\n" + deck.trial.text() + "\n\n=== search\n" + deck.hunt.text() + "\n\n=== seen in the maker's app\n" + deck.hunt.lesson())
/** A screen can only draw so much of it; the file has everything. */
private const val SHOWN = 24_000
/** Into the downloads, then to whoever the user chooses. */
internal suspend fun sendReport(ctx: android.content.Context, deck: Deck, text: String = report(ctx, deck)): Boolean { val u: Uri? = withContext(Dispatchers.IO) { Report.save(ctx, text) }; if (u != null) ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)); return u != null }

/** What the driver of this phone really offers. The file helps to add what is missing. */
@Composable
private fun Checkup(deck: Deck) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val text = remember { report(ctx, deck) }; var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Say(stringResource(R.string.report_text), color = Ink.soft)
        BigButton(stringResource(R.string.report_share), Modifier.fillMaxWidth(), R.drawable.ic_share) { scope.launch { saved = sendReport(ctx, deck, text) } }
        if (saved) Say(stringResource(R.string.report_saved), size = 14, color = Ink.mint)
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.panel)) { SelectionContainer { Say(remember(text) { if (text.length > SHOWN) text.take(SHOWN) + "\n…" else text }, Modifier.verticalScroll(rememberScrollState()).padding(14.dp), 11, Ink.soft, style = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace)) } }
        Spacer(Modifier.navigationBarsPadding().height(4.dp))
    }
}
