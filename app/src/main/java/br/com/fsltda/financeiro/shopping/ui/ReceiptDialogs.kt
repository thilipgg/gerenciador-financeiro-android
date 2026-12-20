package br.com.fsltda.financeiro.shopping.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.shopping.domain.ReceiptEngine
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.domain.ShoppingFinanceBridge
import br.com.fsltda.financeiro.shopping.model.ProductPriceInsight
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditReport
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditRow
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditStatus
import br.com.fsltda.financeiro.shopping.model.ShoppingList
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanReceiptEntrySheet(
    isParsingReceipt: Boolean,
    parsingStatusLabel: String,
    onDismiss: () -> Unit,
    onQrOrKeySubmit: (String) -> Unit,
    onImageBytesReady: (ByteArray, String) -> Unit,
    onPastedTextSubmit: (String) -> Unit,
    onShowError: (String) -> Unit
) {
    val c = ShopTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var manualKeyOrUrl by remember { mutableStateOf("") }
    var showPasteSection by remember { mutableStateOf(false) }
    var pastedText by remember { mutableStateOf("") }
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var isCompressing by remember { mutableStateOf(false) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUri = pendingPhotoUri
        if (success && capturedUri != null) {
            scope.launch {
                isCompressing = true
                val bytes = compressUriToJpegBytes(context, capturedUri)
                isCompressing = false
                if (bytes != null && bytes.isNotEmpty()) {
                    onImageBytesReady(bytes, "image/jpeg")
                } else {
                    onShowError("Não foi possível processar a foto capturada.")
                }
            }
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isCompressing = true
                val bytes = compressUriToJpegBytes(context, uri)
                isCompressing = false
                if (bytes != null && bytes.isNotEmpty()) {
                    onImageBytesReady(bytes, "image/jpeg")
                } else {
                    onShowError("Não foi possível carregar esta imagem.")
                }
            }
        }
    }

    val startCameraPhoto = {
        runCatching {
            val dir = File(context.filesDir, "receipts").apply { mkdirs() }
            val file = File(dir, "cupom_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingPhotoUri = uri
            takePictureLauncher.launch(uri)
        }.onFailure { err ->
            onShowError(err.message ?: "Não foi possível abrir a câmera.")
        }
    }

    val startQrScanner = {
        runCatching {
            val scannerHost = context.findActivity() ?: context
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
            GmsBarcodeScanning.getClient(scannerHost, options)
                .startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue.orEmpty().trim()
                    if (raw.isNotBlank()) {
                        onQrOrKeySubmit(raw)
                    } else {
                        onShowError("QR Code vazio. Tente novamente ou use Foto com IA.")
                    }
                }
                .addOnFailureListener { err ->
                    onShowError(err.message ?: "Leitor QR indisponível. Use Foto com IA ou cole a chave.")
                }
        }.onFailure { err ->
            onShowError(err.message ?: "Leitor QR indisponível neste aparelho.")
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isParsingReceipt && !isCompressing) onDismiss() },
        containerColor = c.bgCard,
        contentColor = c.textMain,
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ler Cupom Fiscal (RJ)",
                        color = c.textMain,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = "Auditoria de caixa, histórico de preços e lançamento no Finanças",
                        color = c.textMuted,
                        fontSize = 12.sp
                    )
                }
                Surface(
                    color = c.financeGreenSoft,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "UF RJ • 33",
                        color = c.financeGreen,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (isParsingReceipt || isCompressing) {
                Surface(
                    color = c.accentSoft,
                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = c.accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = if (isCompressing) "Preparando imagem..." else parsingStatusLabel.ifBlank { "Analisando cupom..." },
                                color = c.accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = "Normalizando nomes, quantidades e R$/kg...",
                                color = c.textMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }

            // OPÇÃO 1 — QR Code NFC-e RJ (Grátis no aparelho)
            Surface(
                color = c.bgElevated,
                border = BorderStroke(1.dp, c.financeGreen.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = c.financeGreenSoft,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.QrCodeScanner, null, tint = c.financeGreen, modifier = Modifier.size(18.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Opção 1 — QR Code SEFAZ-RJ", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Custo R\$ 0 • consulta direto na conexão do seu celular", color = c.textMuted, fontSize = 11.sp)
                        }
                    }

                    Button(
                        onClick = { startQrScanner() },
                        enabled = !isParsingReceipt && !isCompressing,
                        colors = ButtonDefaults.buttonColors(containerColor = c.financeGreen, contentColor = c.onSuccess),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.QrCode2, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Escanear QR Code da Nota", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = manualKeyOrUrl,
                            onValueChange = { manualKeyOrUrl = it },
                            placeholder = { Text("Ou cole a URL da SEFAZ / 44 dígitos...", fontSize = 12.sp, maxLines = 1) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = c.bgInput,
                                unfocusedContainerColor = c.bgInput,
                                focusedBorderColor = c.financeGreen,
                                unfocusedBorderColor = c.border,
                                focusedTextColor = c.textMain,
                                unfocusedTextColor = c.textMain
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = { onQrOrKeySubmit(manualKeyOrUrl) },
                            enabled = manualKeyOrUrl.isNotBlank() && !isParsingReceipt,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Abrir", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            // OPÇÃO 2 — Foto ou Print com IA (Gemini Flash — iPhone + Android)
            Surface(
                color = c.bgElevated,
                border = BorderStroke(1.dp, c.accent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = c.accentSoft,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = c.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Opção 2 — Foto / Print com IA", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Funciona mesmo se a SEFAZ bloquear ou sem QR nítido", color = c.textMuted, fontSize = 11.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { startCameraPhoto() },
                            enabled = !isParsingReceipt && !isCompressing,
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Foto", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                        }

                        OutlinedButton(
                            onClick = { pickImageLauncher.launch("image/*") },
                            enabled = !isParsingReceipt && !isCompressing,
                            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, null, tint = c.accent, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Galeria / Print", color = c.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            // OPÇÃO 3 — Colar Texto da Nota
            Surface(
                color = c.bgElevated,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPasteSection = !showPasteSection },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Opção 3 — Colar texto copiado da nota SEFAZ",
                            color = c.textMain,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp
                        )
                        Icon(
                            imageVector = if (showPasteSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = c.textMuted
                        )
                    }
                    if (showPasteSection) {
                        OutlinedTextField(
                            value = pastedText,
                            onValueChange = { pastedText = it },
                            placeholder = { Text("Cole aqui o texto copiado da consulta da SEFAZ-RJ...", fontSize = 12.sp) },
                            minLines = 4,
                            maxLines = 7,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = c.bgInput,
                                unfocusedContainerColor = c.bgInput,
                                focusedBorderColor = c.accent,
                                unfocusedBorderColor = c.border,
                                focusedTextColor = c.textMain,
                                unfocusedTextColor = c.textMain
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onPastedTextSubmit(pastedText) },
                            enabled = pastedText.isNotBlank() && !isParsingReceipt,
                            colors = ButtonDefaults.buttonColors(containerColor = c.bgCard, contentColor = c.accent),
                            border = BorderStroke(1.dp, c.accent),
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Extrair Itens do Texto", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SefazRjWebViewDialog(
    url: String,
    accessKey: String?,
    onDismiss: () -> Unit,
    onExtracted: (String) -> Unit,
    onSwitchToPhotoAi: (() -> Unit)? = null
) {
    val c = ShopTheme.colors
    val context = LocalContext.current
    val initialUrl = remember(url) { ReceiptEngine.resolveSefazUrl(url) ?: url }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isLoaded by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var captchaVisible by remember { mutableStateOf(false) }
    var sefazBlocked by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var manualStatusHint by remember { mutableStateOf<String?>(null) }
    var hasExtracted by remember { mutableStateOf(false) }

    val openInExternalBrowser = {
        runCatching {
            val targetUrl = webViewRef?.url?.takeIf { it.startsWith("http", ignoreCase = true) } ?: initialUrl
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
        }.onFailure {
            manualStatusHint = "Não foi possível abrir o navegador externo."
        }
    }

    val reloadPortal = {
        loadError = null
        sefazBlocked = false
        captchaVisible = false
        manualStatusHint = null
        isLoaded = false
        loadProgress = 10
        val wv = webViewRef
        if (wv != null) {
            wv.loadUrl(initialUrl)
        } else {
            loadError = "Toque em \"Abrir no Chrome\" ou feche e tente novamente."
            isLoaded = true
        }
    }

    fun handleEvalResult(rawResult: String?, isManual: Boolean = false) {
        if (hasExtracted) return
        if (rawResult.isNullOrBlank() || rawResult == "null") {
            if (isManual) {
                manualStatusHint = "A página ainda está carregando ou não exibiu os itens. Aguarde ou use Foto com IA / Abrir no Chrome."
            }
            return
        }
        val payloadJson = runCatching { Json.decodeFromString<String>(rawResult) }.getOrNull() ?: return
        val status = runCatching {
            Json.parseToJsonElement(payloadJson).jsonObject["status"]?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty()
        when (status) {
            "captcha" -> {
                captchaVisible = true
                sefazBlocked = false
                if (isManual) {
                    manualStatusHint = "Resolva o captcha abaixo antes de extrair."
                }
            }
            "blocked" -> {
                sefazBlocked = true
                captchaVisible = false
                isLoaded = true
                manualStatusHint = null
            }
            "ready" -> {
                captchaVisible = false
                sefazBlocked = false
                manualStatusHint = null
                val draft = ReceiptEngine.parseSefazDomPayload(payloadJson, initialUrl)
                if (draft != null && draft.items.isNotEmpty()) {
                    hasExtracted = true
                    onExtracted(payloadJson)
                } else if (isManual) {
                    onExtracted(payloadJson)
                }
            }
            else -> {
                if (isManual) {
                    manualStatusHint = "A página ainda está carregando ou não exibiu os itens. Aguarde ou use Foto com IA / Abrir no Chrome."
                }
            }
        }
    }

    LaunchedEffect(initialUrl, isLoaded, hasExtracted, sefazBlocked, loadError) {
        while (!hasExtracted && !sefazBlocked && loadError == null) {
            delay(1500)
            webViewRef?.evaluateJavascript(ReceiptEngine.SEFAZ_RJ_DOM_EXTRACTOR_JS) { raw ->
                handleEvalResult(raw, isManual = false)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = c.bgApp,
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.bgCard)
                        .border(0.5.dp, c.border)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, "Fechar", tint = c.textMuted)
                    }
                    Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                        Text("Consulta SEFAZ-RJ", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        val statusText = when {
                            sefazBlocked -> "IP bloqueado pela SEFAZ-RJ"
                            loadError != null -> "Erro ao abrir portal"
                            captchaVisible -> "Confirme o captcha abaixo"
                            !isLoaded -> "Carregando nota (${loadProgress}%)..."
                            else -> "Lendo itens automaticamente..."
                        }
                        val statusColor = when {
                            sefazBlocked || loadError != null -> c.danger
                            captchaVisible -> c.accent
                            else -> c.financeGreen
                        }
                        Text(
                            text = statusText,
                            color = statusColor,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!accessKey.isNullOrBlank()) {
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Chave NFC-e", accessKey))
                                manualStatusHint = "Chave de 44 dígitos copiada!"
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, "Copiar Chave", tint = c.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(
                        onClick = { openInExternalBrowser() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, "Abrir no Chrome", tint = c.textMain, modifier = Modifier.size(19.dp))
                    }
                    FilledTonalButton(
                        onClick = {
                            manualStatusHint = null
                            webViewRef?.evaluateJavascript(ReceiptEngine.SEFAZ_RJ_DOM_EXTRACTOR_JS) { raw ->
                                handleEvalResult(raw, isManual = true)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Extrair", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (captchaVisible) {
                    Surface(
                        color = c.accentSoft,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "A SEFAZ-RJ pediu verificação humana. Toque no captcha na página abaixo — assim que os produtos aparecerem, vamos importar tudo!",
                            color = c.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                if (loadError != null || sefazBlocked) {
                    Surface(
                        color = c.dangerSoft,
                        border = BorderStroke(0.5.dp, c.danger.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (sefazBlocked) {
                                    "A SEFAZ-RJ bloqueou o IP desta rede temporariamente. Tente usar os dados móveis (4G/5G), abrir no Chrome ou usar Foto com IA."
                                } else {
                                    loadError.orEmpty()
                                },
                                color = c.danger,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                OutlinedButton(
                                    onClick = { reloadPortal() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Recarregar", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                                FilledTonalButton(
                                    onClick = { openInExternalBrowser() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Abrir no Chrome", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                                if (onSwitchToPhotoAi != null) {
                                    Button(
                                        onClick = { onSwitchToPhotoAi() },
                                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Foto com IA", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                } else if (!manualStatusHint.isNullOrBlank()) {
                    Surface(
                        color = c.bgElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = manualStatusHint.orEmpty(),
                            color = c.textMain,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.White)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                val wv = this
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(AndroidColor.WHITE)
                                CookieManager.getInstance().apply {
                                    setAcceptCookie(true)
                                    setAcceptThirdPartyCookies(wv, true)
                                }
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    @Suppress("DEPRECATION")
                                    databaseEnabled = true
                                    loadsImagesAutomatically = true
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    userAgentString = userAgentString
                                        .replace("; wv)", ")")
                                        .replace(" wv)", ")")
                                        .replace("; wv;", ";")
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val reqUrl = request?.url?.toString().orEmpty()
                                        if (reqUrl.startsWith("http://", ignoreCase = true) || reqUrl.startsWith("https://", ignoreCase = true)) {
                                            val rewritten = ReceiptEngine.resolveSefazUrl(reqUrl)
                                            if (rewritten != null && rewritten != reqUrl &&
                                                (reqUrl.contains("www4.fazenda.rj.gov.br", ignoreCase = true) ||
                                                    reqUrl.contains("nfce.fazenda.rj.gov.br", ignoreCase = true) ||
                                                    reqUrl.startsWith("http://", ignoreCase = true))
                                            ) {
                                                view?.loadUrl(rewritten)
                                                return true
                                            }
                                            return false
                                        }
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView?, startedUrl: String?, favicon: Bitmap?) {
                                        isLoaded = false
                                        loadError = null
                                        sefazBlocked = false
                                        loadProgress = 15
                                    }

                                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                        isLoaded = true
                                        loadProgress = 100
                                        view?.evaluateJavascript(ReceiptEngine.SEFAZ_RJ_DOM_EXTRACTOR_JS) { raw ->
                                            handleEvalResult(raw, isManual = false)
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            loadError = "Falha de conexão com a SEFAZ-RJ (${error?.description ?: "sem rede"})."
                                            isLoaded = true
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        errorResponse: WebResourceResponse?
                                    ) {
                                        val code = errorResponse?.statusCode ?: 0
                                        if (request?.isForMainFrame == true && code >= 400) {
                                            loadError = "Portal SEFAZ-RJ indisponível (HTTP $code)."
                                            isLoaded = true
                                        }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        handler?.cancel()
                                        loadError = "Erro de certificado SSL ao acessar o portal da SEFAZ. Tente abrir no Chrome ou usar Foto com IA."
                                        isLoaded = true
                                    }

                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: RenderProcessGoneDetail?
                                    ): Boolean {
                                        loadError = "O navegador interno precisou reiniciar. Toque em Recarregar ou Abrir no Chrome."
                                        isLoaded = true
                                        webViewRef = null
                                        return true
                                    }
                                }
                                loadUrl(initialUrl)
                                webViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!isLoaded && loadError == null) {
                        LinearProgressIndicator(
                            progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                            color = c.accent,
                            trackColor = c.bgElevated,
                            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
    }
}

private enum class AuditFilterMode(val label: String) {
    ALL("Todos"),
    OVERCHARGED("Mais caro"),
    DISCOUNTED("Desconto"),
    EXTRA("Extras"),
    MISSING("Faltaram")
}

@Composable
fun ReceiptAuditAndFinishDialog(
    report: ReceiptAuditReport,
    activeList: ShoppingList?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (
        alsoUpdateCartPrices: Boolean,
        alsoExportToFinance: Boolean,
        financeCategory: String,
        alsoCloseActiveList: Boolean
    ) -> Unit
) {
    val c = ShopTheme.colors
    var filter by remember { mutableStateOf(AuditFilterMode.ALL) }
    val matchedCount = report.matchedOkCount + report.overchargedCount + report.discountedCount
    var alsoUpdateCartPrices by remember { mutableStateOf(matchedCount > 0) }
    var alsoExportToFinance by remember { mutableStateOf(false) }
    var selectedFinanceCat by remember { mutableStateOf("Alimentação") }
    var alsoCloseActiveList by remember {
        mutableStateOf(activeList != null && activeList.status == "active" && report.rows.isNotEmpty())
    }
    val listAlreadyExported = !activeList?.exportedTransactionId.isNullOrBlank()

    val filteredRows = remember(report.rows, filter) {
        when (filter) {
            AuditFilterMode.ALL -> report.rows
            AuditFilterMode.OVERCHARGED -> report.rows.filter { it.status == ReceiptAuditStatus.OVERCHARGED }
            AuditFilterMode.DISCOUNTED -> report.rows.filter { it.status == ReceiptAuditStatus.DISCOUNTED }
            AuditFilterMode.EXTRA -> report.rows.filter { it.status == ReceiptAuditStatus.EXTRA_IN_RECEIPT }
            AuditFilterMode.MISSING -> report.rows.filter { it.status == ReceiptAuditStatus.MISSING_IN_RECEIPT }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = c.bgCard,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = report.draft.storeName,
                            color = c.textMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sourceLabel = when (report.draft.source) {
                            "ai_photo" -> "Foto / Print IA"
                            "pasted_text" -> "Texto SEFAZ"
                            else -> "QR SEFAZ-RJ"
                        }
                        val payStr = report.draft.paymentMethod?.let { " • $it" }.orEmpty()
                        Text(
                            text = "$sourceLabel • ${report.draft.stateUf}$payStr",
                            color = c.textMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { if (!isSaving) onDismiss() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, "Fechar", tint = c.textMuted)
                    }
                }

                // 3 KPIs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AuditKpiCard(
                        label = "CARRINHO",
                        value = FinanceEngine.formatCurrency(report.cartTotal),
                        color = c.textMain,
                        modifier = Modifier.weight(1f)
                    )
                    AuditKpiCard(
                        label = "CUPOM",
                        value = FinanceEngine.formatCurrency(report.receiptTotal),
                        color = c.accent,
                        modifier = Modifier.weight(1f)
                    )
                    val deltaPrefix = if (report.netDelta > 0.01) "+" else if (report.netDelta < -0.01) "−" else ""
                    val deltaColor = when {
                        report.netDelta > 0.05 -> c.danger
                        report.netDelta < -0.05 -> c.success
                        else -> c.textMain
                    }
                    AuditKpiCard(
                        label = "DIFERENÇA",
                        value = "$deltaPrefix${FinanceEngine.formatCurrency(abs(report.netDelta))}",
                        color = deltaColor,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (report.discountTotal > 0.0) {
                    Surface(
                        color = c.successSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Descontos na nota: ${FinanceEngine.formatCurrency(report.discountTotal)}",
                            color = c.success,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                if (report.historyMatchedCount > 0) {
                    val parts = buildList {
                        add("${report.historyMatchedCount} no histórico")
                        if (report.historyCheaperCount > 0) add("${report.historyCheaperCount} mais barato${if (report.historyCheaperCount == 1) "" else "s"}")
                        if (report.historyMoreExpensiveCount > 0) add("${report.historyMoreExpensiveCount} mais caro${if (report.historyMoreExpensiveCount == 1) "" else "s"}")
                    }
                    Surface(
                        color = c.accentSoft,
                        border = BorderStroke(0.5.dp, c.accent.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Comparativo histórico: ${parts.joinToString(" • ")}",
                            color = c.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                } else if (report.rows.isNotEmpty()) {
                    Surface(
                        color = c.bgElevated,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Primeira nota desses itens — nos próximos cupons o comparativo de mercado aparece aqui.",
                            color = c.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // Filter chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AuditFilterMode.entries.forEach { mode ->
                        val count = when (mode) {
                            AuditFilterMode.ALL -> report.rows.size
                            AuditFilterMode.OVERCHARGED -> report.overchargedCount
                            AuditFilterMode.DISCOUNTED -> report.discountedCount
                            AuditFilterMode.EXTRA -> report.extraCount
                            AuditFilterMode.MISSING -> report.missingCount
                        }
                        val selected = filter == mode
                        Surface(
                            onClick = { filter = mode },
                            color = if (selected) c.accentSoft else c.bgElevated,
                            border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "${mode.label} ($count)",
                                color = if (selected) c.accent else c.textMuted,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // Audit rows list
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredRows, key = { it.id }) { row ->
                        AuditRowCard(row = row)
                    }
                }

                // Action options
                Surface(
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (activeList != null && matchedCount > 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { alsoUpdateCartPrices = !alsoUpdateCartPrices },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = alsoUpdateCartPrices,
                                    onCheckedChange = { alsoUpdateCartPrices = it }
                                )
                                Text(
                                    text = "Atualizar preços reais da nota no carrinho ($matchedCount)",
                                    color = c.textMain,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (ShoppingFinanceBridge.ENABLE_FINANCE_EXPORT) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !listAlreadyExported) {
                                        alsoExportToFinance = !alsoExportToFinance
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = alsoExportToFinance,
                                    enabled = !listAlreadyExported,
                                    onCheckedChange = { alsoExportToFinance = it }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (listAlreadyExported) "Lista já lançada no Finanças ✓" else "Lançar no meu Finanças pessoal",
                                        color = if (listAlreadyExported) c.textMuted else c.financeGreen,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Conta individual isolada do casal • status Pago",
                                        color = c.textMuted,
                                        fontSize = 10.5.sp
                                    )
                                }
                            }
                            if (alsoExportToFinance && !listAlreadyExported) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(start = 12.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FinanceEngine.EXPENSE_CATEGORIES.forEach { cat ->
                                        val sel = selectedFinanceCat == cat
                                        Surface(
                                            onClick = { selectedFinanceCat = cat },
                                            color = if (sel) c.financeGreenSoft else c.bgCard,
                                            border = BorderStroke(1.dp, if (sel) c.financeGreen else c.border),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = cat,
                                                color = if (sel) c.financeGreen else c.textMuted,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (activeList != null && activeList.status == "active") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { alsoCloseActiveList = !alsoCloseActiveList },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = alsoCloseActiveList,
                                    onCheckedChange = { alsoCloseActiveList = it }
                                )
                                Text(
                                    text = "Encerrar lista \"${activeList.title}\" como concluída",
                                    color = c.textMain,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancelar", color = c.textMuted)
                    }
                    Button(
                        onClick = {
                            onConfirm(
                                alsoUpdateCartPrices,
                                alsoExportToFinance,
                                selectedFinanceCat,
                                alsoCloseActiveList
                            )
                        },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.7f)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(color = c.onAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Salvar Nota & Histórico", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditKpiCard(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgElevated,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = c.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(value, color = color, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AuditRowCard(row: ReceiptAuditRow) {
    val c = ShopTheme.colors
    val (badgeBg, badgeFg) = when (row.status) {
        ReceiptAuditStatus.OVERCHARGED -> c.dangerSoft to c.danger
        ReceiptAuditStatus.DISCOUNTED -> c.successSoft to c.success
        ReceiptAuditStatus.MATCHED_OK -> c.bgCard to c.financeGreen
        ReceiptAuditStatus.EXTRA_IN_RECEIPT -> c.accentSoft to c.accent
        ReceiptAuditStatus.MISSING_IN_RECEIPT -> c.bgCard to c.textMuted
    }
    Surface(
        color = c.bgElevated,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = row.displayName,
                    color = c.textMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = row.detailText,
                    color = c.textMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!row.historyBadgeLabel.isNullOrBlank()) {
                    val histBg = when {
                        row.historyIsLower -> c.successSoft
                        row.historyIsHigher -> c.dangerSoft
                        else -> c.bgCard
                    }
                    val histFg = when {
                        row.historyIsLower -> c.success
                        row.historyIsHigher -> c.danger
                        else -> c.textMuted
                    }
                    Surface(
                        color = histBg,
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Text(
                            text = row.historyBadgeLabel,
                            color = histFg,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (!row.historyDetailText.isNullOrBlank()) {
                        Text(
                            text = row.historyDetailText,
                            color = histFg.copy(alpha = 0.88f),
                            fontSize = 10.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = row.badgeLabel,
                        color = badgeFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                if (row.receiptTotal > 0.0) {
                    Text(
                        text = FinanceEngine.formatCurrency(row.receiptTotal),
                        color = c.textMain,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
fun PriceHistoryAndMarketsDialog(
    insights: List<ProductPriceInsight>,
    initialProductKey: String?,
    onDismiss: () -> Unit
) {
    val c = ShopTheme.colors
    var selectedKey by remember(insights, initialProductKey) {
        mutableStateOf(
            initialProductKey?.takeIf { k -> insights.any { it.productKey == k } }
                ?: insights.firstOrNull()?.productKey
        )
    }
    val selected = insights.firstOrNull { it.productKey == selectedKey } ?: insights.firstOrNull()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = c.bgCard,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.86f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Histórico & Mercados RJ", color = c.textMain, fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp)
                        Text("Evolução normalizada por R\$/kg, R\$/L ou un", color = c.textMuted, fontSize = 11.5.sp)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, "Fechar", tint = c.textMuted)
                    }
                }

                if (insights.isEmpty() || selected == null) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Leia ao menos uma nota fiscal para destravar gráficos e ranking de mercados.",
                            color = c.textMuted,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        insights.take(16).forEach { ins ->
                            val active = ins.productKey == selected.productKey
                            Surface(
                                onClick = { selectedKey = ins.productKey },
                                color = if (active) c.accentSoft else c.bgElevated,
                                border = BorderStroke(1.dp, if (active) c.accent else c.border),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = ins.displayName,
                                    color = if (active) c.accent else c.textMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AuditKpiCard(
                            label = "MENOR / ${selected.baseUnitLabel.uppercase()}",
                            value = FinanceEngine.formatCurrency(selected.minPrice),
                            color = c.financeGreen,
                            modifier = Modifier.weight(1f)
                        )
                        AuditKpiCard(
                            label = "MÉDIA HIST.",
                            value = FinanceEngine.formatCurrency(selected.averagePrice),
                            color = c.textMain,
                            modifier = Modifier.weight(1f)
                        )
                        AuditKpiCard(
                            label = "ÚLTIMO",
                            value = FinanceEngine.formatCurrency(selected.latestPrice),
                            color = c.accent,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Sparkline Canvas
                    Surface(
                        color = c.bgElevated,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Evolução (${selected.points.size} registro${if (selected.points.size == 1) "" else "s"})",
                                color = c.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            PriceSparklineCanvas(
                                prices = selected.points.map { it.unitPrice },
                                accent = c.accent,
                                dotColor = c.financeGreen,
                                gridColor = c.border,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                val firstPt = selected.points.first()
                                val lastPt = selected.points.last()
                                Text(
                                    text = "${firstPt.issuedAtIso.take(10)} • ${FinanceEngine.formatCurrency(firstPt.unitPrice)}",
                                    color = c.textMuted,
                                    fontSize = 10.5.sp
                                )
                                Text(
                                    text = "${lastPt.issuedAtIso.take(10)} • ${FinanceEngine.formatCurrency(lastPt.unitPrice)}",
                                    color = c.accent,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Text("Ranking de Mercados (RJ)", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(selected.marketRanking) { rank ->
                            Surface(
                                color = if (rank.isCheapest) c.financeGreenSoft else c.bgElevated,
                                border = BorderStroke(1.dp, if (rank.isCheapest) c.financeGreen else c.border),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (rank.isCheapest) "🏆 ${rank.storeName}" else rank.storeName,
                                            color = if (rank.isCheapest) c.financeGreen else c.textMain,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Última nota: ${rank.lastSeenIso.take(10)}",
                                            color = c.textMuted,
                                            fontSize = 10.5.sp
                                        )
                                    }
                                    Text(
                                        text = "${FinanceEngine.formatCurrency(rank.bestPrice)}/${rank.baseUnitLabel}",
                                        color = if (rank.isCheapest) c.financeGreen else c.textMain,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PriceSparklineCanvas(
    prices: List<Double>,
    accent: Color,
    dotColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (prices.isEmpty()) return@Canvas
        val minVal = prices.minOrNull() ?: 0.0
        val maxVal = prices.maxOrNull() ?: minVal
        val span = (maxVal - minVal).coerceAtLeast(0.01)
        val padX = 14.dp.toPx()
        val padY = 12.dp.toPx()
        val plotW = (size.width - padX * 2).coerceAtLeast(1f)
        val plotH = (size.height - padY * 2).coerceAtLeast(1f)

        drawLine(
            color = gridColor,
            start = Offset(padX, size.height - padY),
            end = Offset(size.width - padX, size.height - padY),
            strokeWidth = 1.dp.toPx()
        )
        drawLine(
            color = gridColor.copy(alpha = 0.55f),
            start = Offset(padX, padY + plotH / 2f),
            end = Offset(size.width - padX, padY + plotH / 2f),
            strokeWidth = 1.dp.toPx()
        )

        val coords = prices.mapIndexed { idx, v ->
            val x = if (prices.size == 1) padX + plotW / 2f else padX + plotW * idx / (prices.size - 1).toFloat()
            val normY = ((v - minVal) / span).toFloat().coerceIn(0f, 1f)
            val y = padY + plotH * (1f - normY)
            Offset(x, y)
        }

        if (coords.size >= 2) {
            val path = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                coords.drop(1).forEach { pt -> lineTo(pt.x, pt.y) }
            }
            drawPath(
                path = path,
                color = accent,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        coords.forEachIndexed { idx, pt ->
            val isMin = prices[idx] <= minVal + 0.001
            drawCircle(
                color = if (isMin) dotColor else accent,
                radius = if (idx == coords.lastIndex || isMin) 5.dp.toPx() else 3.5.dp.toPx(),
                center = pt
            )
        }
    }
}

private suspend fun compressUriToJpegBytes(
    context: Context,
    uri: Uri,
    maxSide: Int = 1600,
    quality: Int = 82
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origMax = max(boundsOpts.outWidth, boundsOpts.outHeight)
        if (origMax <= 0) return@withContext null

        var inSample = 1
        while (origMax / inSample > maxSide * 2) {
            inSample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@withContext null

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
}
