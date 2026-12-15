package app.ranobesdl.core.backup

import app.ranobesdl.data.db.NovelEpubEntity
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.ReaderBookmarkEntity
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.data.db.TrackedNovelEntity
import org.json.JSONArray
import org.json.JSONObject

data class BackupNovelBundle(
    val novel: TrackedNovelEntity,
    val chapters: List<TrackedChapterEntity>,
    val epubs: List<NovelEpubEntity>,
    val bookmarks: List<ReaderBookmarkEntity>,
)

data class LibraryBackupPayload(
    val version: Int = CURRENT_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val novels: List<BackupNovelBundle>,
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * Pure-JVM JSON serializer/deserializer for full Library backups.
 * Exported backups preserve novel metadata, status, reading/TTS position,
 * URL-keyed chapter states, EPUB records, and reader bookmarks.
 */
object LibraryBackupManager {

    fun toJson(payload: LibraryBackupPayload): String {
        val root = JSONObject().apply {
            put("version", payload.version)
            put("exportedAt", payload.exportedAt)
            put("novels", JSONArray().apply {
                payload.novels.forEach { bundle ->
                    put(serializeBundle(bundle))
                }
            })
        }
        return root.toString(2)
    }

    fun fromJson(raw: String): LibraryBackupPayload {
        val root = JSONObject(raw)
        val version = root.optInt("version", 1)
        val exportedAt = root.optLong("exportedAt", System.currentTimeMillis())
        val arr = root.optJSONArray("novels") ?: JSONArray()
        val novels = (0 until arr.length()).mapNotNull { idx ->
            runCatching { deserializeBundle(arr.getJSONObject(idx)) }.getOrNull()
        }
        return LibraryBackupPayload(
            version = version,
            exportedAt = exportedAt,
            novels = novels,
        )
    }

    private fun serializeBundle(bundle: BackupNovelBundle): JSONObject {
        val n = bundle.novel
        return JSONObject().apply {
            put("novelUrl", n.novelUrl)
            put("listUrl", n.listUrl)
            put("title", n.title)
            put("author", n.author)
            put("coverUrl", n.coverUrl ?: JSONObject.NULL)
            put("status", n.status.name)
            put("totalChaptersOnSite", n.totalChaptersOnSite)
            put("newChaptersCount", n.newChaptersCount)
            put("lastCheckedAt", n.lastCheckedAt)
            put("lastReadChapterUrl", n.lastReadChapterUrl ?: JSONObject.NULL)
            put("lastReadChapterNumber", n.lastReadChapterNumber)
            put("lastReadParagraphIndex", n.lastReadParagraphIndex)
            put("lastReadScrollOffset", n.lastReadScrollOffset)
            put("lastReadAt", n.lastReadAt)
            put("ttsChapterUrl", n.ttsChapterUrl ?: JSONObject.NULL)
            put("ttsParagraphIndex", n.ttsParagraphIndex)
            put("createdAt", n.createdAt)
            put("updatedAt", n.updatedAt)

            put("chapters", JSONArray().apply {
                bundle.chapters.forEach { ch ->
                    put(JSONObject().apply {
                        put("chapterUrl", ch.chapterUrl)
                        put("chapterNumber", ch.chapterNumber)
                        put("title", ch.title)
                        put("isDownloaded", ch.isDownloaded)
                        put("isRead", ch.isRead)
                        put("isFailed", ch.isFailed)
                        put("failReason", ch.failReason ?: JSONObject.NULL)
                        put("isNew", ch.isNew)
                        put("downloadedAt", ch.downloadedAt ?: JSONObject.NULL)
                        put("readAt", ch.readAt ?: JSONObject.NULL)
                    })
                }
            })

            put("epubs", JSONArray().apply {
                bundle.epubs.forEach { e ->
                    put(JSONObject().apply {
                        put("fromChapter", e.fromChapter)
                        put("toChapter", e.toChapter)
                        put("fileUri", e.fileUri)
                        put("fileName", e.fileName)
                        put("fileSizeBytes", e.fileSizeBytes)
                        put("locationLabel", e.locationLabel)
                        put("createdAt", e.createdAt)
                    })
                }
            })

            put("bookmarks", JSONArray().apply {
                bundle.bookmarks.forEach { b ->
                    put(JSONObject().apply {
                        put("chapterUrl", b.chapterUrl)
                        put("chapterNumber", b.chapterNumber)
                        put("chapterTitle", b.chapterTitle)
                        put("paragraphIndex", b.paragraphIndex)
                        put("excerpt", b.excerpt)
                        put("createdAt", b.createdAt)
                    })
                }
            })
        }
    }

    private fun deserializeBundle(obj: JSONObject): BackupNovelBundle {
        val novel = TrackedNovelEntity(
            novelUrl = obj.getString("novelUrl"),
            listUrl = obj.optString("listUrl"),
            title = obj.getString("title"),
            author = obj.optString("author", "Unknown"),
            coverUrl = obj.optNullableString("coverUrl"),
            status = runCatching { NovelStatus.valueOf(obj.optString("status", "READING")) }
                .getOrDefault(NovelStatus.READING),
            totalChaptersOnSite = obj.optInt("totalChaptersOnSite", 0),
            newChaptersCount = obj.optInt("newChaptersCount", 0),
            lastCheckedAt = obj.optLong("lastCheckedAt", 0L),
            lastReadChapterUrl = obj.optNullableString("lastReadChapterUrl"),
            lastReadChapterNumber = obj.optInt("lastReadChapterNumber", 0),
            lastReadParagraphIndex = obj.optInt("lastReadParagraphIndex", 0),
            lastReadScrollOffset = obj.optInt("lastReadScrollOffset", 0),
            lastReadAt = obj.optLong("lastReadAt", 0L),
            ttsChapterUrl = obj.optNullableString("ttsChapterUrl"),
            ttsParagraphIndex = obj.optInt("ttsParagraphIndex", 0),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
        )

        val chArr = obj.optJSONArray("chapters") ?: JSONArray()
        val chapters = (0 until chArr.length()).map { i ->
            val c = chArr.getJSONObject(i)
            TrackedChapterEntity(
                novelId = 0L,
                chapterUrl = c.getString("chapterUrl"),
                chapterNumber = c.optInt("chapterNumber", i + 1),
                title = c.optString("title", ""),
                isDownloaded = c.optBoolean("isDownloaded", false),
                isRead = c.optBoolean("isRead", false),
                isFailed = c.optBoolean("isFailed", false),
                failReason = c.optNullableString("failReason"),
                isNew = c.optBoolean("isNew", false),
                downloadedAt = if (c.isNull("downloadedAt")) null else c.optLong("downloadedAt"),
                readAt = if (c.isNull("readAt")) null else c.optLong("readAt"),
            )
        }

        val epArr = obj.optJSONArray("epubs") ?: JSONArray()
        val epubs = (0 until epArr.length()).map { i ->
            val e = epArr.getJSONObject(i)
            NovelEpubEntity(
                novelId = 0L,
                fromChapter = e.optInt("fromChapter", 1),
                toChapter = e.optInt("toChapter", 1),
                fileUri = e.optString("fileUri", ""),
                fileName = e.optString("fileName", ""),
                fileSizeBytes = e.optLong("fileSizeBytes", 0L),
                locationLabel = e.optString("locationLabel", "Downloads"),
                createdAt = e.optLong("createdAt", System.currentTimeMillis()),
                isMissing = false,
            )
        }

        val bmArr = obj.optJSONArray("bookmarks") ?: JSONArray()
        val bookmarks = (0 until bmArr.length()).map { i ->
            val b = bmArr.getJSONObject(i)
            ReaderBookmarkEntity(
                novelId = 0L,
                chapterUrl = b.getString("chapterUrl"),
                chapterNumber = b.optInt("chapterNumber", 0),
                chapterTitle = b.optString("chapterTitle", ""),
                paragraphIndex = b.optInt("paragraphIndex", 0),
                excerpt = b.optString("excerpt", ""),
                createdAt = b.optLong("createdAt", System.currentTimeMillis()),
            )
        }

        return BackupNovelBundle(
            novel = novel,
            chapters = chapters,
            epubs = epubs,
            bookmarks = bookmarks,
        )
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}
