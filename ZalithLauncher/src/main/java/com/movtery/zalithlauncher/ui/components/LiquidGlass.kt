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
 *
 * ---------------------------------------------------------------------------------------
 * [Dark mod] "Liquid glass" look, a native Compose/AGSL port of ideas from
 * bilalgursen/liquid-glass (https://github.com/bilalgursen/liquid-glass, commit 240f035),
 * which is MIT licensed:
 *
 *   MIT License
 *   Copyright (c) 2026 Bilal Abdullah Gürşen
 *
 *   Permission is hereby granted, free of charge, to any person obtaining a copy
 *   of this software and associated documentation files (the "Software"), to deal
 *   in the Software without restriction, including without limitation the rights
 *   to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *   copies of the Software, and to permit persons to whom the Software is
 *   furnished to do so, subject to the following conditions:
 *
 *   The above copyright notice and this permission notice shall be included in all
 *   copies or substantial portions of the Software.
 *
 *   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *   IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *   FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *   AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *   LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *   OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *   SOFTWARE.
 *
 * What was ported (re-implemented, no code copied verbatim):
 *  - the bezel bend profile pull = refract * (1 - sqrt((2 - x) * x)) from the rim inwards
 *    (engine.ts, "Bezel bend"), with a small RGB split (dispersion 0.12 * 0.35),
 *  - the rim light: a ~1.2px line just inside the edge, lit from the upper left with a dimmer
 *    echo on the lower right, plus a pow(.,6) fresnel glow, and the top reflection band
 *    (1 - smoothstep(-0.05, 0.75, y)) * topReflection * 0.6,
 *  - the press spring (physics.ts PRESS: omega 16, zeta 0.6 -> stiffness 256, damping 0.6),
 *    morphing the lens bigger and bending deeper while pressed.
 * Not ported: backdrop sampling / frost of what lies *behind* the glass (Compose has no cheap
 * backdrop access), droplets, mirrors. The glass here bends its own layer (fill + label).
 * ---------------------------------------------------------------------------------------
 */

package com.movtery.zalithlauncher.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Whether liquid glass styling is active in this part of the UI.
 * Off by default; only the launcher's main activity turns it on, so nothing glass-related
 * runs inside the game activity (in-game menus and control overlay keep the stock look).
 */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { false }

/** Port of physics.ts PRESS (omega 16, zeta 0.6) as a Compose spring. */
private val GlassPressSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 256f)

private const val GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bevel;
uniform float refract;
uniform float rim;
uniform float topRefl;
uniform float press;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 local = coord - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y));
    float dist = sdRoundRect(local, halfSize, r);
    if (dist > 0.0) { return content.eval(coord); }

    float dx = sdRoundRect(local + float2(1.0, 0.0), halfSize, r) - dist;
    float dy = sdRoundRect(local + float2(0.0, 1.0), halfSize, r) - dist;
    float2 dir = normalize(float2(dx, dy) + 0.000001);

    // Bezel bend: strongest at the rim, nothing past the bevel.
    float bw = max(bevel, 1.0);
    float x = clamp(-dist / bw, 0.0, 1.0);
    float pull = refract * (1.0 + press * 0.6) * (1.0 - sqrt((2.0 - x) * x));
    float2 bend = -dir * pull;
    float split = 0.042;
    half4 base = content.eval(coord + bend);
    half4 c = half4(
        content.eval(coord + bend * (1.0 + split)).r,
        base.g,
        content.eval(coord + bend * (1.0 - split)).b,
        base.a);

    // Top reflection band.
    float ny = coord.y / max(size.y, 1.0);
    float top = (1.0 - smoothstep(-0.05, 0.75, ny)) * topRefl * 0.6;

    // Rim light, lit from the upper left, echo on the lower right, plus fresnel.
    float rimW = 1.2;
    float rimLine = 1.0 - smoothstep(0.0, rimW * 1.6, abs(dist + rimW * 1.8));
    float2 lightDir = normalize(float2(-0.6, -0.8));
    float lc = dot(dir, lightDir);
    float rimDir = clamp(lc, 0.0, 1.0) + 0.45 * clamp(-lc, 0.0, 1.0);
    float edge = 1.0 - x;
    float fresnel = pow(edge, 6.0);
    float light = rimLine * rimDir * rim + fresnel * 0.35 * rim + top + press * 0.05;

    c.rgb = min(c.rgb + half3(light) * c.a, half3(c.a));
    return c;
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class GlassShaderHolder {
    /** null if the AGSL fails to compile on this device; the control then renders without the lens */
    val shader: RuntimeShader? = runCatching { RuntimeShader(GLASS_AGSL) }.getOrNull()
}

