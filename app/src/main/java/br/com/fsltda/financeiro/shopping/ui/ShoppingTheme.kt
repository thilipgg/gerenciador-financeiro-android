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
    bgApp = Color(0xFF060913),
    bgCard = Color(0xFF0E1526),
    bgElevated = Color(0xFF162038),
    bgInput = Color(0xFF0B1120),
    border = Color(0xFF233354),
    accent = Color(0xFF60A5FA),
    accentSecondary = Color(0xFF818CF8),
    accentSoft = Color(0xFF17274A),
    onAccent = Color(0xFF051024),
    financeGreen = Color(0xFF2EE6A6),
    financeGreenSoft = Color(0xFF0C2923),
    success = Color(0xFF2EE6A6),
    successSoft = Color(0xFF0C2923),
    onSuccess = Color(0xFF031F16),
    danger = Color(0xFFFF5C7C),
    dangerSoft = Color(0xFF2D1322),
    partnerCyan = Color(0xFF38BDF8),
    partnerCoral = Color(0xFFC084FC),
    textMain = Color(0xFFF0F6FF),
    textMuted = Color(0xFF8DA2C4)
)

/** Variante clara Aurora Blue para leitura nítida e conforto visual no supermercado. */
val LightShoppingColors = ShoppingColors(
    isDark = false,
    bgApp = Color(0xFFEDF3FF),
    bgCard = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFE4EDFF),
    bgInput = Color(0xFFF3F7FF),
    border = Color(0xFFCBD9F5),
    accent = Color(0xFF2563EB),
    accentSecondary = Color(0xFF4F46E5),
    accentSoft = Color(0xFFDBEAFE),
    onAccent = Color(0xFFFFFFFF),
    financeGreen = Color(0xFF059669),
    financeGreenSoft = Color(0xFFD1FAE5),
    success = Color(0xFF059669),
    successSoft = Color(0xFFD1FAE5),
    onSuccess = Color(0xFFFFFFFF),
    danger = Color(0xFFE11D48),
    dangerSoft = Color(0xFFFFE4E6),
    partnerCyan = Color(0xFF0284C7),
    partnerCoral = Color(0xFF7C3AED),
    textMain = Color(0xFF0B1426),
    textMuted = Color(0xFF4B5D7C)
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
            val topGlowHeight = size.height * 0.44f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.partnerCyan.copy(alpha = 0.18f),
                        c.accent.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.80f, 0f),
                    radius = size.width * 0.85f
                ),
                size = Size(size.width, topGlowHeight)
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accentSecondary.copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.15f, size.height * 0.08f),
                    radius = size.width * 0.72f
                ),
                size = Size(size.width, topGlowHeight)
            )
        } else {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accent.copy(alpha = 0.15f),
                        c.accentSecondary.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.80f, 0f),
                    radius = size.width * 0.90f
                ),
                size = Size(size.width, size.height * 0.36f)
            )
        }
    }
}
