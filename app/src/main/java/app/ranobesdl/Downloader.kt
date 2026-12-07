package app.ranobesdl

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Runs entirely on a background thread. [solveCaptcha], [log] and [progress] are called from that
 * thread, so the caller must hop to the main thread where needed.
 */
class Downloader(
    private val ctx: Context,
    userAgent: String,
    private val delayMs: Long,
    /** Shows the WebView and returns when the person has solved the check; throws if cancelled. */
    private val solveCaptcha: suspend (String) -> Unit,
    private val log: (String) -> Unit,
    private val progress: (done: Int, total: Int) -> Unit,
) {
    private val api = RanobesClient(userAgent)

    private suspend fun fetch(url: String): String {
        var captchaTries = 0
        var rateTries = 0
        while (true) {
            try {
                val body = api.get(url)
                delay(delayMs)
                return body
            } catch (e: ChallengeException) {
                if (++captchaTries > 3) throw IOException("Still blocked after 3 security checks: $url")
                log("Security check, please solve it...")
                solveCaptcha(url)
            } catch (e: RateLimitException) {
                if (++rateTries > 5) throw IOException("The site keeps rate-limiting. Try again later.")
                val wait = 15L * rateTries
                log("Rate limited, waiting ${wait}s...")
                delay(wait * 1000)
            }
        }
    }

    private suspend fun chapterUrls(listUrl: String): List<String> {
        val base = listUrl.trimEnd('/')
        val first = fetch("$base/")
        val (firstLinks, pages) = RanobesClient.parseListPage(first, "$base/")
            ?: throw IOException("Chapter list not readable")
        log("Chapter list: $pages page(s)")
        val perPage = mutableListOf(firstLinks)
        for (p in 2..pages) {
            val h = fetch("$base/page/$p/")
            perPage += (RanobesClient.parseListPage(h, "$base/page/$p/")?.first
                ?: throw IOException("List page $p not readable"))
            progress(p, pages)
        }
        // page 1 = newest chapters, last page = oldest; rows inside a page are newest first
        val seen = HashSet<String>()
        return perPage.asReversed().flatMap { it.asReversed() }.filter { seen.add(it) }
    }

    /** Cache name from the chapter URL, so a changed chapter list can't mix up cached text. */
    private fun cacheKey(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    /** Returns the name of the EPUB saved in Downloads. */
    suspend fun run(novelUrl: String, from: Int, to: Int?): String = withContext(Dispatchers.IO) {
        log("Loading novel page...")
        val novel = RanobesClient.parseNovel(novelUrl, fetch(novelUrl))
        log("${novel.title} - ${novel.author}")

        val urls = chapterUrls(novel.listUrl)
        if (urls.isEmpty()) throw IOException("No chapters found")
        if (from > urls.size) throw IOException("From ($from) is past the last chapter (${urls.size})")
        val last = (to ?: urls.size).coerceAtMost(urls.size)
        if (from > last) throw IOException("From ($from) is higher than To ($last)")
        log("${urls.size} chapters found, downloading $from-$last")

        val cacheDir = File(ctx.filesDir, "novels/${Epub.slug(novel.title)}").apply { mkdirs() }
        val chapters = ArrayList<ChapterText>()
        for (n in from..last) {
            progress(n - from, last - from + 1)
            val cache = File(cacheDir, "${cacheKey(urls[n - 1])}.txt")
            if (cache.exists()) {
                val lines = cache.readLines()
                if (lines.size > 1) { chapters += ChapterText(lines[0], lines.drop(1), n); continue }
            }
            val ch = RanobesClient.parseChapter(fetch(urls[n - 1]))?.copy(number = n)
            if (ch == null) { log("Chapter $n has no readable text, skipped"); continue }
            val tmp = File(cacheDir, "${cache.name}.tmp")
            tmp.writeText(ch.title.replace(Regex("[\r\n]+"), " ") + "\n" + ch.paragraphs.joinToString("\n"))
            tmp.renameTo(cache) // atomic: an interrupted write never leaves a half file
            chapters += ch
        }
        progress(last - from + 1, last - from + 1)
        if (chapters.isEmpty()) throw IOException("No chapter in that range could be read")

        val cover = novel.coverUrl?.let { u ->
            val ext = u.substringBefore('?').substringAfterLast('.').lowercase()
                .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
            api.bytes(u)?.let { it to ext }
        }

        val name = "${Epub.slug(novel.title)}_$from-$last.epub"
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/epub+zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the file in Downloads")
        try {
            resolver.openOutputStream(uri)?.use { Epub.write(it, novel, chapters, cover) }
                ?: throw IOException("Could not open the file for writing")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null) // never leave an empty or broken file behind
            throw e
        }
        // Android renames on a clash ("name (1).epub"), so report the real name
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
    }
}
