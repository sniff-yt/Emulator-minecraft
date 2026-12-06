/*
 * Zalith Launcher 2
 * Copyright (C) 2025-2026 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/*
 * [Dark mod] "Zalith Dark" frosted glass look.
 *
 * - Backdrop blur uses Haze (dev.chrisbanes.haze, Apache-2.0). Only two layers are haze *sources*:
 *   the custom wallpaper layer in MainActivity and the backdrop layer (base colour + aurora) at the
 *   bottom of MainScreen. Glass panels are never inside a source (a source that contains its own
 *   effect recurses), they are siblings drawn on top of it.
 * - Real blur needs Android 12+ (RenderEffect). Below that, or in battery saver, panels fall back to a
 *   more opaque tint with the same specular rim.
 * - Everything here is launcher-only: MainActivity provides the locals, the game activity never does.
 * - Visual idea from bilalgursen/liquid-glass (MIT), see LiquidGlass.kt for the notice.
 */

/** Haze state shared by the backdrop sources and the glass panels; null = no real blur right now. */
val LocalDarkHazeState = staticCompositionLocalOf<HazeState?> { null }

/** Card / item colours become see-through (used by [influencedByBackgroundColor]). */
val LocalDarkGlassTint = staticCompositionLocalOf { false }

/** True inside a glass panel: nested panels only tint, they do not blur a second time. */
val LocalInsideDarkGlass = compositionLocalOf { false }

/** Panel alpha: lighter when real blur sits behind it, more opaque when it is tint only. */
@Composable
fun darkGlassAlpha(): Float = if (LocalDarkHazeState.current != null) 0.50f else 0.80f

/**
 * Blurs whatever the backdrop sources draw behind this element, clipped to [shape].
 * No-op when glass is off, blur is unavailable, or this is already inside a glass panel.
 */
fun Modifier.darkGlass(
    shape: Shape,
    radius: Dp = 28.dp
): Modifier = composed {
    val state = LocalDarkHazeState.current
    if (
        !LocalLiquidGlassEnabled.current ||
        state == null ||
        LocalInsideDarkGlass.current ||
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    ) return@composed this

    val base = MaterialTheme.colorScheme.surfaceContainer
    val style = remember(base, radius) {
        HazeBlurStyle {
            blurRadius(radius)
            noiseFactor(0.06f)
            backgroundColor(base)
        }
    }
    this
        .clip(shape)
        .hazeBlur(input = HazeInput.Sources(state), style = style)
}

/**
 * A complete glass panel (blur + translucent tint + specular rim) for things that are not cards:
 * the top bar and the side navigation rails. Returns the modifier unchanged when glass is off.
 */
fun Modifier.darkGlassPanel(
    shape: Shape,
    cornerRadius: Dp = 20.dp,
    tint: Color? = null
): Modifier = composed {
    if (!LocalLiquidGlassEnabled.current) return@composed this
    val color = (tint ?: MaterialTheme.colorScheme.surfaceBright)
    this
        .darkGlass(shape)
        .background(color.copy(alpha = color.alpha * darkGlassAlpha()), shape)
        .glassRim(shape, cornerRadius = cornerRadius, strength = 1.15f)
}

/** Glass treatment for the vertical tab rails (settings, downloads, version settings). */
fun Modifier.darkRailGlass(): Modifier = composed {
    if (!LocalLiquidGlassEnabled.current) return@composed this
    this
        .padding(vertical = 8.dp)
        .darkGlassPanel(RoundedCornerShape(24.dp), cornerRadius = 24.dp)
        .padding(horizontal = 4.dp)
}

/**
 * @return true while Android's battery saver is on (updates live)
 */
@Composable
fun rememberPowerSaveMode(): Boolean {
    val context = LocalContext.current
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    return produceState(powerManager?.isPowerSaveMode == true, context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                value = powerManager?.isPowerSaveMode == true
            }
        }
        val registered = runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.isSuccess
        awaitDispose {
            if (registered) runCatching { context.unregisterReceiver(receiver) }
        }
    }.value
}

private val AuroraViolet = Color(0xFF7C4DFF)
private val AuroraCyan = Color(0xFF00E5FF)
private val AuroraPink = Color(0xFFFF4FA3)
private val AuroraGreen = Color(0xFF3DFFB4)

/**
 * Vivid, slowly drifting aurora for the launcher backdrop.
 *
 * Cost control: it is redrawn at most [fps] times a second (not every vsync), only in the draw phase
 * of its own graphics layer (no recomposition / relayout), and it stops completely when [animate] is
 * false, when the activity is not resumed (e.g. while the game runs), in battery saver, and when
 * Android's "remove animations" is on. When stopped it stays as a still image.
 */
@Composable
fun DarkAuroraBackground(
    animate: Boolean,
    modifier: Modifier = Modifier,
    alpha: Float = 0.45f,
    fps: Int = 18
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val systemAnimations = rememberSystemAnimationsEnabled()
    val powerSave = rememberPowerSaveMode()
    val running = animate && systemAnimations && !powerSave

    // seconds of animation time; kept across pauses so it resumes where it stopped
    val time = remember { mutableFloatStateOf(7f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    if (running) {
        LaunchedEffect(lifecycleOwner, fps) {
            val frameDelay = (1000L / fps.coerceIn(1, 60))
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var last = 0L
                while (isActive) {
                    withFrameNanos { now ->
                        if (last != 0L) {
                            time.floatValue += ((now - last) / 1_000_000_000f).coerceAtMost(0.25f)
                        }
                        last = now
                    }
                    delay(frameDelay)
                }
            }
        }
    }

    // four blobs: two follow the theme colours, two are fixed accents so it is never washed out
    val c1 = remember(primary) { lerp(primary, AuroraViolet, 0.35f) }
    val c2 = remember(tertiary) { lerp(tertiary, AuroraCyan, 0.45f) }
    val c3 = AuroraPink
    val c4 = AuroraGreen

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawBehind {
                val t = time.floatValue
                val w = size.width
                val h = size.height
                val big = max(w, h)

                fun blob(color: Color, cx: Float, cy: Float, radius: Float, a: Float) {
                    val center = Offset(cx, cy)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to color.copy(alpha = a),
                            0.45f to color.copy(alpha = a * 0.45f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius
                        ),
                        radius = radius,
                        center = center
                    )
                }

                blob(
                    c1,
                    w * (0.22f + 0.16f * cos(t * 0.21f)),
                    h * (0.28f + 0.20f * sin(t * 0.17f)),
                    big * (0.55f + 0.06f * sin(t * 0.31f)),
                    alpha
                )
                blob(
                    c2,
                    w * (0.80f + 0.14f * sin(t * 0.19f + 1.3f)),
                    h * (0.72f + 0.18f * cos(t * 0.23f + 0.4f)),
                    big * (0.52f + 0.07f * cos(t * 0.27f)),
                    alpha
                )
                blob(
                    c3,
                    w * (0.62f + 0.22f * cos(t * 0.13f + 2.1f)),
                    h * (0.18f + 0.14f * sin(t * 0.29f + 0.9f)),
                    big * 0.38f,
                    alpha * 0.75f
                )
                blob(
                    c4,
                    w * (0.30f + 0.20f * sin(t * 0.11f + 4.0f)),
                    h * (0.88f + 0.10f * cos(t * 0.25f + 2.6f)),
                    big * 0.34f,
                    alpha * 0.55f
                )
            }
    )
}
