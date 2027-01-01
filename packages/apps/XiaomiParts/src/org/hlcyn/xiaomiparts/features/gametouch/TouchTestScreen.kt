/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.gametouch

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.hlcyn.xiaomiparts.R

@Composable
fun TouchTestScreen() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (prevBehavior != null) {
                controller.systemBarsBehavior = prevBehavior
            }
        }
    }

    var touchPos by remember { mutableStateOf<Offset?>(null) }
    var tracking by remember { mutableStateOf(false) }
    var instantHz by remember { mutableIntStateOf(0) }
    var avgHz by remember { mutableIntStateOf(0) }
    var peakHz by remember { mutableIntStateOf(0) }

    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val crossColor = MaterialTheme.colorScheme.primary
    val windowSamples = remember { ArrayDeque<Long>() }
    val recentDeltas = remember { ArrayDeque<Long>() }
    var lastTime by remember { mutableStateOf(0L) }

    fun consume(timeMs: Long) {
        if (lastTime in 1L until timeMs) {
            val delta = timeMs - lastTime
            if (delta in 1L..100L) {
                recentDeltas.addLast(delta)
                while (recentDeltas.size > 8) recentDeltas.removeFirst()
            }
        }
        lastTime = timeMs
        windowSamples.addLast(timeMs)
    }

    fun recompute(nowMs: Long) {
        while (windowSamples.isNotEmpty() && nowMs - windowSamples.first() > 1000L) {
            windowSamples.removeFirst()
        }
        avgHz = windowSamples.size
        val sum = recentDeltas.sum()
        instantHz = if (sum > 0L) (1000L * recentDeltas.size / sum).toInt() else 0
        if (tracking && instantHz > peakHz) peakHz = instantHz
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceColor)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        when (event.type) {
                            PointerEventType.Press -> {
                                tracking = true
                                windowSamples.clear()
                                recentDeltas.clear()
                                lastTime = 0L
                                peakHz = 0
                                consume(change.uptimeMillis)
                            }
                            PointerEventType.Move -> {
                                change.historical.forEach { consume(it.uptimeMillis) }
                                consume(change.uptimeMillis)
                            }
                            PointerEventType.Release -> tracking = false
                        }
                        touchPos = if (tracking) change.position else null
                        recompute(change.uptimeMillis)
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pos = touchPos ?: return@Canvas
            drawLine(crossColor, Offset(pos.x, 0f), Offset(pos.x, size.height), strokeWidth = 3f)
            drawLine(crossColor, Offset(0f, pos.y), Offset(size.width, pos.y), strokeWidth = 3f)
            drawCircle(crossColor, radius = 16f, center = pos)
        }

        Column(
            modifier = Modifier
                .systemBarsPadding()
                .padding(24.dp),
        ) {
            Text(
                text = "$instantHz Hz",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.game_touch_test_stats, peakHz, avgHz),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Text(
            text = stringResource(
                if (tracking) R.string.game_touch_test_hint_active
                else R.string.game_touch_test_hint_idle
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .systemBarsPadding()
                .padding(24.dp),
        )
    }
}
