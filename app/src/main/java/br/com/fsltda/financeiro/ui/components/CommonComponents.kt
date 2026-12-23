package br.com.fsltda.financeiro.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.AppUser
import br.com.fsltda.financeiro.model.VariationReport
import br.com.fsltda.financeiro.ui.theme.FsTheme
import coil.compose.AsyncImage

/**
 * Fundo assinatura Obsidian Neon Tech: brilho esmeralda/ciano no topo com malha geométrica sutil.
 */
@Composable
fun ObsidianTechBackdrop(modifier: Modifier = Modifier) {
    val c = FsTheme.colors
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = c.bgApp)
        if (c.isDark) {
            val topGlowHeight = size.height * 0.44f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.primary.copy(alpha = 0.12f),
                        c.info.copy(alpha = 0.05f),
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
                        c.success.copy(alpha = 0.06f),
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
                        c.primary.copy(alpha = 0.08f),
                        c.info.copy(alpha = 0.04f),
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

@Composable
fun FsLogoBadge(size: Dp = 42.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val scale = w / 64f

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF1E2A3F), Color(0xFF181A20), Color(0xFF131314)),
                start = Offset(6f * scale, 4f * scale),
                end = Offset(58f * scale, 60f * scale)
            ),
            topLeft = Offset(2f * scale, 2f * scale),
            size = Size(60f * scale, 60f * scale),
            cornerRadius = CornerRadius(16f * scale, 16f * scale)
        )

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF8AB4F8).copy(alpha = 0.75f), Color(0xFFB3A7FF).copy(alpha = 0.35f)),
                start = Offset(0f, 0f),
                end = Offset(w, w)
            ),
            topLeft = Offset(2.75f * scale, 2.75f * scale),
            size = Size(58.5f * scale, 58.5f * scale),
            cornerRadius = CornerRadius(15.25f * scale, 15.25f * scale),
            style = Stroke(width = 1.6f * scale)
        )

        drawRoundRect(
            color = Color(0xFFB3A7FF).copy(alpha = 0.70f),
            topLeft = Offset(14f * scale, 38f * scale),
            size = Size(8.5f * scale, 12f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )
        drawRoundRect(
            color = Color(0xFF8AB4F8).copy(alpha = 0.88f),
            topLeft = Offset(27.75f * scale, 31f * scale),
            size = Size(8.5f * scale, 19f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )
        drawRoundRect(
            color = Color(0xFF6DD58C),
            topLeft = Offset(41.5f * scale, 23f * scale),
            size = Size(8.5f * scale, 27f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )

        val trendBrush = Brush.linearGradient(
            colors = listOf(Color(0xFF8AB4F8), Color(0xFF6DD58C)),
            start = Offset(14f * scale, 36f * scale),
            end = Offset(50f * scale, 14f * scale)
        )
        val trendPath = Path().apply {
            moveTo(14.5f * scale, 31.5f * scale)
            lineTo(26f * scale, 23.5f * scale)
            lineTo(34.5f * scale, 26.5f * scale)
            lineTo(48f * scale, 14.5f * scale)
        }
        drawPath(
            path = trendPath,
            brush = trendBrush,
            style = Stroke(width = 3.4f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val arrowHead = Path().apply {
            moveTo(40.5f * scale, 14f * scale)
            lineTo(48.5f * scale, 14f * scale)
            lineTo(48.5f * scale, 22f * scale)
        }
        drawPath(
            path = arrowHead,
            brush = trendBrush,
            style = Stroke(width = 3.4f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    highlightAccent: Boolean = false,
    auroraHero: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = FsTheme.colors
    val borderBrush = when {
        auroraHero && c.isDark -> Brush.linearGradient(
            colors = listOf(
                c.primary.copy(alpha = 0.36f),
                c.info.copy(alpha = 0.22f),
                c.border
            )
        )
        auroraHero -> Brush.linearGradient(
            colors = listOf(
                Color(0xFFC2D7FA),
                Color(0xFFDCE3EC)
            )
        )
        c.isDark -> Brush.verticalGradient(
            colors = listOf(
                if (highlightAccent) c.primary.copy(alpha = 0.42f) else c.border.copy(alpha = 0.90f),
                c.border,
                c.border.copy(alpha = 0.65f)
            )
        )
        else -> Brush.verticalGradient(colors = listOf(c.border, c.border))
    }
    val heroBrush = if (auroraHero) {
        Brush.linearGradient(
            colors = if (c.isDark) {
                listOf(
                    Color(0xFF1A2333),
                    Color(0xFF1E1F20),
                    Color(0xFF192229)
                )
            } else {
                listOf(
                    Color(0xFFE8F0FE),
                    Color(0xFFFFFFFF),
                    Color(0xFFF0F6FF)
                )
            }
        )
    } else null
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = when {
            auroraHero -> Color.Transparent
            c.isDark -> c.bgCard.copy(alpha = 0.86f)
            else -> c.bgCard.copy(alpha = 0.94f)
        },
        border = BorderStroke(1.dp, borderBrush),
        shadowElevation = if (c.isDark) 8.dp else 3.dp
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (heroBrush != null) {
                        Modifier
                            .fillMaxWidth()
                            .background(heroBrush)
                    } else {
                        Modifier
                    }
                )
                .padding(padding),
            content = content
        )
    }
}

@Composable
fun AppTopHeader(
    user: AppUser,
    isDemoMode: Boolean,
    avatarUri: String?,
    isPrivacyMode: Boolean,
    notificationBadgeCount: Int,
    hasOverdueAlerts: Boolean,
    hasAvailableUpdate: Boolean = false,
    onAvatarClick: () -> Unit,
    onPrivacyToggle: () -> Unit,
    onNotificationsClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onOpenShoppingClick: (() -> Unit)? = null,
    shoppingPendingCount: Int = 0
) {
    val c = FsTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (c.isDark) c.bgInput.copy(alpha = 0.92f)
                    else Color.White.copy(alpha = 0.94f)
                )
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(c.bgElevated)
                        .border(1.dp, c.border, RoundedCornerShape(13.dp))
                        .clickable(onClick = onAvatarClick),
                    contentAlignment = Alignment.Center
                ) {
                    if (!avatarUri.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUri,
                            contentDescription = "Foto do perfil",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        FsLogoBadge(size = 36.dp)
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "F.S. Finanças",
                            color = c.textMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            letterSpacing = 0.4.sp,
                            maxLines = 1
                        )
                        if (isDemoMode) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = c.warningSoft,
                                border = BorderStroke(1.dp, c.warning.copy(alpha = 0.35f)),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "Visitante",
                                    color = c.warning,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "Olá, ${user.displayName}",
                        color = c.textMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HeaderIconButton(
                    icon = if (isPrivacyMode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    tint = if (isPrivacyMode) c.warning else c.textMuted,
                    contentDescription = "Modo privacidade (ocultar saldos)",
                    onClick = onPrivacyToggle
                )

                // Sininho — Central de Notificações com contador
                Box {
                    HeaderIconButton(
                        icon = if (notificationBadgeCount > 0) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        tint = when {
                            hasOverdueAlerts -> c.danger
                            notificationBadgeCount > 0 -> c.primary
                            else -> c.textMuted
                        },
                        contentDescription = "Central de notificações",
                        onClick = onNotificationsClick
                    )
                    if (notificationBadgeCount > 0) {
                        val badgeColor = if (hasOverdueAlerts) c.danger else c.primary
                        val badgeTextColor = if (hasOverdueAlerts) Color.White else c.onPrimary
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 3.dp, y = (-3).dp)
                                .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor)
                                .border(1.5.dp, c.bgApp, RoundedCornerShape(999.dp))
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (notificationBadgeCount > 9) "9+" else notificationBadgeCount.toString(),
                                color = badgeTextColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 10.sp
                            )
                        }
                    }
                }

                // Engrenagem — Configurações do aplicativo
                Box {
                    HeaderIconButton(
                        icon = Icons.Rounded.Settings,
                        tint = if (hasAvailableUpdate) c.primary else c.textMain,
                        contentDescription = "Configurações do aplicativo",
                        onClick = onSettingsClick
                    )
                    if (hasAvailableUpdate) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(c.primary)
                                .border(1.dp, c.bgApp, CircleShape)
                        )
                    }
                }
            }
        }
        if (onOpenShoppingClick != null) {
            Spacer(modifier = Modifier.height(10.dp))
            AppModeSwitcher(
                activeModule = AppModule.FINANCE,
                shoppingPendingCount = shoppingPendingCount,
                trackBg = c.bgInput,
                trackBorder = c.border,
                financeAccent = c.primary,
                financeSoft = c.primarySoft,
                shoppingAccent = if (c.isDark) Color(0xFFB3A7FF) else Color(0xFF5B4BDB),
                shoppingSoft = if (c.isDark) Color(0xFF262142) else Color(0xFFEFEAFE),
                shoppingOnAccent = if (c.isDark) Color(0xFF1D1147) else Color.White,
                textMuted = c.textMuted,
                onSelectFinance = {},
                onSelectShopping = onOpenShoppingClick,
                modifier = Modifier.fillMaxWidth(),
                financeAccentSecondary = c.info,
                financeOnAccent = c.onPrimary,
                shoppingAccentSecondary = if (c.isDark) Color(0xFF8AB4F8) else Color(0xFF1A73E8)
            )
        }
        }
        HorizontalDivider(color = c.border.copy(alpha = 0.55f), thickness = 1.dp)
    }
}

