package br.com.fsltda.financeiro

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.DashboardTab
import br.com.fsltda.financeiro.model.SharedTransactionDraft
import br.com.fsltda.financeiro.ui.MainViewModel
import br.com.fsltda.financeiro.ui.screens.MainAppRoot
import br.com.fsltda.financeiro.util.ReceiptStorageHelper

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            // Limita o tamanho de fonte do sistema para evitar quebra de layout em telas pequenas
            val base = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    density = base.density,
                    fontScale = base.fontScale.coerceAtMost(1.15f)
                )
            ) {
                MainAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPrivacyModeFromPrefs()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val act = intent?.action ?: return

        when (act) {
            ACTION_SHORTCUT_EXPENSE -> {
                viewModel.openFromExternalDraft(
                    SharedTransactionDraft(
                        type = "expense",
                        date = FinanceEngine.formatDateISO()
                    )
                )
            }

            ACTION_SHORTCUT_INCOME -> {
                viewModel.openFromExternalDraft(
                    SharedTransactionDraft(
                        type = "income",
                        date = FinanceEngine.formatDateISO()
                    )
                )
            }

            ACTION_SHORTCUT_MONTHLY -> {
                viewModel.selectTab(DashboardTab.MONTHLY)
            }

            ACTION_OPEN_TRANSACTIONS -> {
                viewModel.selectTab(DashboardTab.TRANSACTIONS)
            }

            Intent.ACTION_SEND -> {
                val mime = intent.type.orEmpty()
                if (mime.startsWith("text/")) {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    val draft = FinanceEngine.parseSharedReceiptText(sharedText)
                    viewModel.openFromExternalDraft(draft)
                } else if (mime.startsWith("image/")) {
                    val imageUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    val savedPath = imageUri?.let { ReceiptStorageHelper.copyUriToInternalReceipt(this, it) }
                    val extraText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    val parsed = if (extraText.isNotBlank()) {
                        FinanceEngine.parseSharedReceiptText(extraText)
                    } else {
                        SharedTransactionDraft(
                            description = "Comprovante compartilhado",
                            type = "expense",
                            date = FinanceEngine.formatDateISO()
                        )
                    }
                    viewModel.openFromExternalDraft(parsed.copy(receiptImagePath = savedPath))
                }
            }
        }
    }

    companion object {
        const val ACTION_SHORTCUT_EXPENSE = "br.com.fsltda.financeiro.ACTION_SHORTCUT_EXPENSE"
        const val ACTION_SHORTCUT_INCOME = "br.com.fsltda.financeiro.ACTION_SHORTCUT_INCOME"
        const val ACTION_SHORTCUT_MONTHLY = "br.com.fsltda.financeiro.ACTION_SHORTCUT_MONTHLY"
        const val ACTION_OPEN_TRANSACTIONS = "br.com.fsltda.financeiro.ACTION_OPEN_TRANSACTIONS"
    }
}
