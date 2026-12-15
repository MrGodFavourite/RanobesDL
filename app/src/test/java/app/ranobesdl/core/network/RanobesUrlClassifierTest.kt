package app.ranobesdl.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class RanobesUrlClassifierTest {

    @Test
    fun classifiesRanobesUrlsAccurately() {
        assertEquals(
            RanobesPageType.NOVEL,
            RanobesUrlClassifier.classify("https://ranobes.net/novels/1205450-shadow-slave.html"),
        )
        assertEquals(
            RanobesPageType.CHAPTER,
            RanobesUrlClassifier.classify("https://ranobes.net/chapters/1205450/987654.html"),
        )
        assertEquals(
            RanobesPageType.CHAPTER_LIST,
            RanobesUrlClassifier.classify("https://ranobes.top/chapters/1205450/page/2/"),
        )
        assertEquals(
            RanobesPageType.SITE,
            RanobesUrlClassifier.classify("https://ranobes.net/ranking/"),
        )
        assertEquals(
            RanobesPageType.EXTERNAL,
            RanobesUrlClassifier.classify("https://example.com/novels/123.html"),
        )
    }
}
