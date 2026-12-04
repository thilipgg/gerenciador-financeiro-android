package br.com.fsltda.financeiro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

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
    val textMuted: Color
)

val DarkFsColors = FsExtendedColors(
    isDark = true,
    bgApp = Color(0xFF07152D),
    bgCard = Color(0xFF10264A),
    bgElevated = Color(0xFF15315E),
    bgInput = Color(0x18FFFFFF),
    border = Color(0x28AED7FF),
    primary = Color(0xFF4E9EFF),
    primarySoft = Color(0x294E9EFF),
    success = Color(0xFF4EE58E),
    successSoft = Color(0x244EE58E),
    danger = Color(0xFFFF7894),
    dangerSoft = Color(0x24FF7894),
    warning = Color(0xFFFFC45D),
    warningSoft = Color(0x24FFC45D),
    info = Color(0xFF6AB6FF),
    textMain = Color(0xFFF4F8FF),
    textMuted = Color(0xFFA7BDDB)
)

val LightFsColors = FsExtendedColors(
    isDark = false,
    bgApp = Color(0xFFEAF1FF),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFF4F8FF),
    bgInput = Color(0x142F6FD6),
    border = Color(0x292F5AA0),
    primary = Color(0xFF2F6FD6),
    primarySoft = Color(0x1F2F6FD6),
    success = Color(0xFF1FAE66),
    successSoft = Color(0x1F1FAE66),
    danger = Color(0xFFE0405C),
    dangerSoft = Color(0x1FE0405C),
    warning = Color(0xFFC9891A),
    warningSoft = Color(0x24C9891A),
    info = Color(0xFF2F6FD6),
    textMain = Color(0xFF10203F),
    textMuted = Color(0xFF5C7194)
)

val LocalFsColors = staticCompositionLocalOf { DarkFsColors }

private val DarkMaterialScheme = darkColorScheme(
    primary = DarkFsColors.primary,
    onPrimary = Color.White,
    secondary = DarkFsColors.success,
    background = DarkFsColors.bgApp,
    surface = DarkFsColors.bgCard,
    surfaceVariant = DarkFsColors.bgElevated,
    onBackground = DarkFsColors.textMain,
    onSurface = DarkFsColors.textMain,
    onSurfaceVariant = DarkFsColors.textMuted,
    error = DarkFsColors.danger,
    outline = DarkFsColors.border
)

private val LightMaterialScheme = lightColorScheme(
    primary = LightFsColors.primary,
    onPrimary = Color.White,
    secondary = LightFsColors.success,
    background = LightFsColors.bgApp,
    surface = LightFsColors.bgCard,
    surfaceVariant = LightFsColors.bgElevated,
    onBackground = LightFsColors.textMain,
    onSurface = LightFsColors.textMain,
    onSurfaceVariant = LightFsColors.textMuted,
    error = LightFsColors.danger,
    outline = LightFsColors.border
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

    CompositionLocalProvider(LocalFsColors provides fsColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content
        )
    }
}
