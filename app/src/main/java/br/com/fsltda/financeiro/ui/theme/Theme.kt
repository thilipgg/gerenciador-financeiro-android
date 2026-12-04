package br.com.fsltda.financeiro.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Immutable
data class FsExtendedColors(
    val isDark: Boolean,
    val bgApp: Color,
    val bgCard: Color,
    val bgElevated: Color,
    val bgInput: Color,
    val border: Color,
    val primary: Color,
    val primarySoft: Color,
    val success: Color,
    val successSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val info: Color,
    val textMain: Color,
    val textMuted: Color,
    val onPrimary: Color,
    val onSuccess: Color,
    val onDanger: Color
)

/**
 * Opção 1 — Obsidian Neon Tech (Neo-Banking Dark).
 * Fundo obsidiana profundo (#05080C), bordas hairline 1px, destaque esmeralda neon (#2EE6A6) + ciano (#22D3EE).
 */
val DarkFsColors = FsExtendedColors(
    isDark = true,
    bgApp = Color(0xFF05080C),
    bgCard = Color(0xFF0C1219),
    bgElevated = Color(0xFF121C26),
    bgInput = Color(0xFF0F1821),
    border = Color(0xFF1B2B3A),
    primary = Color(0xFF2EE6A6),
    primarySoft = Color(0xFF0D2B24),
    success = Color(0xFF34F5A8),
    successSoft = Color(0xFF0C2A22),
    danger = Color(0xFFFF5C7C),
    dangerSoft = Color(0xFF2D1320),
    warning = Color(0xFFFBBF24),
    warningSoft = Color(0xFF292110),
    info = Color(0xFF22D3EE),
    textMain = Color(0xFFF1F7FA),
    textMuted = Color(0xFF7F97AC),
    onPrimary = Color(0xFF041C15),
    onSuccess = Color(0xFF041C15),
    onDanger = Color(0xFFFFFFFF)
)

/** Variante clara limpa (Ice Mint Tech) para quando o usuário alterna para Tema Claro. */
val LightFsColors = FsExtendedColors(
    isDark = false,
    bgApp = Color(0xFFF2F7F6),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFF7FBFA),
    bgInput = Color(0xFFEAF2F0),
    border = Color(0xFFD0E0DC),
    primary = Color(0xFF059669),
    primarySoft = Color(0xFFD1FAE5),
    success = Color(0xFF059669),
    successSoft = Color(0xFFD1FAE5),
    danger = Color(0xFFE11D48),
    dangerSoft = Color(0xFFFFE4E6),
    warning = Color(0xFFD97706),
    warningSoft = Color(0xFFFEF3C7),
    info = Color(0xFF0891B2),
    textMain = Color(0xFF0B1917),
    textMuted = Color(0xFF526B68),
    onPrimary = Color(0xFFFFFFFF),
    onSuccess = Color(0xFFFFFFFF),
    onDanger = Color(0xFFFFFFFF)
)

val LocalFsColors = staticCompositionLocalOf { DarkFsColors }

private val DarkMaterialScheme = darkColorScheme(
    primary = DarkFsColors.primary,
    onPrimary = DarkFsColors.onPrimary,
    primaryContainer = DarkFsColors.primarySoft,
    onPrimaryContainer = DarkFsColors.primary,
    secondary = DarkFsColors.info,
    onSecondary = Color(0xFF041A22),
    secondaryContainer = DarkFsColors.primarySoft,
    onSecondaryContainer = DarkFsColors.primary,
    tertiary = DarkFsColors.info,
    onTertiary = Color(0xFF041A22),
    tertiaryContainer = DarkFsColors.bgElevated,
    onTertiaryContainer = DarkFsColors.textMain,
    background = DarkFsColors.bgApp,
    onBackground = DarkFsColors.textMain,
    surface = DarkFsColors.bgCard,
    onSurface = DarkFsColors.textMain,
    surfaceVariant = DarkFsColors.bgElevated,
    onSurfaceVariant = DarkFsColors.textMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = DarkFsColors.bgApp,
    surfaceContainerLow = DarkFsColors.bgCard,
    surfaceContainer = DarkFsColors.bgCard,
    surfaceContainerHigh = DarkFsColors.bgElevated,
    surfaceContainerHighest = Color(0xFF182532),
    error = DarkFsColors.danger,
    onError = Color.White,
    errorContainer = DarkFsColors.dangerSoft,
    onErrorContainer = DarkFsColors.danger,
    outline = DarkFsColors.border,
    outlineVariant = DarkFsColors.border
)

private val LightMaterialScheme = lightColorScheme(
    primary = LightFsColors.primary,
    onPrimary = LightFsColors.onPrimary,
    primaryContainer = LightFsColors.primarySoft,
    onPrimaryContainer = LightFsColors.primary,
    secondary = LightFsColors.info,
    onSecondary = Color.White,
    secondaryContainer = LightFsColors.primarySoft,
    onSecondaryContainer = LightFsColors.primary,
    tertiary = LightFsColors.info,
    onTertiary = Color.White,
    tertiaryContainer = LightFsColors.bgElevated,
    onTertiaryContainer = LightFsColors.textMain,
    background = LightFsColors.bgApp,
    onBackground = LightFsColors.textMain,
    surface = LightFsColors.bgCard,
    onSurface = LightFsColors.textMain,
    surfaceVariant = LightFsColors.bgElevated,
    onSurfaceVariant = LightFsColors.textMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = LightFsColors.bgCard,
    surfaceContainerLow = LightFsColors.bgElevated,
    surfaceContainer = LightFsColors.bgCard,
    surfaceContainerHigh = LightFsColors.bgCard,
    surfaceContainerHighest = LightFsColors.bgInput,
    error = LightFsColors.danger,
    onError = Color.White,
    errorContainer = LightFsColors.dangerSoft,
    onErrorContainer = LightFsColors.danger,
    outline = LightFsColors.border,
    outlineVariant = LightFsColors.border
)

object FsTheme {
    val colors: FsExtendedColors
        @Composable get() = LocalFsColors.current
}

@Composable
fun GerenciadorFinanceiroTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val fsColors = if (darkTheme) DarkFsColors else LightFsColors
    val materialScheme = if (darkTheme) DarkMaterialScheme else LightMaterialScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalFsColors provides fsColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content
        )
    }
}
