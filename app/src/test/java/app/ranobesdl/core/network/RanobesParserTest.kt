package app.ranobesdl.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RanobesParserTest {

    @Test
    fun parseNovel_extractsTitleAuthorCoverAndListUrl() {
        val url = "https://ranobes.top/novels/120548-lord-of-mysteries.html"
        val html = """
            <html><body>
              <h1 class="title">Lord of Mysteries<span>Sub</span></h1>
              <div class="poster"><a href="#"><img src="/uploads/posts/cover.jpg" /></a></div>
              <ul class="r-fullstory-spec">
                <li>Status: Completed</li>
                <li>Author: <a href="/authors/cuttlefish">Cuttlefish That Loves Diving</a></li>
              </ul>
              <a class="read-continue" rel="index" href="/chapters/120548/">All Chapters</a>
            </body></html>
        """.trimIndent()

        val novel = RanobesParser.parseNovel(url, html)
        assertEquals("Lord of Mysteries", novel.title)
        assertEquals("Cuttlefish That Loves Diving", novel.author)
        assertEquals("https://ranobes.top/uploads/posts/cover.jpg", novel.coverUrl)
        assertEquals("https://ranobes.top/chapters/120548/", novel.listUrl)
    }

    @Test
    fun parseListPage_parsesChaptersDataJson() {
        val base = "https://ranobes.top/chapters/120548/"
        val html = """
            <html><body>
              <script id="chapters-data" type="application/json">
                {
                  "pages_count": 3,
                  "count_all": 72,
                  "chapters": [
                    {"link": "/lord-of-mysteries/102.html"},
                    {"link": "/lord-of-mysteries/101.html"}
                  ]
                }
              </script>
            </body></html>
        """.trimIndent()

        val result = RanobesParser.parseListPage(html, base)
        assertNotNull(result)
        assertEquals(3, result!!.pagesCount)
        assertEquals(72, result.totalChaptersHint)
        assertEquals(
            listOf(
                "https://ranobes.top/lord-of-mysteries/102.html",
                "https://ranobes.top/lord-of-mysteries/101.html",
            ),
            result.links,
        )
    }

    @Test
    fun parseChapter_preservesBoldItalicsAndImagesWhileSkippingAds() {
        val baseUrl = "https://ranobes.top/lord-of-mysteries/101.html"
        val html = """
            <html><body>
              <div id="dle-content">
                <article>
                  <h1>Chapter 1: Crimson<span>Extra</span></h1>
                  <div id="arrticle">
                    <p>Painful! <b>How painful!</b></p>
                    <p>Klein whispered, <em>"What happened?"</em> &amp; looked around.</p>
                    <div class="adsbygoogle">Buy now!</div>
                    <script>alert("xss")</script>
                    <hr/>
                    <p><img data-src="/uploads/ch1_map.png" alt="City Map" /></p>
                  </div>
                </article>
              </div>
            </body></html>
        """.trimIndent()

        val chapter = RanobesParser.parseChapter(html, baseUrl)
        assertNotNull(chapter)
        assertEquals("Chapter 1: Crimson", chapter!!.title)
        assertTrue(chapter.bodyXhtml.contains("<strong>How painful!</strong>"))
        assertTrue(chapter.bodyXhtml.contains("<em>&quot;What happened?&quot;</em>"))
        assertTrue(chapter.bodyXhtml.contains("&amp; looked around."))
        assertTrue(chapter.bodyXhtml.contains("<hr/>"))
        assertTrue(chapter.bodyXhtml.contains("{{IMG:0|City Map}}"))
        assertFalse(chapter.bodyXhtml.contains("Buy now!"))
        assertFalse(chapter.bodyXhtml.contains("alert"))
        assertEquals(listOf("https://ranobes.top/uploads/ch1_map.png"), chapter.imageUrls)
    }

    @Test
    fun parseChapter_returnsNullWhenEmpty() {
        val html = """<html><body><div id="arrticle"><script>var x=1;</script></div></body></html>"""
        assertNull(RanobesParser.parseChapter(html))
    }

    @Test
    fun urlValidation_acceptsRanobesAndRejectsOthers() {
        assertTrue(RanobesParser.isValidRanobesUrl("https://ranobes.top/novels/12345-test.html"))
        assertTrue(RanobesParser.isValidRanobesUrl("http://ranobes.net/novels/12345-test.html"))
        assertFalse(RanobesParser.isValidRanobesUrl("https://example.com/novels/12345.html"))
        assertFalse(RanobesParser.isValidRanobesUrl("not a url"))
    }
}
