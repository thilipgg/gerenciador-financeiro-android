package br.com.fsltda.financeiro.shopping.ui

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class ShoppingColors(
    val isDark: Boolean,
    val bgApp: Color,
    val bgCard: Color,
    val bgElevated: Color,
    val bgInput: Color,
    val border: Color,
    val accent: Color,
    val accentSecondary: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val financeGreen: Color,
    val financeGreenSoft: Color,
    val success: Color,
    val successSoft: Color,
    val onSuccess: Color,
    val danger: Color,
    val dangerSoft: Color,
    val partnerCyan: Color,
    val partnerCoral: Color,
    val textMain: Color,
    val textMuted: Color
)

val DarkShoppingColors = ShoppingColors(
    isDark = true,
    bgApp = Color(0xFF05080C),
    bgCard = Color(0xFF0C1219),
    bgElevated = Color(0xFF121C26),
    bgInput = Color(0xFF0F1821),
    border = Color(0xFF1B2B3A),
    accent = Color(0xFFFBBF24),
    accentSecondary = Color(0xFFFB923C),
    accentSoft = Color(0xFF292110),
    onAccent = Color(0xFF1A1103),
    financeGreen = Color(0xFF2EE6A6),
    financeGreenSoft = Color(0xFF0D2B24),
    success = Color(0xFF34F5A8),
    successSoft = Color(0xFF0C2A22),
    onSuccess = Color(0xFF031F16),
    danger = Color(0xFFFF5C7C),
    dangerSoft = Color(0xFF2D1320),
    partnerCyan = Color(0xFF22D3EE),
    partnerCoral = Color(0xFFFB7185),
    textMain = Color(0xFFF1F7FA),
    textMuted = Color(0xFF7F97AC)
)

/** Variante clara Warm Sand para leitura confortável sob luz forte de supermercado. */
val LightShoppingColors = ShoppingColors(
    isDark = false,
    bgApp = Color(0xFFFFFBF5),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFFFF4E3),
    bgInput = Color(0xFFF7EFE2),
    border = Color(0xFFE7D6BE),
    accent = Color(0xFFD97706),
    accentSecondary = Color(0xFFEA580C),
    accentSoft = Color(0xFFFEF3C7),
    onAccent = Color(0xFFFFFFFF),
    financeGreen = Color(0xFF059669),
    financeGreenSoft = Color(0xFFD1FAE5),
    success = Color(0xFF059669),
    successSoft = Color(0xFFD1FAE5),
    onSuccess = Color(0xFFFFFFFF),
    danger = Color(0xFFE11D48),
    dangerSoft = Color(0xFFFFE4E6),
    partnerCyan = Color(0xFF0891B2),
    partnerCoral = Color(0xFFE11D48),
    textMain = Color(0xFF1C140A),
    textMuted = Color(0xFF6E5D48)
)

private val DarkShoppingMaterialScheme = darkColorScheme(
    primary = DarkShoppingColors.accent,
    onPrimary = DarkShoppingColors.onAccent,
    primaryContainer = DarkShoppingColors.accentSoft,
    onPrimaryContainer = DarkShoppingColors.accent,
    secondary = DarkShoppingColors.partnerCyan,
    onSecondary = Color(0xFF041A22),
    secondaryContainer = DarkShoppingColors.bgElevated,
    onSecondaryContainer = DarkShoppingColors.textMain,
    tertiary = DarkShoppingColors.financeGreen,
    onTertiary = DarkShoppingColors.onSuccess,
    tertiaryContainer = DarkShoppingColors.financeGreenSoft,
    onTertiaryContainer = DarkShoppingColors.financeGreen,
    background = DarkShoppingColors.bgApp,
    onBackground = DarkShoppingColors.textMain,
    surface = DarkShoppingColors.bgCard,
    onSurface = DarkShoppingColors.textMain,
    surfaceVariant = DarkShoppingColors.bgElevated,
    onSurfaceVariant = DarkShoppingColors.textMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = DarkShoppingColors.bgApp,
    surfaceContainerLow = DarkShoppingColors.bgCard,
    surfaceContainer = DarkShoppingColors.bgCard,
    surfaceContainerHigh = DarkShoppingColors.bgElevated,
    surfaceContainerHighest = Color(0xFF182532),
    error = DarkShoppingColors.danger,
    onError = Color.White,
    errorContainer = DarkShoppingColors.dangerSoft,
    onErrorContainer = DarkShoppingColors.danger,
    outline = DarkShoppingColors.border,
    outlineVariant = DarkShoppingColors.border
)

