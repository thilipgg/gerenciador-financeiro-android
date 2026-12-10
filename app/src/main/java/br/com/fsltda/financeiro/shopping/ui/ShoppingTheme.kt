package br.com.fsltda.financeiro.shopping.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import br.com.fsltda.financeiro.ui.theme.GerenciadorFinanceiroTheme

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
    danger = Color(0xFFE11D48),
    dangerSoft = Color(0xFFFFE4E6),
    partnerCyan = Color(0xFF0891B2),
    partnerCoral = Color(0xFFE11D48),
    textMain = Color(0xFF1C140A),
    textMuted = Color(0xFF6E5D48)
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
    GerenciadorFinanceiroTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(LocalShoppingColors provides sc) {
            content()
        }
    }
}

@Composable
fun ShoppingTechBackdrop(modifier: Modifier = Modifier) {
    val c = ShopTheme.colors
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = c.bgApp)
        if (c.isDark) {
            val topGlowHeight = size.height * 0.36f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.accent.copy(alpha = 0.20f),
                        c.accentSecondary.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, 0f),
                    radius = size.width * 0.90f
                ),
                size = Size(size.width, topGlowHeight)
            )
            val step = 22.dp.toPx()
            val meshH = (size.height * 0.22f).coerceAtMost(200.dp.toPx())
            var y = step
            while (y < meshH) {
                val alpha = ((1f - y / meshH) * 0.08f).coerceAtLeast(0f)
                drawLine(
                    color = c.accent.copy(alpha = alpha),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.8.dp.toPx()
                )
                y += step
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
