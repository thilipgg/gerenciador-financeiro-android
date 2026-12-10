package br.com.fsltda.financeiro.shopping

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.FragmentActivity
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.shopping.ui.ShoppingRootScreen
import br.com.fsltda.financeiro.shopping.ui.ShoppingTheme
import br.com.fsltda.financeiro.shopping.ui.ShoppingViewModel

class ShoppingActivity : FragmentActivity() {

    private val viewModel: ShoppingViewModel by viewModels()
    private var pendingShareCode: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingShareCode = extractShareCode(intent)

        setContent {
            val state by viewModel.uiState.collectAsState()
            val base = LocalDensity.current

            LaunchedEffect(state.keepScreenOn) {
                if (state.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = base.density,
                    fontScale = base.fontScale.coerceAtMost(1.15f)
                )
            ) {
                ShoppingTheme(darkTheme = state.isDarkTheme) {
                    ShoppingRootScreen(
                        viewModel = viewModel,
                        onSwitchToFinance = ::switchBackToFinance,
                        onPinShortcut = { pinShoppingShortcut(this@ShoppingActivity) }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val codeToApply = pendingShareCode
        pendingShareCode = null
        viewModel.onForegroundStart(initialShareCode = codeToApply)
    }

    override fun onStop() {
        viewModel.onBackgroundStop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val code = extractShareCode(intent)
        if (!code.isNullOrBlank()) {
            viewModel.onForegroundStart(initialShareCode = code)
        }
    }

    private fun extractShareCode(intent: Intent?): String? =
        intent?.getStringExtra(EXTRA_SHARE_CODE)?.trim()?.takeIf { it.isNotBlank() }

    private fun switchBackToFinance() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    private fun pinShoppingShortcut(context: Context) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            viewModel.showToast("Seu launcher não suporta fixar atalho automaticamente — segure o ícone do app.", isError = true)
            return
        }
        val shortcutIntent = createIntent(context).apply {
            action = ACTION_SHORTCUT_SHOPPING
        }
        val info = ShortcutInfoCompat.Builder(context, "pinned_fs_compras")
            .setShortLabel(context.getString(R.string.shortcut_shopping_short))
            .setLongLabel(context.getString(R.string.shortcut_shopping_long))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(shortcutIntent)
            .build()

        val requested = ShortcutManagerCompat.requestPinShortcut(context, info, null)
        if (requested) {
            viewModel.showToast("Confirme na tela para adicionar o ícone F.S. Compras!")
        } else {
            viewModel.showToast("Não foi possível solicitar a fixação do atalho.", isError = true)
        }
    }

    companion object {
        const val ACTION_SHORTCUT_SHOPPING = "br.com.fsltda.financeiro.ACTION_SHORTCUT_SHOPPING"
        const val EXTRA_SHARE_CODE = "extra_shopping_share_code"

        fun createIntent(context: Context, shareCode: String? = null): Intent =
            Intent(context, ShoppingActivity::class.java).apply {
                action = ACTION_SHORTCUT_SHOPPING
                if (!shareCode.isNullOrBlank()) {
                    putExtra(EXTRA_SHARE_CODE, shareCode.trim().uppercase())
                }
            }
    }
}
