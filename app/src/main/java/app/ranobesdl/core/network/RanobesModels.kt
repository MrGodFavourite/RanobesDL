package app.ranobesdl.core.network

data class NovelInfo(
    val url: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val listUrl: String,
)

data class NovelPreview(
    val info: NovelInfo,
    val totalChapters: Int,
    val listPagesCount: Int,
)

data class ListPageChapter(
    val url: String,
    val title: String,
)

data class ListPageResult(
    val links: List<String>,
    val pagesCount: Int,
    val totalChaptersHint: Int? = null,
    val chapters: List<ListPageChapter> = links.map { ListPageChapter(url = it, title = "") },
)

data class ChapterPageLinks(
    val novelUrl: String? = null,
    val listUrl: String? = null,
    val prevChapterUrl: String? = null,
    val nextChapterUrl: String? = null,
)

/**
 * A parsed chapter ready for caching and EPUB generation.
 * [bodyXhtml] contains sanitized XHTML fragments (<p>, <strong>, <em>, <br/>, <hr/>, and image placeholders).
 * [imageUrls] holds absolute URLs referenced by `{{IMG:index}}` tokens inside [bodyXhtml].
 */
data class ChapterContent(
    val title: String,
    val bodyXhtml: String,
    val imageUrls: List<String> = emptyList(),
    val number: Int = 0,
)

data class EmbeddedImage(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddedImage) return false
        return filename == other.filename && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}
