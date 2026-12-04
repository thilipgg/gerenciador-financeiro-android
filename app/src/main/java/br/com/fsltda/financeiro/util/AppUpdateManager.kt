package br.com.fsltda.financeiro.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import br.com.fsltda.financeiro.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Atualizador interno do app (sem Play Store).
 *
 * Lê o arquivo `apk/version.json` publicado no GitHub. Se o `versionCode` remoto for maior que o
 * instalado, baixa o novo APK e abre o instalador do Android (o usuário só confirma "Atualizar").
 */
object AppUpdateManager {

    private const val VERSION_URL =
        "https://raw.githubusercontent.com/thilipgg/gerenciador-financeiro-android/main/apk/version.json"

    @Serializable
    data class RemoteVersion(
        val versionCode: Int = 0,
        val versionName: String = "",
        val apkUrl: String = "",
        val notes: String = ""
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val client by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    val currentVersionName: String get() = BuildConfig.VERSION_NAME
    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE

    /** Retorna a versão remota se houver uma mais nova; null se já estiver atualizado. */
    suspend fun checkForUpdate(): RemoteVersion? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$VERSION_URL?t=${System.currentTimeMillis()}")
            .header("Cache-Control", "no-cache")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val remote = json.decodeFromString<RemoteVersion>(body)
            if (remote.versionCode > currentVersionCode && remote.apkUrl.isNotBlank()) remote else null
        }
    }

    /** Baixa o APK para o cache interno, reportando progresso de 0f a 1f. */
    suspend fun downloadApk(
        context: Context,
        remote: RemoteVersion,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "FS-LTDA-${remote.versionName}.apk")

        val request = Request.Builder()
            .url("${remote.apkUrl}${if (remote.apkUrl.contains('?')) "&" else "?"}t=${System.currentTimeMillis()}")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body ?: error("Resposta vazia")
            val total = body.contentLength().takeIf { it > 0 } ?: -1L
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    var done = 0L
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        if (target.length() < 1_000_000L) error("Arquivo baixado inválido")
        onProgress(1f)
        target
    }

    /** Verifica se o Android permite que este app instale atualizações. */
    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Abre a tela do sistema "Permitir desta fonte" para o F.S. LTDA. */
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Abre o instalador nativo do Android com o APK baixado. */
    fun launchInstaller(context: Context, apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
