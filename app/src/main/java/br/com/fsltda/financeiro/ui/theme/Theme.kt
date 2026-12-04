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
    val onSuccess: Color,
    val onDanger: Color
)

val DarkFsColors = FsExtendedColors(
    isDark = true,
    bgApp = Color(0xFF07152D),
    bgCard = Color(0xFF10264A),
    bgElevated = Color(0xFF163362),
    bgInput = Color(0xFF142D56),
    border = Color(0x2EAED7FF),
    primary = Color(0xFF4E9EFF),
    primarySoft = Color(0xFF18386B),
    success = Color(0xFF34D399),
    successSoft = Color(0xFF10373F),
    danger = Color(0xFFFF6B8A),
    dangerSoft = Color(0xFF3A1F38),
    warning = Color(0xFFFBBF24),
    warningSoft = Color(0xFF2B2C2E),
    info = Color(0xFF6AB6FF),
    textMain = Color(0xFFF4F8FF),
    textMuted = Color(0xFFA7BDDB),
    onSuccess = Color(0xFF052418),
    onDanger = Color(0xFFFFFFFF)
)

val LightFsColors = FsExtendedColors(
    isDark = false,
    bgApp = Color(0xFFEAF1FF),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFF4F8FF),
    bgInput = Color(0xFFEEF4FF),
    border = Color(0x292F5AA0),
    primary = Color(0xFF2563EB),
    primarySoft = Color(0xFFDCEAFF),
    success = Color(0xFF16A34A),
    successSoft = Color(0xFFDDF6E8),
    danger = Color(0xFFE11D48),
    dangerSoft = Color(0xFFFCE2E8),
    warning = Color(0xFFD97706),
    warningSoft = Color(0xFFFEF3C7),
    info = Color(0xFF2563EB),
    textMain = Color(0xFF0F1E3A),
    textMuted = Color(0xFF5A6F92),
    onSuccess = Color(0xFFFFFFFF),
    onDanger = Color(0xFFFFFFFF)
)

val LocalFsColors = staticCompositionLocalOf { DarkFsColors }

private val DarkMaterialScheme = darkColorScheme(
    primary = DarkFsColors.primary,
    onPrimary = Color(0xFF041A36),
    primaryContainer = DarkFsColors.primarySoft,
    onPrimaryContainer = DarkFsColors.textMain,
    secondary = DarkFsColors.success,
    onSecondary = DarkFsColors.onSuccess,
    secondaryContainer = DarkFsColors.primarySoft,
    onSecondaryContainer = Color(0xFFDCEEFF),
    tertiary = DarkFsColors.info,
    onTertiary = Color(0xFF041A36),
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
    surfaceContainerHighest = Color(0xFF1C3D72),
    error = DarkFsColors.danger,
    onError = Color.White,
    errorContainer = DarkFsColors.dangerSoft,
    onErrorContainer = DarkFsColors.danger,
    outline = DarkFsColors.border,
    outlineVariant = DarkFsColors.border
)

private val LightMaterialScheme = lightColorScheme(
    primary = LightFsColors.primary,
    onPrimary = Color.White,
    primaryContainer = LightFsColors.primarySoft,
    onPrimaryContainer = LightFsColors.textMain,
    secondary = LightFsColors.success,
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
