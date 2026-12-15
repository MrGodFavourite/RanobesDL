package app.ranobesdl.core.epub

import android.content.Context
import app.ranobesdl.core.network.ChapterContent
import app.ranobesdl.core.network.EmbeddedImage
import app.ranobesdl.core.network.RanobesParser
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.core.network.StorageFullException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Atomic SHA-1 URL-keyed chapter & image cache stored in app-private storage.
 * Canonicalizes URLs before hashing (with fallback lookup on the raw URL key) so resumed
 * downloads always hit previously cached chapters across scheme/fragment/mirror variations.
 */
class ChapterCache(context: Context) {

    private val rootDir = File(context.filesDir, "novels")

    fun novelDir(novelTitle: String): File =
        File(rootDir, EpubBuilder.slug(novelTitle)).apply { mkdirs() }

    fun cacheKey(url: String): String =
        hashUrl(RanobesUrlClassifier.canonicalize(url))

    private fun rawCacheKey(url: String): String = hashUrl(url)

    private fun hashUrl(value: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(20)

    private fun candidateKeys(url: String): List<String> {
        val canonical = cacheKey(url)
        val raw = rawCacheKey(url)
        return if (canonical == raw) listOf(canonical) else listOf(canonical, raw)
    }

    fun hasChapter(novelTitle: String, chapterUrl: String): Boolean {
        val dir = File(rootDir, EpubBuilder.slug(novelTitle))
        if (!dir.exists()) return false
        return candidateKeys(chapterUrl).any { key ->
            File(dir, "$key.json").exists() || File(dir, "$key.txt").exists()
        }
    }

    /**
     * Returns all cached SHA-1 chapter keys present on disk for [novelTitle].
     */
    fun listCachedKeys(novelTitle: String): Set<String> {
        val dir = File(rootDir, EpubBuilder.slug(novelTitle))
        if (!dir.exists()) return emptySet()
        return dir.listFiles()
            ?.filter { it.isFile && (it.extension == "json" || it.extension == "txt") }
            ?.map { it.nameWithoutExtension }
            ?.toSet()
            .orEmpty()
    }

    fun readChapter(novelTitle: String, chapterUrl: String, chapterNumber: Int): ChapterContent? {
        val dir = novelDir(novelTitle)
        for (key in candidateKeys(chapterUrl)) {
            val jsonFile = File(dir, "$key.json")
            if (jsonFile.exists()) {
                val parsed = runCatching {
                    val obj = JSONObject(jsonFile.readText(Charsets.UTF_8))
                    val title = obj.optString("title")
                    val body = obj.optString("bodyXhtml")
                    if (body.isBlank()) return@runCatching null
                    val imgsArr = obj.optJSONArray("imageUrls")
                    val imgs = if (imgsArr != null) {
                        (0 until imgsArr.length()).mapNotNull { i ->
                            imgsArr.optString(i).takeIf { it.isNotBlank() }
                        }
                    } else {
                        emptyList()
                    }
                    ChapterContent(title = title, bodyXhtml = body, imageUrls = imgs, number = chapterNumber)
                }.getOrNull()
                if (parsed != null) return parsed
            }

            // Backward-compatible read for v1.0 plain-text `.txt` cache files
            val legacyFile = File(dir, "$key.txt")
            if (legacyFile.exists()) {
                val lines = runCatching { legacyFile.readLines(Charsets.UTF_8) }.getOrNull()
                if (lines != null && lines.size > 1) {
                    val title = lines[0]
                    val bodyXhtml = lines.drop(1)
                        .filter { it.isNotBlank() }
                        .joinToString("\n") { "<p>${RanobesParser.escapeXml(it)}</p>" }
                    if (bodyXhtml.isNotBlank()) {
                        return ChapterContent(title = title, bodyXhtml = bodyXhtml, number = chapterNumber)
                    }
                }
            }
        }
        return null
    }

    fun writeChapter(novelTitle: String, chapterUrl: String, chapter: ChapterContent) {
        val dir = novelDir(novelTitle)
        val key = cacheKey(chapterUrl)
        val target = File(dir, "$key.json")
        val tmp = File(dir, "$key.json.tmp")
        try {
            val obj = JSONObject().apply {
                put("title", chapter.title.replace(Regex("[\r\n]+"), " "))
                put("bodyXhtml", chapter.bodyXhtml)
                put("imageUrls", JSONArray(chapter.imageUrls))
            }
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(obj.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (e: IOException) {
            tmp.delete()
            if (isNoSpaceError(e)) throw StorageFullException(e)
            throw e
        }
    }

    fun readImage(novelTitle: String, imageUrl: String): EmbeddedImage? {
        val imgDir = File(novelDir(novelTitle), "images")
        for (key in candidateKeys(imageUrl)) {
            val match = imgDir.listFiles { f -> f.isFile && f.name.startsWith("$key.") }?.firstOrNull()
                ?: continue
            val ext = match.extension.lowercase().ifEmpty { "jpg" }
            val bytes = runCatching { match.readBytes() }.getOrNull() ?: continue
            return EmbeddedImage(
                filename = "img_$key.$ext",
                mimeType = EpubBuilder.mimeTypeForExt(ext),
                bytes = bytes,
            )
        }
        return null
    }

    fun writeImage(novelTitle: String, imageUrl: String, bytes: ByteArray, ext: String): EmbeddedImage {
        val imgDir = File(novelDir(novelTitle), "images").apply { mkdirs() }
        val key = cacheKey(imageUrl)
        val cleanExt = ext.lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
        val target = File(imgDir, "$key.$cleanExt")
        val tmp = File(imgDir, "$key.$cleanExt.tmp")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        } catch (e: IOException) {
            tmp.delete()
            if (isNoSpaceError(e)) throw StorageFullException(e)
        }
        return EmbeddedImage(
            filename = "img_$key.$cleanExt",
            mimeType = EpubBuilder.mimeTypeForExt(cleanExt),
            bytes = bytes,
        )
    }

    fun saveCoverLocally(novelTitle: String, bytes: ByteArray, ext: String): String? {
        val coversDir = File(rootDir.parentFile, "covers").apply { mkdirs() }
        val cleanExt = ext.lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
        val target = File(coversDir, "${EpubBuilder.slug(novelTitle)}.$cleanExt")
        return runCatching {
            target.writeBytes(bytes)
            target.absolutePath
        }.getOrNull()
    }

    fun totalCacheBytes(): Long {
        if (!rootDir.exists()) return 0L
        return rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearAll(): Boolean {
        if (!rootDir.exists()) return true
        return rootDir.deleteRecursively()
    }

    private fun isNoSpaceError(e: Throwable): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return msg.contains("enospc") || msg.contains("no space left")
    }
}
