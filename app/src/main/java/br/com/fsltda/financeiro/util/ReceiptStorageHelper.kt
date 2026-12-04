package br.com.fsltda.financeiro.util

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object ReceiptStorageHelper {

    fun createCameraReceiptFile(context: Context): File {
        val dir = File(context.filesDir, "receipts").apply { mkdirs() }
        return File(dir, "recibo_${System.currentTimeMillis()}.jpg")
    }

    fun uriForReceiptFile(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun copyUriToInternalReceipt(context: Context, sourceUri: Uri): String? {
        return runCatching {
            val destFile = createCameraReceiptFile(context)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
        }.getOrNull()
    }
}
