package io.github.onimaimai.hyperautotask.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.platformDynamicColors

/**
 * 跟随系统深浅色与 Monet 取色的 Miuix 主题。
 */
@Composable
fun HyperAutoTaskTheme(content: @Composable () -> Unit) {
    val isDark = isSystemInDarkTheme()
    val keyColor = platformDynamicColors(isDark).primary
    val controller = remember(isDark, keyColor) {
        ThemeController(
            colorSchemeMode = if (isDark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
            keyColor = keyColor,
            colorSpec = ThemeColorSpec.Spec2025,
            isDark = isDark,
        )
    }
    MiuixTheme(colors = controller.currentColors(), content = content)
}
