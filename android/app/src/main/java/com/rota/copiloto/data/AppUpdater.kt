package com.rota.copiloto.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.rota.copiloto.BuildConfig
import com.rota.copiloto.core.VersionCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val versionTag: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val pageUrl: String,
    val isUpdateAvailable: Boolean
)

sealed class UpdateCheckResult {
    data class Found(val info: AppReleaseInfo) : UpdateCheckResult()
    data class NoReleaseYet(val message: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdater {

    const val RELEASES_PAGE_URL = "https://github.com/kyubruno1/uber-gerenciamento/releases"
    private const val LATEST_API_URL =
        "https://api.github.com/repos/kyubruno1/uber-gerenciamento/releases/latest"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun checkLatestRelease(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(LATEST_API_URL)
            .addHeader("Accept", "application/vnd.github+json")
            .addHeader("User-Agent", "RotaCopiloto/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        runCatching {
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult.NoReleaseYet("Nenhuma versão publicada ainda em Releases.")
                }
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("Falha ao consultar atualizações (HTTP ${resp.code}).")
                }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim()
                val title = json.optString("name", tag).ifBlank { tag }
                val notes = json.optString("body", "").take(600)
                val htmlUrl = json.optString("html_url", RELEASES_PAGE_URL)
                val assets = json.optJSONArray("assets")

                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.equals("rota-copiloto.apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                            break
                        }
                        if (apkUrl.isBlank() && name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                        }
                    }
                }

                if (apkUrl.isBlank()) {
                    return@withContext UpdateCheckResult.NoReleaseYet("Release $tag encontrada, mas sem arquivo APK anexado.")
                }

                val isNewer = VersionCheck.isNewer(tag, BuildConfig.VERSION_NAME)
                UpdateCheckResult.Found(
                    AppReleaseInfo(
                        versionTag = tag,
                        title = title,
                        notes = notes,
                        apkUrl = apkUrl,
                        pageUrl = htmlUrl,
                        isUpdateAvailable = isNewer
                    )
                )
            }
        }.getOrElse {
            UpdateCheckResult.Error("Sem conexão para verificar atualizações.")
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            withContext(Dispatchers.Main) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            return@withContext Result.failure(
                IllegalStateException("Libere 'Instalar apps desconhecidos' para o Rota Copiloto e toque em Atualizar novamente.")
            )
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "rota-copiloto.apk")

        runCatching {
            val req = Request.Builder()
                .url(apkUrl)
                .addHeader("User-Agent", "RotaCopiloto/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Erro ao baixar APK (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IllegalStateException("Resposta vazia ao baixar APK.")
                val total = body.contentLength()
                var downloaded = 0L
                body.byteStream().use { input ->
                    apkFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
            }
        }
    }
}
