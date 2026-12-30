// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.joynix28.camera.App
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.VolumeKey
import kotlinx.coroutines.launch

enum class Page { CAMERA, REVIEW, SETTINGS }

class MainActivity : ComponentActivity() {
    private val deck: Deck get() = (application as App).deck
    private var page by mutableStateOf(Page.CAMERA)
    private var seeing by mutableStateOf(false)
    /** Opened over a locked screen: earlier photos stay private. */
    private var locked by mutableStateOf(false)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); asked(intent); seeing = deck.canSee; if (seeing && b == null && java.io.File(filesDir, "hunt.learning").exists()) page = Page.SETTINGS // back from the lesson
        Ink.sun = Ink.accents.getOrElse(deck.settings.accent.value) { Ink.sun }; setContent { CameraTheme { Box(Modifier.fillMaxSize().background(Ink.black)) { if (seeing) Pages() else Permission() } } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); page = Page.CAMERA; asked(intent) }
    private fun asked(i: Intent?) {
        val secure = i?.action == MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE; setShowWhenLocked(secure); locked = secure && getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (i?.action == MediaStore.INTENT_ACTION_VIDEO_CAMERA) deck.mode(Mode.VIDEO)
        i?.getStringExtra("mode")?.let { m -> Mode.entries.find { it.name == m } }?.let(deck::mode); i?.getStringExtra("quality")?.let { q -> io.github.joynix28.camera.core.Quality.entries.find { it.name == q } }?.let { deck.settings.engine.value = it }; i?.getStringExtra("style")?.let { q -> io.github.joynix28.camera.core.Style.entries.find { it.name == q } }?.let { deck.settings.style.value = it }; i?.getStringExtra("fault")?.let { deck.engine.fault = it; if (it == "maker") deck.settings.makerSilent.value = "" }; i?.getStringExtra("back")?.let { q -> io.github.joynix28.camera.core.Back.entries.find { it.name == q } }?.let { deck.settings.back.value = it }; i?.getStringExtra("wear")?.let { q -> deck.settings.visage.plain(); deck.settings.visage.wear(org.json.JSONObject().apply { for (x in q.split(",")) { val (k, v) = (x + "=").split("="); if (k.isNotBlank()) put(k, v.toDoubleOrNull() ?: v) } }) }; i?.getStringExtra("trick")?.let { q -> io.github.joynix28.camera.core.Trick.entries.find { it.name == q } }?.let { deck.settings.trick.value = it }; i?.getStringExtra("fstop")?.toFloatOrNull()?.let { deck.settings.fstop.value = it; deck.settings.cineStop.value = it }; i?.getStringExtra("face")?.toFloatOrNull()?.let { deck.settings.smooth2.value = it; deck.settings.glow.value = it * .5f }; i?.getStringExtra("moving")?.let { deck.settings.moving.value = it == "on" }; i?.getStringExtra("smiles")?.let { deck.settings.smiles.value = it == "on" }; i?.getStringExtra("hevc")?.let { deck.settings.hevc.value = it == "on" }; i?.getStringExtra("border")?.let { q -> io.github.joynix28.camera.core.Border.entries.find { it.name == q } }?.let { deck.settings.border.value = it }; i?.getStringExtra("points")?.toIntOrNull()?.let { deck.settings.points.value = it }; i?.getStringExtra("zoom")?.toFloatOrNull()?.let(deck::zoom)
        if (i?.getStringExtra("trial") != null) deck.trial.start(); if (i?.getStringExtra("hunt") != null) { deck.unlocking = true; page = Page.SETTINGS; deck.hunt.start() }; if (i?.getStringExtra("learn") != null) { deck.unlocking = true; page = Page.SETTINGS; deck.scope.launch { deck.hunt.learn() } }
        i?.getStringExtra("page")?.let { p -> Page.entries.find { it.name == p } }?.let { page = it }
    }
    override fun onResume() { super.onResume(); seeing = deck.canSee; if (locked && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) locked = false; if (page == Page.CAMERA) deck.wake() }
    override fun onPause() { super.onPause(); deck.sleep(); if (deck.hunt.busy) deck.hunt.stop() }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val v = deck.settings.volume.value
        if (page == Page.CAMERA && seeing && v != VolumeKey.SOUND && (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP) || code == KeyEvent.KEYCODE_CAMERA) {
            if (v == VolumeKey.ZOOM && code != KeyEvent.KEYCODE_CAMERA) deck.zoom(deck.zoom.value * if (code == KeyEvent.KEYCODE_VOLUME_UP) 1.06f else 1 / 1.06f) else if (e.repeatCount == 0) deck.shutter()
            return true
        }
        return super.onKeyDown(code, e)
    }

    private fun go(p: Page) { page = p; if (p == Page.CAMERA) deck.wake() else deck.sleep() }

    @Composable
    private fun Pages() {
        BackHandler(page != Page.CAMERA) { go(Page.CAMERA) }
        // The viewfinder stays where it is, under the others: coming back to it is immediate.
        CameraScreen(deck, page == Page.CAMERA, locked, { go(Page.REVIEW) }, { go(Page.SETTINGS) })
        AnimatedVisibility(page == Page.REVIEW, enter = fadeIn() + scaleIn(initialScale = .94f), exit = fadeOut() + scaleOut(targetScale = .94f)) { ReviewScreen(deck) { go(Page.CAMERA) } }
        AnimatedVisibility(page == Page.SETTINGS, enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) { SettingsScreen(deck) { go(Page.CAMERA) } }
        if (page == Page.CAMERA) { val scope = androidx.compose.runtime.rememberCoroutineScope(); TrialCard(deck) { scope.launch { sendReport(this@MainActivity, deck) } } }
    }

    @Composable
    private fun Permission() {
        var no by remember { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r[Manifest.permission.CAMERA] == true) { seeing = true; deck.wake() } else no = true }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp), Arrangement.spacedBy(14.dp, Alignment.Bottom)) {
            Glyph(R.drawable.ic_mode_auto, 56.dp, Ink.sun)
            Say(stringResource(R.string.welcome_title), size = 34, weight = FontWeight.Bold); Say(stringResource(R.string.welcome_text), size = 17, color = Ink.soft)
            if (no) Say(stringResource(R.string.welcome_no), color = Ink.red)
            BigButton(stringResource(if (no) R.string.welcome_settings else R.string.welcome_go), Modifier.padding(top = 10.dp)) { if (no) startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null))) else ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
        }
    }
}
