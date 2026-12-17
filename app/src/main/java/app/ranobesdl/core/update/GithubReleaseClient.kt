package app.ranobesdl.core.update

import android.os.Build
import app.ranobesdl.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class GithubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val contentType: String = "",
    val digestSha256: String? = null,
)

data class GithubRelease(
    val tagName: String,
    val title: String,
    val body: String,
    val publishedAt: String,
    val htmlUrl: String,
    val isPrerelease: Boolean,
    val isDraft: Boolean,
    val assets: List<GithubReleaseAsset>,
    val selectedApk: GithubReleaseAsset?,
    val sha256AssetUrl: String?,
)

enum class UpdateErrorReason {
    NO_RELEASES,
    RATE_LIMITED,
    NO_APK_ASSET,
    NETWORK,
    UNKNOWN,
}

sealed interface ReleaseCheckResult {
    data class UpdateAvailable(
        val release: GithubRelease,
        val versionLabel: String,
    ) : ReleaseCheckResult

    data class UpToDate(
        val latestTag: String,
    ) : ReleaseCheckResult

    data class Error(
        val reason: UpdateErrorReason,
        val detail: String? = null,
    ) : ReleaseCheckResult
}

/**
 * Lightweight GitHub Releases API client backed by a dedicated [OkHttpClient]
 * (never shares Ranobes cookies or WebViewCookieJar).
 */