private val LightShoppingMaterialScheme = lightColorScheme(
    primary = LightShoppingColors.accent,
    onPrimary = LightShoppingColors.onAccent,
    primaryContainer = LightShoppingColors.accentSoft,
    onPrimaryContainer = LightShoppingColors.accent,
    secondary = LightShoppingColors.partnerCyan,
    onSecondary = Color.White,
    secondaryContainer = LightShoppingColors.bgElevated,
    onSecondaryContainer = LightShoppingColors.textMain,
    tertiary = LightShoppingColors.financeGreen,
    onTertiary = LightShoppingColors.onSuccess,
    tertiaryContainer = LightShoppingColors.financeGreenSoft,
    onTertiaryContainer = LightShoppingColors.financeGreen,
    background = LightShoppingColors.bgApp,
    onBackground = LightShoppingColors.textMain,
    surface = LightShoppingColors.bgCard,
    onSurface = LightShoppingColors.textMain,
    surfaceVariant = LightShoppingColors.bgElevated,
    onSurfaceVariant = LightShoppingColors.textMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = LightShoppingColors.bgCard,
    surfaceContainerLow = LightShoppingColors.bgElevated,
    surfaceContainer = LightShoppingColors.bgCard,
    surfaceContainerHigh = LightShoppingColors.bgCard,
    surfaceContainerHighest = LightShoppingColors.bgInput,
    error = LightShoppingColors.danger,
    onError = Color.White,
    errorContainer = LightShoppingColors.dangerSoft,
    onErrorContainer = LightShoppingColors.danger,
    outline = LightShoppingColors.border,
    outlineVariant = LightShoppingColors.border
)

val LocalShoppingColors = staticCompositionLocalOf { DarkShoppingColors }

object ShopTheme {
    val colors: ShoppingColors
        @Composable
        get() = LocalShoppingColors.current
}

@Composable
fun ShoppingTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val sc = if (darkTheme) DarkShoppingColors else LightShoppingColors
    val materialScheme = if (darkTheme) DarkShoppingMaterialScheme else LightShoppingMaterialScheme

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

    CompositionLocalProvider(LocalShoppingColors provides sc) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content
        )
    }
}

@Composable
fun ShoppingTechBackdrop(modifier: Modifier = Modifier) {
    val c = ShopTheme.colors
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = c.bgApp)
        if (c.isDark) {
            val topGlowHeight = size.height * 0.38f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accent.copy(alpha = 0.20f),
                        c.accentSecondary.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, 0f),
                    radius = size.width * 0.92f
                ),
                size = Size(size.width, topGlowHeight)
            )
            val step = 22.dp.toPx()
            val meshH = (size.height * 0.24f).coerceAtMost(210.dp.toPx())
            var y = step
            while (y < meshH) {
                val alpha = ((1f - y / meshH) * 0.085f).coerceAtLeast(0f)
                drawLine(
                    color = c.accent.copy(alpha = alpha),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.8.dp.toPx()
                )
                y += step
            }
            var x = step
            while (x < size.width) {
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = listOf(c.accent.copy(alpha = 0.07f), Color.Transparent),
                        startY = 0f,
                        endY = meshH
                    ),
                    start = Offset(x, 0f),
                    end = Offset(x, meshH),
                    strokeWidth = 0.8.dp.toPx()
                )
                x += step
            }
        } else {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(c.accent.copy(alpha = 0.11f), Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.28f
                )
            )
        }
    }
}
