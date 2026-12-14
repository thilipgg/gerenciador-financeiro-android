package br.com.fsltda.financeiro.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.AiFinanceDraftItem
import br.com.fsltda.financeiro.model.AiUploadedAttachment
import br.com.fsltda.financeiro.ui.AiFinanceAssistantState
import br.com.fsltda.financeiro.ui.theme.FsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

@Composable
fun AiFinanceAssistantDialog(
    aiState: AiFinanceAssistantState,
    isDemoMode: Boolean,
    onDismiss: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onTextChange: (String) -> Unit,
    onVoiceResult: (String) -> Unit,
    onStatementTextChange: (String) -> Unit,
    onBankHintChange: (String) -> Unit,
    onDueDateChange: (String) -> Unit,
    onAddAttachments: (List<AiUploadedAttachment>) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onAnalyzeText: () -> Unit,
    onAnalyzeStatement: () -> Unit,
    onToggleItem: (String) -> Unit,
    onToggleType: (String) -> Unit,
    onCycleCategory: (String) -> Unit,
    onBackToEdit: () -> Unit,
    onConfirmImport: () -> Unit,
    onShowError: (String) -> Unit
) {
    val c = FsTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isProcessingFiles by remember { mutableStateOf(false) }
    var showPasteStatement by remember { mutableStateOf(false) }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                onVoiceResult(spoken)
            }
        }
    }

    val docsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessingFiles = true
            val (loaded, err) = readStatementAttachments(context, uris.take(4))
            isProcessingFiles = false
            if (loaded.isNotEmpty()) {
                onAddAttachments(loaded)
            }
            if (!err.isNullOrBlank()) {
                onShowError(err)
            }
        }
    }

    val launchVoice: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale vários gastos/receitas (ex.: Uber 42 e Luz 180 vence dia 15)")
        }
        runCatching { speechLauncher.launch(intent) }.onFailure {
            onShowError("Reconhecimento de voz não disponível neste aparelho.")
        }
        Unit
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = c.bgCard,
            border = BorderStroke(1.dp, c.primary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .heightIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.primarySoft)
                                .border(1.dp, c.primary.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = c.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Assistente IA • Finanças",
                                color = c.textMain,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Fala/WhatsApp em lote ou Fatura PDF/Prints",
                                color = c.textMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        enabled = !aiState.isLoading && !aiState.isImporting
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = c.textMuted)
                    }
                }

                if (!aiState.errorMessage.isNullOrBlank()) {
                    Surface(
                        color = c.dangerSoft,
                        border = BorderStroke(1.dp, c.danger.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = aiState.errorMessage,
                            color = c.danger,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                val result = aiState.result
                if (result == null) {
                    // Seletor de 2 abas: Falar/Colar vs Fatura/Extrato
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.bgApp)
                            .border(1.dp, c.border, RoundedCornerShape(14.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("🎤 Falar / Colar", "📄 Fatura / Extrato").forEachIndexed { idx, label ->
                            val selected = aiState.activeTab == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) c.primarySoft else Color.Transparent)
                                    .then(
                                        if (selected) Modifier.border(1.dp, c.primary.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                        else Modifier
                                    )
                                    .clickable(enabled = !aiState.isLoading) { onSelectTab(idx) }
                                    .padding(vertical = 9.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) c.primary else c.textMuted,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (aiState.activeTab == 0) {
                            OutlinedButton(
                                onClick = launchVoice,
                                enabled = !aiState.isLoading,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, c.primary.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = c.primarySoft.copy(alpha = 0.55f),
                                    contentColor = c.primary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Falar gastos / receitas agora", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                            }

                            OutlinedTextField(
                                value = aiState.textInput,
                                onValueChange = onTextChange,
                                enabled = !aiState.isLoading,
                                label = { Text("Ou cole/digite livremente") },
                                placeholder = {
                                    Text(
                                        "Ex.: Gastei 42 de Uber no Nubank, 180 de luz no Itaú vence dia 15 e comprei tênis de 600 em 3x",
                                        fontSize = 12.sp
                                    )
                                },
                                minLines = 3,
                                maxLines = 6,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "Ex. Uber + Luz" to "Gastei 42 de Uber no Nubank e 180 de luz no Itaú vence dia 15",
                                    "Ex. Parcelado 3x" to "Comprei tênis de 600 em 3x no cartão",
                                    "Ex. Receita + Conta" to "Recebi 1200 de freela no Inter e paguei 95 de internet"
                                ).forEach { (chipLabel, sampleText) ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(c.bgElevated)
                                            .border(1.dp, c.border, RoundedCornerShape(999.dp))
                                            .clickable(enabled = !aiState.isLoading) { onTextChange(sampleText) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(chipLabel, color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            Button(
                                onClick = onAnalyzeText,
                                enabled = !aiState.isLoading && aiState.textInput.trim().length >= 3,
                                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                if (aiState.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = c.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(aiState.loadingLabel.ifBlank { "Interpretando..." }, fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Interpretar com IA", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        } else {
                            // Tab 1: Fatura / Extrato PDF ou Prints
                            OutlinedButton(
                                onClick = {
                                    docsLauncher.launch(arrayOf("application/pdf", "image/*"))
                                },
                                enabled = !aiState.isLoading && !isProcessingFiles,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, c.info.copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = c.bgElevated,
                                    contentColor = c.info
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (isProcessingFiles) "Preparando arquivos..." else "Anexar PDF ou Prints (até 4)",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }

                            if (aiState.attachments.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    aiState.attachments.forEach { att ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(c.bgElevated)
                                                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = if (att.mimeType == "application/pdf") Icons.Rounded.PictureAsPdf else Icons.Rounded.Image,
                                                    contentDescription = null,
                                                    tint = c.info,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = att.fileName,
                                                    color = c.textMain,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { onRemoveAttachment(att.id) },
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Remover", tint = c.textMuted, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            Text("Banco / Cartão (opcional)", color = c.textMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("Nubank", "Itaú", "Inter", "Bradesco", "Merc. Pago").forEach { bank ->
                                    val sel = aiState.bankHint.equals(bank, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (sel) c.primarySoft else c.bgElevated)
                                            .border(1.dp, if (sel) c.primary else c.border, RoundedCornerShape(999.dp))
                                            .clickable { onBankHintChange(if (sel) "" else bank) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = bank,
                                            color = if (sel) c.primary else c.textMuted,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = aiState.bankHint,
                                    onValueChange = onBankHintChange,
                                    label = { Text("Banco") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = aiState.dueDateOverride,
                                    onValueChange = onDueDateChange,
                                    label = { Text("Venc. (AAAA-MM-DD)") },
                                    placeholder = { Text("Opcional") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1.1f)
                                )
                            }

                            TextButton(
                                onClick = { showPasteStatement = !showPasteStatement },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (showPasteStatement) "Ocultar texto do extrato ▲" else "Ou colar texto copiado da fatura ▼",
                                    color = c.info,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (showPasteStatement) {
                                OutlinedTextField(
                                    value = aiState.statementTextInput,
                                    onValueChange = onStatementTextChange,
                                    placeholder = { Text("Cole as linhas da fatura / extrato bancário...") },
                                    minLines = 3,
                                    maxLines = 5,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Button(
                                onClick = onAnalyzeStatement,
                                enabled = !aiState.isLoading && !isProcessingFiles && (
                                    isDemoMode || aiState.attachments.isNotEmpty() || aiState.statementTextInput.trim().length >= 10
                                    ),
                                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                if (aiState.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = c.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(aiState.loadingLabel.ifBlank { "Lendo..." }, fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        if (isDemoMode && aiState.attachments.isEmpty()) "Simular Fatura (Demo)" else "Ler Fatura / Extrato com IA",
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Revisão em Lote antes de salvar
                    val selectedItems = result.items.filter { it.selected }
                    val selectedTotal = selectedItems.sumOf { it.amount }
                    val dupCount = result.items.count { it.possibleDuplicate }

                    Surface(
                        color = c.bgElevated,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${selectedItems.size} de ${result.items.size} selecionados",
                                    color = c.textMain,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = FinanceEngine.formatCurrency(selectedTotal),
                                    color = c.primary,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp
                                )
                            }
                            if (!result.issuerBank.isNullOrBlank() || !result.statementDueDate.isNullOrBlank()) {
                                val meta = listOfNotNull(
                                    result.issuerBank,
                                    result.statementDueDate?.let { "Venc.: ${FinanceEngine.formatDateBR(it)}" }
                                ).joinToString(" • ")
                                Text(meta, color = c.textMuted, fontSize = 11.5.sp)
                            }
                            if (!result.infoBanner.isNullOrBlank()) {
                                Text(result.infoBanner, color = c.info, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (dupCount > 0) {
                                Text(
                                    text = "⚠️ $dupCount possível(eis) duplicata(s) já desmarcada(s) automaticamente.",
                                    color = c.warning,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = true)
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(result.items, key = { it.id }) { item ->
                            AiDraftReviewCard(
                                item = item,
                                onToggleSelect = { onToggleItem(item.id) },
                                onToggleType = { onToggleType(item.id) },
                                onCycleCategory = { onCycleCategory(item.id) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onBackToEdit,
                            enabled = !aiState.isImporting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Voltar", color = c.textMain)
                        }
                        Button(
                            onClick = onConfirmImport,
                            enabled = !aiState.isImporting && selectedItems.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.7f)
                        ) {
                            if (aiState.isImporting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.onPrimary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salvando...", fontWeight = FontWeight.Bold)
                            } else {
                                Text("Importar (${selectedItems.size})", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiDraftReviewCard(
    item: AiFinanceDraftItem,
    onToggleSelect: () -> Unit,
    onToggleType: () -> Unit,
    onCycleCategory: () -> Unit
) {
    val c = FsTheme.colors
    val isIncome = item.type == "income"
    val accent = if (isIncome) c.success else c.danger

    Surface(
        onClick = onToggleSelect,
        color = if (item.selected) c.bgElevated else c.bgApp,
        border = BorderStroke(
            1.dp,
            when {
                item.possibleDuplicate && item.selected -> c.warning
                item.selected -> c.primary.copy(alpha = 0.45f)
                else -> c.border
            }
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Checkbox(
                checked = item.selected,
                onCheckedChange = { onToggleSelect() },
                colors = CheckboxDefaults.colors(checkedColor = c.primary, checkmarkColor = c.onPrimary),
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.description,
                        color = if (item.selected) c.textMain else c.textMuted,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                    )
                    Text(
                        text = (if (isIncome) "+" else "−") + FinanceEngine.formatCurrency(item.amount),
                        color = accent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.5.sp
                    )
                }

                if (!item.rawDescription.isNullOrBlank() && !item.rawDescription.equals(item.description, ignoreCase = true)) {
                    Text(
                        text = item.rawDescription,
                        color = c.textMuted,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isIncome) c.successSoft else c.dangerSoft)
                            .clickable(onClick = onToggleType)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isIncome) "Receita ↻" else "Despesa ↻",
                            color = accent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.bgCard)
                            .border(1.dp, c.border, RoundedCornerShape(8.dp))
                            .clickable(onClick = onCycleCategory)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "${FinanceEngine.categoryEmoji(item.category)} ${item.category} ↻",
                            color = c.textMain,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (item.installmentsCount > 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.primarySoft)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (item.amountIsTotal) "${item.installmentsCount}x (total)" else "${item.installmentsCount}x parcela",
                                color = c.primary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = FinanceEngine.formatDateBR(item.dueDate ?: item.date) +
                            if (item.paidStatus == "pending") " • Pendente" else " • Pago",
                        color = c.textMuted,
                        fontSize = 10.5.sp
                    )
                }

                if (item.possibleDuplicate && !item.duplicateReason.isNullOrBlank()) {
                    Text(
                        text = "⚠️ Possível duplicata (${item.duplicateReason})",
                        color = c.warning,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private suspend fun readStatementAttachments(
    context: Context,
    uris: List<Uri>
): Pair<List<AiUploadedAttachment>, String?> = withContext(Dispatchers.IO) {
    val loaded = mutableListOf<AiUploadedAttachment>()
    var errorMsg: String? = null

    for (uri in uris) {
        val rawMime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val fileName = queryDisplayName(context, uri) ?: "arquivo_${loaded.size + 1}"
        val isPdf = rawMime == "application/pdf" || fileName.lowercase().endsWith(".pdf")

        if (isPdf) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                errorMsg = "Não foi possível ler o PDF selecionado."
            } else if (bytes.size > 4_800_000) {
                errorMsg = "PDF '$fileName' acima de 4,8 MB. Exporte ou divida em páginas menores."
            } else {
                loaded += AiUploadedAttachment(
                    fileName = fileName,
                    mimeType = "application/pdf",
                    bytes = bytes
                )
            }
        } else {
            val bytes = compressStatementImage(context, uri)
            if (bytes == null || bytes.isEmpty()) {
                errorMsg = "Não foi possível processar a imagem '$fileName'."
            } else {
                loaded += AiUploadedAttachment(
                    fileName = fileName,
                    mimeType = "image/jpeg",
                    bytes = bytes
                )
            }
        }
    }
    loaded to errorMsg
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx) else null
        } else null
    }
}.getOrNull()

private fun compressStatementImage(
    context: Context,
    uri: Uri,
    maxSide: Int = 1600,
    quality: Int = 82
): ByteArray? = runCatching {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, boundsOpts)
    }
    val origMax = max(boundsOpts.outWidth, boundsOpts.outHeight)
    if (origMax <= 0) return null

    var inSample = 1
    while (origMax / inSample > maxSide * 2) {
        inSample *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
    val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
    } ?: return null

    val curMax = max(decoded.width, decoded.height)
    val scaled = if (curMax > maxSide) {
        val ratio = maxSide.toFloat() / curMax.toFloat()
        val targetW = max(1, (decoded.width * ratio).toInt())
        val targetH = max(1, (decoded.height * ratio).toInt())
        Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }

    ByteArrayOutputStream().use { baos ->
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        scaled.recycle()
        baos.toByteArray()
    }
}.getOrNull()
