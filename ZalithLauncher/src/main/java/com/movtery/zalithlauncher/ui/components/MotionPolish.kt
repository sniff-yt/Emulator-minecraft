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

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/*
 * [Dark mod] Lightweight motion helpers for the launcher UI.
 * Everything here animates only graphicsLayer / draw properties (no relayout), and every
 * helper turns itself off when the system "Remove animations" setting (animator duration
 * scale = 0) is on. None of this is used by the in-game control overlay.
 */

/**
 * @return false when the user turned animations off in Android's accessibility / developer settings
 */
@Composable
fun rememberSystemAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return produceState(readAnimatorScale(context) != 0f, context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                value = readAnimatorScale(context) != 0f
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer
        )
        awaitDispose { context.contentResolver.unregisterContentObserver(observer) }
    }.value
}

private fun readAnimatorScale(context: Context): Float = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}.getOrDefault(1f)

/**
 * Spring "squish" feedback while the element is pressed.
 * Pass the same [interactionSource] that the clickable / Button / Surface uses.
 */
fun Modifier.springPress(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.94f
): Modifier = composed {
    val enabled = rememberSystemAnimationsEnabled()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "springPress"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Staggered fade + slide-up when an item first enters the composition (list / grid items).
 * Only the first [maxAnimatedIndex] items animate, and each item animates once
 * (state is saved, so scrolling back does not replay it).
 */
fun Modifier.staggeredEnter(
    index: Int,
    stepMillis: Int = 35,
    maxAnimatedIndex: Int = 8
): Modifier = composed {
    val enabled = rememberSystemAnimationsEnabled()
    var played by rememberSaveable { mutableStateOf(false) }
    val shouldAnimate = enabled && !played && index < maxAnimatedIndex
    val progress = remember { Animatable(if (shouldAnimate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            kotlinx.coroutines.delay((index * stepMillis).toLong())
            progress.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow)
            )
        }
        played = true
    }
    this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * 24f * density
    }
}

/**
 * Gentle "breathing" scale for a primary call-to-action (the launch button).
 * Runs only while visible in a started activity; disabled with system animations off.
 */
fun Modifier.breathing(amount: Float = 0.025f, periodMillis: Int = 2400): Modifier = composed {
    val enabled = rememberSystemAnimationsEnabled()
    if (!enabled) return@composed this
    val transition = rememberInfiniteTransition(label = "breathing")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing), RepeatMode.Reverse),
        label = "breathingT"
    )
    this.graphicsLayer {
        val s = 1f + amount * t
        scaleX = s
        scaleY = s
    }
}

/**
 * Subtle, slowly drifting two-colour aurora drawn behind the main screen.
 * It lives in its own graphics layer so redraws don't re-record the screen content, and it
 * is static (no animation) when system animations are off.
 */
@Composable
fun AuroraBackground(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    alpha: Float = 0.10f,
    periodMillis: Int = 24000
) {
    val enabled = rememberSystemAnimationsEnabled()
    val phase = if (enabled) {
        val transition = rememberInfiniteTransition(label = "aurora")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing)),
            label = "auroraPhase"
        )
    } else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawBehind {
                val p = phase?.value ?: 0.8f
                val r = max(size.width, size.height) * 0.65f
                val c1 = Offset(
                    x = size.width * (0.25f + 0.12f * cos(p)),
                    y = size.height * (0.30f + 0.15f * sin(p))
                )
                val c2 = Offset(
                    x = size.width * (0.75f + 0.12f * sin(p * 0.7f)),
                    y = size.height * (0.70f + 0.15f * cos(p * 0.7f))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = alpha), Color.Transparent),
                        center = c1,
                        radius = r
                    ),
                    radius = r,
                    center = c1
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = alpha * 0.8f), Color.Transparent),
                        center = c2,
                        radius = r
                    ),
                    radius = r,
                    center = c2
                )
            }
    )
}
