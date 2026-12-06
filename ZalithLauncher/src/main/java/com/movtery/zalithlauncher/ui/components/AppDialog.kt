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

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.movtery.zalithlauncher.ui.base.FullScreenAppCompatActivity
import java.util.function.Consumer
import kotlin.math.min

private fun DialogProperties.toFullSpanProperties(): DialogProperties = DialogProperties(
    dismissOnBackPress = dismissOnBackPress,
    dismissOnClickOutside = dismissOnClickOutside,
    securePolicy = securePolicy,
    usePlatformDefaultWidth = usePlatformDefaultWidth,
    decorFitsSystemWindows = false,
    windowTitle = windowTitle,
    windowType = windowType,
    windowToken = windowToken
)

@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties.toFullSpanProperties()
    ) {
        DialogFullScreenEffect()
        // [Dark mod] blur whatever is behind the dialog window (Android 12+, when the system allows it)
        val blurBehind = dialogBlurBehindEffect()
        CompositionLocalProvider(
            // dialogs never sample the launcher's backdrop; see-through panels only when the window blur works
            LocalDarkHazeState provides null,
            LocalDarkGlassTint provides (LocalDarkGlassTint.current && blurBehind)
        ) {
            content()
        }
    }
}

@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties()
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            DialogFullScreenEffect()
            dialogBlurBehindEffect()
            confirmButton()
        },
        modifier = modifier,
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties.toFullSpanProperties()
    )
}

@Composable
private fun DialogFullScreenEffect() {
    val activity = LocalActivity.current as? FullScreenAppCompatActivity ?: return
    val view = LocalView.current
    DisposableEffect(activity, view) {
        // Dialog 的组合在视图挂载后才开始，此时父视图即承载窗口的 DialogWindowProvider
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@DisposableEffect onDispose { }
        val detach = activity.attachDialogWindow(window)
        onDispose { detach() }
    }
}

/**
 * [Dark mod] Cross-window blur behind a launcher dialog.
 * Android 12+ only, and only while the system reports cross-window blur as enabled (it is switched off
 * in battery saver, by some vendor ROMs, and when the device does not support it); otherwise the normal
 * dim stays. Never runs in the game activity (glass is off there).
 * @return whether the blur is currently applied
 */
@Composable
private fun dialogBlurBehindEffect(): Boolean {
    if (!LocalLiquidGlassEnabled.current) return false
    val view = LocalView.current
    val density = LocalDensity.current
    var applied by remember { mutableStateOf(false) }
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return@DisposableEffect onDispose { }
        }
        val windowManager = view.context.getSystemService(WindowManager::class.java)
            ?: return@DisposableEffect onDispose { }
        val radiusPx = with(density) { 36.dp.roundToPx() }
        val originalDim = window.attributes.dimAmount
        val listener = Consumer<Boolean> { enabled ->
            runCatching {
                if (enabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                }
                val attrs = window.attributes
                attrs.blurBehindRadius = if (enabled) radiusPx else 0
                attrs.dimAmount = if (enabled) min(originalDim, 0.35f) else originalDim
                window.attributes = attrs
                applied = enabled
            }
        }
        val added = runCatching { windowManager.addCrossWindowBlurEnabledListener(listener) }.isSuccess
        listener.accept(windowManager.isCrossWindowBlurEnabled)
        onDispose {
            if (added) runCatching { windowManager.removeCrossWindowBlurEnabledListener(listener) }
        }
    }
    return applied
}