enum class AppModule {
    FINANCE,
    SHOPPING
}

@Composable
fun AppModeSwitcher(
    activeModule: AppModule,
    shoppingPendingCount: Int,
    trackBg: Color,
    trackBorder: Color,
    financeAccent: Color,
    financeSoft: Color,
    shoppingAccent: Color,
    shoppingSoft: Color,
    shoppingOnAccent: Color,
    textMuted: Color,
    onSelectFinance: () -> Unit,
    onSelectShopping: () -> Unit,
    modifier: Modifier = Modifier,
    financeAccentSecondary: Color = Color(0xFFA8C7FA),
    shoppingAccentSecondary: Color = Color(0xFF8AB4F8),
    financeOnAccent: Color = Color(0xFF062E6F)
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(trackBg)
            .border(1.dp, trackBorder, RoundedCornerShape(999.dp))
            .padding(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val isFinance = activeModule == AppModule.FINANCE
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .then(
                        if (isFinance) {
                            Modifier.background(
                                Brush.horizontalGradient(
                                    colors = listOf(financeAccent, financeAccentSecondary)
                                )
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clickable(enabled = !isFinance, onClick = onSelectFinance)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = if (isFinance) financeOnAccent else textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Finanças",
                        color = if (isFinance) financeOnAccent else textMuted,
                        fontWeight = if (isFinance) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val isShopping = activeModule == AppModule.SHOPPING
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .then(
                        if (isShopping) {
                            Modifier.background(
                                Brush.horizontalGradient(
                                    colors = listOf(shoppingAccent, shoppingAccentSecondary)
                                )
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clickable(enabled = !isShopping, onClick = onSelectShopping)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShoppingCart,
                        contentDescription = null,
                        tint = if (isShopping) shoppingOnAccent else textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Compras",
                        color = if (isShopping) shoppingOnAccent else textMuted,
                        fontWeight = if (isShopping) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (shoppingPendingCount > 0) {
                        Box(
                            modifier = Modifier
                                .height(18.dp)
                                .defaultMinSize(minWidth = 18.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isShopping) Color.Black.copy(alpha = 0.22f) else shoppingSoft
                                )
                                .padding(horizontal = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (shoppingPendingCount > 99) "99+" else shoppingPendingCount.toString(),
                                color = if (isShopping) shoppingOnAccent else shoppingAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                lineHeight = 10.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    onClick: () -> Unit
) {
    val c = FsTheme.colors
    Surface(
        onClick = onClick,
        color = c.bgCard.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.size(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
fun MonthSelectorBar(
    year: Int,
    monthZeroBased: Int,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    variationReport: VariationReport? = null,
    onVariationClick: (() -> Unit)? = null
) {
    val c = FsTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            color = c.bgCard,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onPrevMonth, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Mês anterior",
                        tint = c.textMain
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = c.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = FinanceEngine.formatMonthYearTitle(year, monthZeroBased),
                        color = c.textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1
                    )
                }
                IconButton(onClick = onNextMonth, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Próximo mês",
                        tint = c.textMain
                    )
                }
            }
        }

        if (variationReport != null && onVariationClick != null) {
            Spacer(modifier = Modifier.width(8.dp))
            val hasItems = variationReport.items.isNotEmpty()
            val chipTint = when {
                !hasItems -> c.textMuted
                variationReport.netDiff > 0.01 -> c.danger
                variationReport.netDiff < -0.01 -> c.success
                else -> c.info
            }
            Surface(
                onClick = onVariationClick,
                color = c.bgCard,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxHeight()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (variationReport.netDiff <= 0) {
                            Icons.AutoMirrored.Rounded.TrendingDown
                        } else {
                            Icons.AutoMirrored.Rounded.TrendingUp
                        },
                        contentDescription = "Variação mensal",
                        tint = chipTint,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hasItems) {
                            "↑${variationReport.increasesCount} ↓${variationReport.decreasesCount}"
                        } else {
                            "Variação"
                        },
                        color = chipTint,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun accountIconVector(remixName: String): ImageVector = when (remixName) {
    "ri-wallet-3-line" -> Icons.Rounded.AccountBalanceWallet
    "ri-smartphone-line" -> Icons.Rounded.Smartphone
    "ri-bank-card-line" -> Icons.Rounded.CreditCard
    "ri-safe-2-line" -> Icons.Rounded.Savings
    else -> Icons.Rounded.AccountBalance
}
