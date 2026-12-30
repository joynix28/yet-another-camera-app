// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joynix28.camera.Deck
import io.github.joynix28.camera.R

/** Over the viewfinder while the phone tries itself: how far it is, then what works and what does not. */
@Composable
internal fun TrialCard(deck: Deck, share: () -> Unit) {
    val t by deck.trial.state.collectAsStateWithLifecycle(); if (!t.running && !t.done) return; BackHandler { if (t.running) deck.trial.stop() else deck.trial.close() }
    if (t.running) Box(Modifier.fillMaxSize().tap {}) {
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(14.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF101114)).padding(18.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Say(stringResource(R.string.trial_title), size = 17, weight = FontWeight.Bold); Say("${t.step} / ${t.steps}", size = 15, color = Ink.soft) }
            Say(t.what, size = 15, color = Ink.sun, weight = FontWeight.SemiBold, lines = 1)
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Ink.raised)) { Box(Modifier.fillMaxWidth(if (t.steps == 0) 0f else t.step / t.steps.toFloat()).fillMaxHeight().background(Ink.sun)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Say(stringResource(R.string.trial_hold), Modifier.weight(1f), 13, Ink.soft); Spacer(Modifier.width(12.dp)); Chip(stringResource(R.string.cancel), false) { deck.trial.stop() } }
        }
    } else Column(Modifier.fillMaxSize().background(Ink.black).tap {}.statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp)) {
        val bad = t.lines.filter { !it.good }; Spacer(Modifier.height(8.dp)); Say(stringResource(R.string.trial_title), size = 26, weight = FontWeight.Bold)
        Say(if (t.dark) stringResource(R.string.trial_dark) else if (bad.isEmpty()) stringResource(R.string.trial_good, t.lines.size) else stringResource(R.string.trial_bad, t.lines.size - bad.size, bad.size), size = 16, color = if (bad.isEmpty() && !t.dark) Ink.mint else Ink.sun)
        if (!t.dark && bad.isNotEmpty()) BigButton(stringResource(R.string.report_share), Modifier.fillMaxWidth(), R.drawable.ic_share, onClick = share)
        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Ink.panel).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(10.dp)) { for (l in bad + t.lines.filter { it.good }) Row(verticalAlignment = Alignment.Top) { Glyph(if (l.good) R.drawable.ic_check else R.drawable.ic_close, 18.dp, if (l.good) Ink.mint else Ink.red); Spacer(Modifier.width(12.dp)); Column { Say(l.what, size = 15, weight = FontWeight.Medium); Say(l.more, size = 11, color = Ink.faint) } } }
        BigButton(stringResource(R.string.close), Modifier.fillMaxWidth(), strong = false) { deck.trial.close() }; Spacer(Modifier.height(6.dp))
    }
}
