package app.ranobesdl.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class RanobesPageType {
    NOVEL,
    CHAPTER,
    CHAPTER_LIST,
    SITE,
    EXTERNAL,
}

/**
 * Classifies Ranobes URLs and provides canonical normalization so chapters and novels
 * match reliably across domains, http/https, query strings, and trailing slashes.
 */
object RanobesUrlClassifier {

    private val RANOBES_HOSTS = setOf("ranobes.net", "ranobes.top", "ranobes.com")
    private val NOVEL_REGEX = Regex("^/novels/(\\d+)(?:-[^/]+)?\\.html/?$", RegexOption.IGNORE_CASE)
    private val CHAPTER_LIST_REGEX = Regex("^/chapters/(\\d+)(?:/page/\\d+)?/?$", RegexOption.IGNORE_CASE)
    private val CHAPTER_HTML_REGEX = Regex("^/(?:[^/]+/)*(\\d+)\\.html$", RegexOption.IGNORE_CASE)
    private val CHAPTER_SEGMENT_REGEX = Regex("^/chapters/(\\d+)/(\\d+)\\.html$", RegexOption.IGNORE_CASE)

    fun isRanobesHost(host: String): Boolean {
        val h = host.lowercase()
        return RANOBES_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    fun canonicalize(raw: String): String {
        val normalized = RanobesParser.normalizeUrl(raw) ?: return raw.trim()
        val parsed = normalized.toHttpUrlOrNull() ?: return normalized
        return parsed.newBuilder()
            .fragment(null)
            .build()
            .toString()
    }

    fun classify(rawUrl: String?): RanobesPageType {
        if (rawUrl.isNullOrBlank()) return RanobesPageType.EXTERNAL
        val httpUrl = RanobesParser.normalizeUrl(rawUrl)?.toHttpUrlOrNull()
            ?: return RanobesPageType.EXTERNAL
        if (!isRanobesHost(httpUrl.host)) return RanobesPageType.EXTERNAL

        val path = httpUrl.encodedPath
        return when {
            NOVEL_REGEX.matches(path) -> RanobesPageType.NOVEL
            CHAPTER_SEGMENT_REGEX.matches(path) -> RanobesPageType.CHAPTER
            CHAPTER_LIST_REGEX.matches(path) -> RanobesPageType.CHAPTER_LIST
            path.endsWith(".html", ignoreCase = true) &&
                !path.startsWith("/novels/", ignoreCase = true) &&
                !path.startsWith("/user/", ignoreCase = true) &&
                !path.startsWith("/news/", ignoreCase = true) &&
                CHAPTER_HTML_REGEX.matches(path) -> RanobesPageType.CHAPTER
            else -> RanobesPageType.SITE
        }
    }

    fun extractNovelId(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val path = RanobesParser.normalizeUrl(rawUrl)?.toHttpUrlOrNull()?.encodedPath ?: return null
        return NOVEL_REGEX.find(path)?.groupValues?.getOrNull(1)
            ?: CHAPTER_SEGMENT_REGEX.find(path)?.groupValues?.getOrNull(1)
            ?: CHAPTER_LIST_REGEX.find(path)?.groupValues?.getOrNull(1)
    }

    fun buildListUrlFromNovelId(rawUrl: String, novelId: String): String? {
        val parsed = RanobesParser.normalizeUrl(rawUrl)?.toHttpUrlOrNull() ?: return null
        return "${parsed.scheme}://${parsed.host}/chapters/$novelId/"
    }
}