/**
 * Liquid glass lens for small controls (buttons, chips, launch button).
 * API 33+: AGSL bezel refraction + specular rim + top reflection, spring press.
 * Below API 33: translucent fill (caller's colour) with a light gradient rim.
 *
 * @param cornerRadius corner radius of the control (use a large value for pills)
 */
fun Modifier.liquidGlass(
    cornerRadius: Dp,
    interactionSource: InteractionSource? = null,
    clipShape: Shape? = null,
    refractDp: Dp = 6.dp,
    bevelDp: Dp = 14.dp,
    rim: Float = 0.55f,
    topReflection: Float = 0.3f
): Modifier = composed {
    val animations = rememberSystemAnimationsEnabled()
    val pressedState = interactionSource?.collectIsPressedAsState()
    val pressed = pressedState?.value == true
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (animations) GlassPressSpring else spring(stiffness = Spring.StiffnessHigh),
        label = "glassPress"
    )
    val density = LocalDensity.current
    val radiusPx = with(density) { cornerRadius.toPx() }
    val refractPx = with(density) { refractDp.toPx() }
    val bevelPx = with(density) { bevelDp.toPx() }
    val glassShape: Shape = clipShape ?: RoundedCornerShape(cornerRadius)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val holder = remember { GlassShaderHolder() }
        this
            .graphicsLayer {
                // the lens swells a little while held (pressedLens morph), only when animations are on
                val s = if (animations) 1f + 0.04f * press else 1f
                scaleX = s
                scaleY = s
                this.shape = glassShape
                clip = true
                val sh = holder.shader
                if (sh != null && size.width > 0f && size.height > 0f) {
                    renderEffect = runCatching {
                        sh.setFloatUniform("size", size.width, size.height)
                        sh.setFloatUniform("radius", radiusPx)
                        sh.setFloatUniform("bevel", bevelPx)
                        sh.setFloatUniform("refract", refractPx)
                        sh.setFloatUniform("rim", rim)
                        sh.setFloatUniform("topRefl", topReflection)
                        sh.setFloatUniform("press", press.coerceIn(0f, 1.3f))
                        RenderEffect
                            .createRuntimeShaderEffect(sh, "content")
                            .asComposeRenderEffect()
                    }.getOrNull()
                }
            }
    } else {
        this
            .graphicsLayer {
                val s = if (animations) 1f + 0.04f * press else 1f
                scaleX = s
                scaleY = s
            }
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.25f))
                ),
                shape = glassShape
            )
    }
}

/**
 * Cheap specular rim + top reflection for large glass panels (cards, top bar, dialogs).
 * No RenderEffect (large scrolling panels would re-run a shader every frame); it only draws
 * a gradient stroke and a soft highlight band over the content, on every API level.
 */
fun Modifier.glassRim(
    shape: Shape,
    cornerRadius: Dp = 12.dp,
    strength: Float = 1f
): Modifier = composed {
    if (!LocalLiquidGlassEnabled.current) return@composed this
    val density = LocalDensity.current
    val r = with(density) { cornerRadius.toPx() }
    val stroke = with(density) { 1.dp.toPx() }
    this.drawWithContent {
        drawContent()
        // top reflection band
        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.10f * strength),
                0.35f to Color.Transparent,
                startY = 0f,
                endY = size.height
            ),
            cornerRadius = CornerRadius(r, r)
        )
        // rim: bright upper-left, faint lower-right echo
        drawRoundRect(
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.45f * strength),
                0.5f to Color.White.copy(alpha = 0.06f * strength),
                1f to Color.White.copy(alpha = 0.22f * strength),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            ),
            topLeft = Offset(stroke / 2, stroke / 2),
            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = stroke)
        )
    }
}

/** Translucent glass tint for a container colour when glass is on. */
@Composable
fun glassTint(color: Color, alpha: Float = 0.62f): Color =
    if (LocalLiquidGlassEnabled.current) color.copy(alpha = color.alpha * alpha) else color
