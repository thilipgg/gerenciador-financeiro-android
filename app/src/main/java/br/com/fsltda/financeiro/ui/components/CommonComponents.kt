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

@Composable
fun FsLogoBadge(size: Dp = 42.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val scale = w / 64f

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF38BDF8), Color(0xFF2563EB), Color(0xFF172554)),
                start = Offset(6f * scale, 4f * scale),
                end = Offset(58f * scale, 60f * scale)
            ),
            topLeft = Offset(2f * scale, 2f * scale),
            size = Size(60f * scale, 60f * scale),
            cornerRadius = CornerRadius(16f * scale, 16f * scale)
        )

        drawRoundRect(
            color = Color.White.copy(alpha = 0.35f),
            topLeft = Offset(2.75f * scale, 2.75f * scale),
            size = Size(58.5f * scale, 58.5f * scale),
            cornerRadius = CornerRadius(15.25f * scale, 15.25f * scale),
            style = Stroke(width = 1.4f * scale)
        )

        drawRoundRect(
            color = Color.White.copy(alpha = 0.78f),
            topLeft = Offset(14f * scale, 38f * scale),
            size = Size(8.5f * scale, 12f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(27.75f * scale, 31f * scale),
            size = Size(8.5f * scale, 19f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(41.5f * scale, 23f * scale),
            size = Size(8.5f * scale, 27f * scale),
            cornerRadius = CornerRadius(3f * scale, 3f * scale)
        )

        val trendBrush = Brush.linearGradient(
            colors = listOf(Color(0xFF34D399), Color(0xFFA7F3D0)),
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
            style = Stroke(width = 3.6f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val arrowHead = Path().apply {
            moveTo(40.5f * scale, 14f * scale)
            lineTo(48.5f * scale, 14f * scale)
            lineTo(48.5f * scale, 22f * scale)
        }
        drawPath(
            path = arrowHead,
            brush = trendBrush,
            style = Stroke(width = 3.6f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = FsTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shadowElevation = if (c.isDark) 4.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.padding(padding),
            content = content
        )
    }
}

@Composable
fun AppTopHeader(
    user: AppUser,
    isDemoMode: Boolean,
    avatarUri: String?,
    isDarkTheme: Boolean,
    isPrivacyMode: Boolean,
    notificationsGranted: Boolean,
    hasAvailableUpdate: Boolean = false,
    onAvatarClick: () -> Unit,
    onPrivacyToggle: () -> Unit,
    onAndroidSettingsClick: () -> Unit,
    onExportClick: () -> Unit,
    onCheckUpdateClick: () -> Unit,
    onThemeToggle: () -> Unit,
    onLogoutClick: () -> Unit
) {
    val c = FsTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                            .clip(CircleShape)
                            .background(c.primarySoft)
                            .border(1.dp, c.border, CircleShape)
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
                                text = "F.S. LTDA",
                                color = c.textMain,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                maxLines = 1
                            )
                            if (isDemoMode) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = c.warningSoft,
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
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    HeaderIconButton(
                        icon = if (isPrivacyMode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        tint = if (isPrivacyMode) c.warning else c.textMuted,
                        contentDescription = "Modo privacidade (ocultar saldos)",
                        onClick = onPrivacyToggle
                    )
                    HeaderIconButton(
                        icon = if (notificationsGranted) Icons.Rounded.NotificationsActive else Icons.Rounded.Tune,
                        tint = if (notificationsGranted) c.primary else c.textMuted,
                        contentDescription = "Alertas de vencimento e biometria",
                        onClick = onAndroidSettingsClick
                    )
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        HeaderIconButton(
                            icon = Icons.Rounded.MoreVert,
                            tint = c.textMain,
                            contentDescription = "Mais opções",
                            onClick = { menuOpen = true }
                        )
                        if (hasAvailableUpdate) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(c.success)
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (hasAvailableUpdate) "Nova atualização disponível" else "Verificar atualização",
                                        color = if (hasAvailableUpdate) c.success else c.textMain,
                                        fontWeight = if (hasAvailableUpdate) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.SystemUpdate,
                                        contentDescription = null,
                                        tint = if (hasAvailableUpdate) c.success else c.textMain
                                    )
                                },
                                onClick = { menuOpen = false; onCheckUpdateClick() }
                            )
                            DropdownMenuItem(
                                text = { Text("Exportar CSV") },
                                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                onClick = { menuOpen = false; onExportClick() }
                            )
                            DropdownMenuItem(
                                text = { Text(if (isDarkTheme) "Tema claro" else "Tema escuro") },
                                leadingIcon = {
                                    Icon(
                                        if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        contentDescription = null
                                    )
                                },
                                onClick = { menuOpen = false; onThemeToggle() }
                            )
                            DropdownMenuItem(
                                text = { Text("Sair", color = c.danger) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = c.danger)
                                },
                                onClick = { menuOpen = false; onLogoutClick() }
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
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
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