class GithubReleaseClient(
    val httpClient: OkHttpClient = defaultHttpClient(),
    private val owner: String = REPO_OWNER,
    private val repo: String = REPO_NAME,
) {

    suspend fun checkLatestRelease(
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        includePrereleases: Boolean = false,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList(),
    ): ReleaseCheckResult = withContext(Dispatchers.IO) {
        val url = if (includePrereleases) {
            "https://api.github.com/repos/$owner/$repo/releases?per_page=10"
        } else {
            "https://api.github.com/repos/$owner/$repo/releases/latest"
        }

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "RanobesDL/$currentVersionName (Android)")
            .build()

        val response = try {
            httpClient.newCall(request).execute()
        } catch (e: IOException) {
            return@withContext ReleaseCheckResult.Error(UpdateErrorReason.NETWORK, e.message)
        }

        response.use { resp ->
            when (resp.code) {
                404 -> return@withContext ReleaseCheckResult.Error(UpdateErrorReason.NO_RELEASES)
                403, 429 -> return@withContext ReleaseCheckResult.Error(UpdateErrorReason.RATE_LIMITED)
                !in 200..299 -> return@withContext ReleaseCheckResult.Error(
                    UpdateErrorReason.UNKNOWN,
                    "HTTP ${resp.code}",
                )
            }

            val rawBody = resp.body?.string().orEmpty()
            if (rawBody.isBlank()) {
                return@withContext ReleaseCheckResult.Error(UpdateErrorReason.NO_RELEASES)
            }

            val release = try {
                if (includePrereleases) {
                    parseFirstEligibleRelease(JSONArray(rawBody), includePrereleases = true, supportedAbis = supportedAbis)
                } else {
                    parseRelease(JSONObject(rawBody), supportedAbis = supportedAbis)
                }
            } catch (e: Exception) {
                return@withContext ReleaseCheckResult.Error(UpdateErrorReason.UNKNOWN, e.message)
            }

            if (release == null || release.isDraft) {
                return@withContext ReleaseCheckResult.Error(UpdateErrorReason.NO_RELEASES)
            }

            val remoteVersionCode = SemanticVersion.extractVersionCode(release.body)
            val newer = SemanticVersion.isRemoteNewer(
                remoteTag = release.tagName,
                currentVersionName = currentVersionName,
                remoteVersionCode = remoteVersionCode,
                currentVersionCode = currentVersionCode,
            )

            if (!newer) {
                return@withContext ReleaseCheckResult.UpToDate(release.tagName)
            }

            if (release.selectedApk == null) {
                return@withContext ReleaseCheckResult.Error(UpdateErrorReason.NO_APK_ASSET)
            }

            val cleanVersion = release.tagName.trim().removePrefix("v").removePrefix("V")
            ReleaseCheckResult.UpdateAvailable(
                release = release,
                versionLabel = "v$cleanVersion",
            )
        }
    }

    suspend fun fetchExpectedSha256(apkAsset: GithubReleaseAsset, sha256AssetUrl: String?): String? =
        withContext(Dispatchers.IO) {
            if (!apkAsset.digestSha256.isNullOrBlank()) {
                return@withContext apkAsset.digestSha256.lowercase()
            }
            if (sha256AssetUrl.isNullOrBlank()) return@withContext null
            val request = Request.Builder()
                .url(sha256AssetUrl)
                .header("User-Agent", "RanobesDL/${BuildConfig.VERSION_NAME} (Android)")
                .build()
            runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val text = resp.body?.string().orEmpty()
                    parseSha256FromText(text, apkAsset.name)
                }
            }.getOrNull()
        }

    companion object {
        const val REPO_OWNER = "MrGodFavourite"
        const val REPO_NAME = "RanobesDL"
        const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
        const val REPO_RELEASES_URL = "$REPO_URL/releases"

        private val KNOWN_ABI_TOKENS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        private val HEX_64_REGEX = Regex("""\b([0-9a-fA-F]{64})\b""")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        internal fun parseFirstEligibleRelease(
            array: JSONArray,
            includePrereleases: Boolean,
            supportedAbis: List<String>,
        ): GithubRelease? {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val parsed = parseRelease(obj, supportedAbis)
                if (parsed.isDraft) continue
                if (!includePrereleases && parsed.isPrerelease) continue
                return parsed
            }
            return null
        }

        internal fun parseRelease(
            obj: JSONObject,
            supportedAbis: List<String>,
        ): GithubRelease {
            val assetsJson = obj.optJSONArray("assets") ?: JSONArray()
            val assets = buildList {
                for (i in 0 until assetsJson.length()) {
                    val item = assetsJson.optJSONObject(i) ?: continue
                    val name = item.optString("name").orEmpty()
                    val url = item.optString("browser_download_url").orEmpty()
                    if (name.isBlank() || url.isBlank()) continue
                    val rawDigest = item.optString("digest", "").trim()
                    val sha256 = rawDigest
                        .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                        ?.substringAfter(':')
                        ?.trim()
                        ?.takeIf { it.length == 64 }
                    add(
                        GithubReleaseAsset(
                            name = name,
                            downloadUrl = url,
                            sizeBytes = item.optLong("size", 0L),
                            contentType = item.optString("content_type", ""),
                            digestSha256 = sha256,
                        )
                    )
                }
            }
            val selectedApk = selectBestApkAsset(assets, supportedAbis)
            val sha256Asset = selectedApk?.let { findSha256Asset(assets, it) }

            return GithubRelease(
                tagName = obj.optString("tag_name", "").trim(),
                title = obj.optString("name", "").trim(),
                body = obj.optString("body", "").trim(),
                publishedAt = obj.optString("published_at", "").trim(),
                htmlUrl = obj.optString("html_url", REPO_RELEASES_URL).trim(),
                isPrerelease = obj.optBoolean("prerelease", false),
                isDraft = obj.optBoolean("draft", false),
                assets = assets,
                selectedApk = selectedApk,
                sha256AssetUrl = sha256Asset?.downloadUrl,
            )
        }

        /**
         * Selects the best installable APK for [supportedAbis]:
         * 1. Exact ABI match in device preference order (preferring non-debug over debug).
         * 2. Universal APK (`universal` in filename, preferring non-debug).
         * 3. Any `.apk` whose filename does not explicitly target a different ABI.
         */
        fun selectBestApkAsset(
            assets: List<GithubReleaseAsset>,
            supportedAbis: List<String>,
        ): GithubReleaseAsset? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            if (apks.isEmpty()) return null

            fun List<GithubReleaseAsset>.preferRelease(): GithubReleaseAsset? =
                firstOrNull { !it.name.contains("debug", ignoreCase = true) } ?: firstOrNull()

            // 1. Exact ABI match in priority order
            for (abi in supportedAbis) {
                val normalized = abi.lowercase()
                val matches = apks.filter { asset ->
                    val lower = asset.name.lowercase()
                    when (normalized) {
                        "x86" -> lower.contains("x86") && !lower.contains("x86_64")
                        else -> lower.contains(normalized)
                    }
                }
                matches.preferRelease()?.let { return it }
            }

            // 2. Universal APK
            val universals = apks.filter { it.name.contains("universal", ignoreCase = true) }
            universals.preferRelease()?.let { return it }

            // 3. Generic APK without a mismatched ABI token
            val generic = apks.filter { asset ->
                val lower = asset.name.lowercase()
                KNOWN_ABI_TOKENS.none { token ->
                    if (token == "x86") lower.contains("x86") && !lower.contains("x86_64")
                    else lower.contains(token)
                }
            }
            return generic.preferRelease()
        }

        fun findSha256Asset(
            assets: List<GithubReleaseAsset>,
            apkAsset: GithubReleaseAsset,
        ): GithubReleaseAsset? {
            val exact = "${apkAsset.name}.sha256"
            return assets.firstOrNull { it.name.equals(exact, ignoreCase = true) }
                ?: assets.firstOrNull {
                    it.name.equals("checksums.sha256", ignoreCase = true) ||
                        it.name.equals("SHA256SUMS", ignoreCase = true) ||
                        it.name.equals("sha256sums.txt", ignoreCase = true)
                }
        }

        fun parseSha256FromText(text: String, apkFileName: String): String? {
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
            val matchingLine = lines.firstOrNull { it.contains(apkFileName, ignoreCase = true) }
            val target = matchingLine ?: lines.singleOrNull() ?: return null
            return HEX_64_REGEX.find(target)?.groupValues?.getOrNull(1)?.lowercase()
        }
    }
}
