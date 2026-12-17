package app.ranobesdl.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import app.ranobesdl.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Streams an APK release asset to `cacheDir/updates/`, verifies file size and SHA-256 integrity,
 * cleans up stale APKs, and builds the `FileProvider` install intent.
 */
class ApkDownloader(
    private val context: Context,
    private val httpClient: OkHttpClient,
) {

    fun updatesDir(): File = File(context.cacheDir, "updates").apply { mkdirs() }

    fun cleanOldUpdates(keepFileName: String? = null) {
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.name != keepFileName) {
                runCatching { file.delete() }
            }
        }
    }

    suspend fun downloadAndVerify(
        asset: GithubReleaseAsset,
        expectedSha256: String?,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        cleanOldUpdates(keepFileName = safeName)

        val targetFile = File(updatesDir(), safeName)
        val partFile = File(updatesDir(), "$safeName.part")
        if (partFile.exists()) partFile.delete()

        val request = Request.Builder()
            .url(asset.downloadUrl)
            .header("User-Agent", "RanobesDL/${BuildConfig.VERSION_NAME} (Android)")
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IOException("Empty response body")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L

                body.byteStream().use { input ->
                    partFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, totalBytes)
                        }
                        output.flush()
                    }
                }

                onVerifying()

                if (downloaded <= 0L) {
                    throw IOException("Downloaded APK is empty")
                }
                if (asset.sizeBytes > 0L && downloaded != asset.sizeBytes) {
                    throw ChecksumMismatchException(
                        "Size mismatch: expected ${asset.sizeBytes}, got $downloaded"
                    )
                }
                if (!expectedSha256.isNullOrBlank()) {
                    val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualHex.equals(expectedSha256.trim(), ignoreCase = true)) {
                        throw ChecksumMismatchException("SHA-256 mismatch")
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                targetFile
            }
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            throw t
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun createUnknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createInstallIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

class ChecksumMismatchException(message: String) : IOException(message)
