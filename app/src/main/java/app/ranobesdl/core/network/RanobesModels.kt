package app.ranobesdl.core.network

data class NovelInfo(
    val url: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val listUrl: String,
    val rating: Float? = null,
    val votes: Int = 0,
    val genres: List<String> = emptyList(),
    val synopsis: String = "",
    val status: String? = null,
    val novelPageTotalChapters: Int = 0,
    val inlineChapters: List<ListPageChapter> = emptyList(),
)

data class NovelPreview(
    val info: NovelInfo,
    val totalChapters: Int,
    val listPagesCount: Int,
    val firstListPage: ListPageResult? = null,
)

data class CatalogNovelCard(
    val url: String,
    val title: String,
    val coverUrl: String?,
)

data class CatalogPageResult(
    val novels: List<CatalogNovelCard>,
    val hasMore: Boolean,
)

data class RanobesGenre(
    val label: String,
    val slug: String,
)

object RanobesGenres {
    val ALL: List<RanobesGenre> = listOf(
        RanobesGenre("Action", "Action"),
        RanobesGenre("Adventure", "Adventure"),
        RanobesGenre("Comedy", "Comedy"),
        RanobesGenre("Drama", "Drama"),
        RanobesGenre("Fantasy", "Fantasy"),
        RanobesGenre("Game", "Game"),
        RanobesGenre("Harem", "Harem"),
        RanobesGenre("Historical", "Historical"),
        RanobesGenre("Horror", "Horror"),
        RanobesGenre("Josei", "Josei"),
        RanobesGenre("Martial Arts", "Martial%20Arts"),
        RanobesGenre("Mature", "Mature"),
        RanobesGenre("Mecha", "Mecha"),
        RanobesGenre("Mystery", "Mystery"),
        RanobesGenre("Psychological", "Psychological"),
        RanobesGenre("Romance", "Romance"),
        RanobesGenre("School Life", "School%20Life"),
        RanobesGenre("Sci-fi", "Sci-fi"),
        RanobesGenre("Seinen", "Seinen"),
        RanobesGenre("Shoujo", "Shoujo"),
        RanobesGenre("Shounen", "Shounen"),
        RanobesGenre("Slice of Life", "Slice%20of%20Life"),
        RanobesGenre("Sports", "Sports"),
        RanobesGenre("Supernatural", "Supernatural"),
        RanobesGenre("Tragedy", "Tragedy"),
        RanobesGenre("Wuxia", "Wuxia"),
        RanobesGenre("Xianxia", "Xianxia"),
        RanobesGenre("Xuanhuan", "Xuanhuan"),
        RanobesGenre("Adult", "Adult"),
        RanobesGenre("Ecchi", "Ecchi"),
        RanobesGenre("Gender Bender", "Gender%20Bender"),
        RanobesGenre("Shounen Ai", "Shounen%20Ai"),
        RanobesGenre("Smut", "Smut"),
        RanobesGenre("Yaoi", "Yaoi"),
    )
}

data class ListPageChapter(
    val url: String,
    val title: String,
)

data class ListPageResult(
    val links: List<String>,
    val pagesCount: Int,
    val totalChaptersHint: Int? = null,
    val limit: Int? = null,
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
