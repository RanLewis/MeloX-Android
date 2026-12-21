package com.lladlam.melox.ui.glass

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem

/**
 * Glasmio-backed branch. Kept in its own file so the Android 7-11 path never
 * needs to resolve Glasmio classes while composing a menu.
 */
@RequiresApi(Build.VERSION_CODES.S)
@Composable
internal fun MeloXGlasmioSelectionMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    items: List<MeloXGlassSelectionItem>,
    modifier: Modifier,
    anchorEnabled: Boolean,
    anchor: @Composable (onClick: () -> Unit) -> Unit,
) {
    val isDark = isMeloXDarkTheme()
    val accent = MaterialTheme.colorScheme.primary
    val glassColors = remember(isDark, accent) {
        defaultGlassColors(isDark = isDark, accent = accent)
    }
    val glassAppearance = remember { GlassAppearance(liquidGlassEnabled = true) }
    val fallbackBackdrop = rememberCanvasBackdrop(MaterialTheme.colorScheme.background)
    // 菜单是 Popup（独立窗口），同样需要跨窗口坐标换算。
    val backdrop = io.github.neoruaa.glasmio.glass.rememberCrossWindowBackdrop(
        LocalPlayerGlasmioBackdrop.current ?: fallbackBackdrop,
    )
    MeloXGlasmioCaptureWhile(expanded)

    CompositionLocalProvider(
        LocalGlassColors provides glassColors,
        LocalGlassAppearance provides glassAppearance,
        LocalGlassBackdrop provides backdrop,
        LocalBlurBackdrop provides backdrop,
    ) {
        GlasmioMenu(
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            itemCount = items.size,
            modifier = modifier,
            backdrop = backdrop,
            // 默认宽度扣掉左侧勾选位与内边距后，文字区只剩 ~120dp（7 个汉字就被省略号）。
            // 给一个更宽的固定值，配合下面的「短标题 + 副标题」写法，长条目也能读全。
            menuWidth = 232.dp,
            exportChildBackdrop = false,
            // The shared wrappers already own the click/long-press gesture for
            // their anchors. Disable Glasmio's built-in hold-to-open gesture so
            // it cannot fire on top of the caller's gesture (notably the
            // long-press-only message bubble), while still using the anchor for
            // source capture and morphing.
            anchorEnabled = false,
            anchor = { _ -> anchor { if (anchorEnabled) onExpandedChange(!expanded) } },
        ) { childBackdrop, close ->
            // ⚠ 不要在这里再套 Column + verticalScroll：Glasmio 的底板高度是按 itemCount
            //   估算的，外层自带的滚动容器会让内容行高与估算不一致，最后一行会被底板切断。
            items.forEach { item ->
                val (title, subtitle) = splitMenuTitle(item.title)
                GlasmioMenuItem(
                    title = title,
                    subtitle = subtitle,
                    onClick = {
                        close()
                        item.onClick()
                    },
                    // 勾选改到右侧、使用强调色（参考 iOS 的菜单位置），
                    // 左侧不再占一整列，文字区也因此变宽。
                    checked = null,
                    enabled = item.enabled,
                    backdrop = childBackdrop,
                    trailing = if (item.checked == true) {
                        {
                            MeloXSymbolIcon(
                                symbol = MeloXSymbol.Check,
                                modifier = Modifier.size(17.dp),
                                color = accent,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/**
 * 长标题拆成「短标题 + 副标题」。
 *
 * 参考 iOS 菜单的写法：主行只留最短的可读片段，括号里的补充、`· xxx` 这类
 * 细节降到副标题，避免整行被省略号吃掉。
 */
private fun splitMenuTitle(title: String): Pair<String, String?> {
    val trimmed = title.trim()
    val markers = listOf("（", " (" , " · ")
    for (marker in markers) {
        val index = trimmed.indexOf(marker)
        if (index <= 0) continue
        val head = trimmed.substring(0, index).trim()
        val tail = trimmed.substring(index).trim()
        if (head.length >= 1 && tail.isNotBlank()) return head to tail
    }
    return trimmed to null
}
