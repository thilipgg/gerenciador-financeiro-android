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

/** Opção 1 — Gemini Obsidian Pure (Compras Lavanda/Periwinkle #B3A7FF sobre grafite neutro #131314). */
val DarkShoppingColors = ShoppingColors(
    isDark = true,
    bgApp = Color(0xFF131314),
    bgCard = Color(0xFF1E1F20),
    bgElevated = Color(0xFF282A2C),
    bgInput = Color(0xFF171819),
    border = Color(0xFF333537),
    accent = Color(0xFFB3A7FF),
    accentSecondary = Color(0xFF8AB4F8),
    accentSoft = Color(0xFF262142),
    onAccent = Color(0xFF1D1147),
    financeGreen = Color(0xFF8AB4F8),
    financeGreenSoft = Color(0xFF1B2B44),
    success = Color(0xFF6DD58C),
    successSoft = Color(0xFF162E22),
    onSuccess = Color(0xFF082E17),
    danger = Color(0xFFF28B82),
    dangerSoft = Color(0xFF381E1E),
    partnerCyan = Color(0xFF8AB4F8),
    partnerCoral = Color(0xFFD7AEFB),
    textMain = Color(0xFFE3E3E3),
    textMuted = Color(0xFFA8ABB0)
)

/** Variante clara Gemini Clean Ice para leitura nítida e conforto visual no supermercado. */
val LightShoppingColors = ShoppingColors(
    isDark = false,
    bgApp = Color(0xFFF8FAFD),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFEEF2F7),
    bgInput = Color(0xFFF3F6FB),
    border = Color(0xFFDCE3EC),
    accent = Color(0xFF5B4BDB),
    accentSecondary = Color(0xFF1A73E8),
    accentSoft = Color(0xFFEFEAFE),
    onAccent = Color(0xFFFFFFFF),
    financeGreen = Color(0xFF1A73E8),
    financeGreenSoft = Color(0xFFE8F0FE),
    success = Color(0xFF146C2E),
    successSoft = Color(0xFFE6F4EA),
    onSuccess = Color(0xFFFFFFFF),
    danger = Color(0xFFC5221F),
    dangerSoft = Color(0xFFFCE8E6),
    partnerCyan = Color(0xFF1A73E8),
    partnerCoral = Color(0xFF9334E6),
    textMain = Color(0xFF1F1F1F),
    textMuted = Color(0xFF5F6368)
)

private val DarkShoppingMaterialScheme = darkColorScheme(
    primary = DarkShoppingColors.accent,
    onPrimary = DarkShoppingColors.onAccent,
    primaryContainer = DarkShoppingColors.accentSoft,
    onPrimaryContainer = DarkShoppingColors.accent,
    secondary = DarkShoppingColors.partnerCyan,
    onSecondary = Color(0xFF062E6F),
    secondaryContainer = DarkShoppingColors.bgElevated,
    onSecondaryContainer = DarkShoppingColors.textMain,
    tertiary = DarkShoppingColors.success,
    onTertiary = DarkShoppingColors.onSuccess,
    tertiaryContainer = DarkShoppingColors.successSoft,
    onTertiaryContainer = DarkShoppingColors.success,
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
    surfaceContainerHighest = Color(0xFF333537),
    error = DarkShoppingColors.danger,
    onError = Color(0xFF3C0807),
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
            val topGlowHeight = size.height * 0.44f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accent.copy(alpha = 0.13f),
                        c.accentSecondary.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.82f, 0f),
                    radius = size.width * 0.85f
                ),
                size = Size(size.width, topGlowHeight)
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accentSecondary.copy(alpha = 0.09f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.12f, size.height * 0.08f),
                    radius = size.width * 0.72f
                ),
                size = Size(size.width, topGlowHeight)
            )
        } else {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accent.copy(alpha = 0.09f),
                        c.accentSecondary.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.82f, 0f),
                    radius = size.width * 0.90f
                ),
                size = Size(size.width, size.height * 0.36f)
            )
        }
    }
}
