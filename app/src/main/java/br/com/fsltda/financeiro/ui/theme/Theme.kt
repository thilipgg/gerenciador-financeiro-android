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
 * Opção 1 — Gemini Obsidian Pure (Finanças Azul Gemini + Verde Sálvia calmo).
 * Fundo base grafite aveludado (#131314), superfícies (#1E1F20 / #282A2C), destaque Azul Gemini (#8AB4F8).
 */
val DarkFsColors = FsExtendedColors(
    isDark = true,
    bgApp = Color(0xFF131314),
    bgCard = Color(0xFF1E1F20),
    bgElevated = Color(0xFF282A2C),
    bgInput = Color(0xFF171819),
    border = Color(0xFF333537),
    primary = Color(0xFF8AB4F8),
    primarySoft = Color(0xFF1B2B44),
    success = Color(0xFF6DD58C),
    successSoft = Color(0xFF162E22),
    danger = Color(0xFFF28B82),
    dangerSoft = Color(0xFF381E1E),
    warning = Color(0xFFFCD06B),
    warningSoft = Color(0xFF332914),
    info = Color(0xFFA8C7FA),
    textMain = Color(0xFFE3E3E3),
    textMuted = Color(0xFFA8ABB0),
    onPrimary = Color(0xFF062E6F),
    onSuccess = Color(0xFF082E17),
    onDanger = Color(0xFF3C0807)
)

/** Variante clara Gemini Clean Ice para o módulo Finanças. */
val LightFsColors = FsExtendedColors(
    isDark = false,
    bgApp = Color(0xFFF8FAFD),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFEEF2F7),
    bgInput = Color(0xFFF3F6FB),
    border = Color(0xFFDCE3EC),
    primary = Color(0xFF1A73E8),
    primarySoft = Color(0xFFE8F0FE),
    success = Color(0xFF146C2E),
    successSoft = Color(0xFFE6F4EA),
    danger = Color(0xFFC5221F),
    dangerSoft = Color(0xFFFCE8E6),
    warning = Color(0xFFB06000),
    warningSoft = Color(0xFFFEF7E0),
    info = Color(0xFF4285F4),
    textMain = Color(0xFF1F1F1F),
    textMuted = Color(0xFF5F6368),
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
    onSecondary = Color(0xFF062E6F),
    secondaryContainer = DarkFsColors.primarySoft,
    onSecondaryContainer = DarkFsColors.primary,
    tertiary = DarkFsColors.success,
    onTertiary = DarkFsColors.onSuccess,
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
    surfaceContainerHighest = Color(0xFF333537),
    error = DarkFsColors.danger,
    onError = DarkFsColors.onDanger,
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
