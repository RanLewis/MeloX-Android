package com.lladlam.melox.ui.glass

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.ProvideGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.glass.rememberCrossWindowBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonLayout
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import kotlin.math.exp

/** A dialog action shared by the Glasmio path (API 31+) and the legacy glass path. */
data class MeloXAlertButton(
    val label: String,
    val onClick: () -> Unit,
    val cancel: Boolean = false,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val closeOnClick: Boolean = cancel,
)

// Match Glasmio 0.1.6's entrance spring. Its exit already animates the opacity and scrim.
private const val AlertMotionMillis = 404
private val AlertMotionEasing = Easing { fraction ->
    if (fraction >= 1f) 1f else {
        val position = 22.854984466344746 * AlertMotionMillis / 1000.0 * fraction
        (1.0 - (1.0 + position) * exp(-position)).toFloat()
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
internal fun MeloXGlasmioAlertDialogImpl(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    buttons: List<MeloXAlertButton>,
    dismissEnabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit,
) {
    val dark = isMeloXDarkTheme()
    val accent = MaterialTheme.colorScheme.primary
    val colors = remember(dark, accent) { defaultGlassColors(isDark = dark, accent = accent) }
    val fallbackBackdrop = rememberCanvasBackdrop(MaterialTheme.colorScheme.background)
    // ⚠ 弹窗是**独立窗口**：普通 LayerBackdrop 的局部坐标无法映射过去，
    //   必须经 rememberCrossWindowBackdrop 换算成屏幕坐标，否则玻璃采不到像素。
    val backdrop = rememberCrossWindowBackdrop(
        LocalPlayerGlasmioBackdrop.current ?: fallbackBackdrop,
    )

    var closeAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    val shown = visible && closeAction == null
    MeloXGlasmioCaptureWhile(visible || closeAction != null)
    val close: (() -> Unit) -> Unit = { action ->
        if (visible && closeAction == null) closeAction = action
    }
    val exitScale = remember { Animatable(1f) }
    var wasShown by remember { mutableStateOf(false) }
    LaunchedEffect(shown) {
        if (shown) {
            exitScale.snapTo(1f)
            wasShown = true
        } else if (wasShown) {
            exitScale.animateTo(1.2f, tween(AlertMotionMillis, easing = AlertMotionEasing))
            // Allow Glasmio's opacity and scrim to finish on the same frame.
            withFrameNanos { }
            wasShown = false
            closeAction?.invoke()
            closeAction = null
        }
    }

    val materialContext = rememberGlassMaterialContext(inheritLuminance = false)
    CompositionLocalProvider(LocalGlassColors provides colors) {
        GlasmioBackdropProvider(backdrop) {
            ProvideGlassMaterialContext(materialContext) {
            GlasmioAlertDialog(
                visible = shown,
                onDismissRequest = {
                    if (dismissEnabled) close { currentDismiss() }
                },
                title = title,
                buttonLayout = if (buttons.size > 2) {
                    GlasmioAlertButtonLayout.Stacked
                } else {
                    GlasmioAlertButtonLayout.SideBySide
                },
                buttons = buttons.map { button ->
                    GlasmioAlertButtonSpec(
                        label = button.label,
                        onClick = {
                            if (button.closeOnClick) close(button.onClick)
                            else if (closeAction == null) button.onClick()
                        },
                        role = when {
                            button.destructive -> GlasmioAlertButtonRole.Destructive
                            button.cancel -> GlasmioAlertButtonRole.Cancel
                            else -> GlasmioAlertButtonRole.Default
                        },
                        enabled = button.enabled,
                    )
                },
                modifier = modifier.graphicsLayer {
                    scaleX = exitScale.value
                    scaleY = exitScale.value
                },
                content = { content(close) },
            )
            }
        }
    }
}

/**
 * Unified alert dialog: Glasmio on API 31+, custom glass on API 24-30.
 *
 * Use the content callback to close before running an action that removes the dialog.
 * A stable call site can also close by passing `visible = false`.
 *
 * The title is always passed here, not written into [content]. A blank title
 * draws no title row on the legacy path, but Glasmio still reserves an empty
 * headline row, so only pass a blank title when the dialog has no heading.
 */
@Composable
fun MeloXAlertDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    maxHeightFraction: Float? = null,
    buttons: List<MeloXAlertButton> = emptyList(),
    dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit = {},
) {
    val useGlasmio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    if (useGlasmio) {
        MeloXGlasmioAlertDialogImpl(
            visible = visible,
            onDismiss = onDismiss,
            title = title,
            buttons = buttons,
            dismissEnabled = dismissEnabled,
            modifier = modifier,
            content = content,
        )
    } else {
        MeloXGlassDialog(
            visible = visible,
            onDismiss = { if (dismissEnabled) onDismiss() },
            modifier = modifier,
            maxHeightFraction = maxHeightFraction,
            content = {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                content { it() }
                if (buttons.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        buttons.forEach { button ->
                            TextButton(onClick = button.onClick, enabled = button.enabled) {
                                Text(
                                    text = button.label,
                                    color = if (button.destructive) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }
                        }
                    }
                }
            },
        )
    }
}
