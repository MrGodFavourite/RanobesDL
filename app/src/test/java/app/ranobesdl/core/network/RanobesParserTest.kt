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
                <li title="Original status in: Chinese, Japanese, English, etc.">Status: <span>Completed</span></li>
                <li>Author: <a href="/authors/cuttlefish">Cuttlefish That Loves Diving</a></li>
                <li title="Glossary of chapters">Chapters: <span>1432</span></li>
              </ul>
              <div id="mc-fs-genre">
                <a href="/tags/genre/Fantasy/">Fantasy</a>
                <a href="/tags/genre/Mystery/">Mystery</a>
              </div>
              <div id="rate_b"><div><div><div><span class="bold">4.8/5</span></div></div></div></div>
              <div class="rate-stat-num"><span class="small grey">1 240 votes</span></div>
              <div class="moreless">In the waves of steam and machinery, who could achieve extraordinary?</div>
              <a class="read-continue" rel="index" href="/chapters/120548/">All Chapters</a>
              <ul class="chapters-scroll-list">
                <li><a href="/lord-of-mysteries/102.html"><span class="title">Chapter 2</span></a></li>
                <li><a href="/lord-of-mysteries/101.html"><span class="title">Chapter 1</span></a></li>
              </ul>
            </body></html>
        """.trimIndent()

        val novel = RanobesParser.parseNovel(url, html)
        assertEquals("Lord of Mysteries", novel.title)
        assertEquals("Cuttlefish That Loves Diving", novel.author)
        assertEquals("https://ranobes.top/uploads/posts/cover.jpg", novel.coverUrl)
        assertEquals("https://ranobes.top/chapters/120548/", novel.listUrl)
        assertEquals(listOf("Fantasy", "Mystery"), novel.genres)
        assertEquals(4.8f, novel.rating!!, 0.01f)
        assertEquals(1240, novel.votes)
        assertEquals("Completed", novel.status)
        assertEquals(1432, novel.novelPageTotalChapters)
        assertTrue(novel.synopsis.contains("steam and machinery"))
        assertEquals(2, novel.inlineChapters.size)
        assertEquals("https://ranobes.top/lord-of-mysteries/101.html", novel.inlineChapters[0].url)
        assertEquals("Chapter 1", novel.inlineChapters[0].title)
    }

    @Test
    fun parseCatalogPage_parsesModernImgAndLegacyBackgroundCovers() {
        val baseUrl = "https://ranobes.net/novels/"
        val html = """
            <html><body>
              <article class="shortstory">
                <h2 class="title"><a href="/novels/120548-lord-of-mysteries.html">Lord of Mysteries</a></h2>
                <figure class="cover"><img class="cover__img" src="/uploads/posts/lom.jpg" /></figure>
              </article>
              <article class="shortstory">
                <h2 class="title"><a href="https://ranobes.net/novels/555-shadow-slave.html">Shadow Slave</a></h2>
                <figure class="cover" style="background-image: url('/uploads/posts/ss.webp');"></figure>
              </article>
            </body></html>
        """.trimIndent()

        val cards = RanobesParser.parseCatalogPage(html, baseUrl)
        assertEquals(2, cards.size)
        assertEquals("Lord of Mysteries", cards[0].title)
        assertEquals("https://ranobes.net/novels/120548-lord-of-mysteries.html", cards[0].url)
        assertEquals("https://ranobes.net/uploads/posts/lom.jpg", cards[0].coverUrl)
        assertEquals("Shadow Slave", cards[1].title)
        assertEquals("https://ranobes.net/novels/555-shadow-slave.html", cards[1].url)
        assertEquals("https://ranobes.net/uploads/posts/ss.webp", cards[1].coverUrl)
    }

    @Test
    fun parseListPage_parsesChaptersDataJsonIncludingLimit() {
        val base = "https://ranobes.top/chapters/120548/"
        val html = """
            <html><body>
              <script id="chapters-data" type="application/json">
                {
                  "pages_count": 3,
                  "count_all": 72,
                  "limit": 25,
                  "chapters": [
                    {"link": "/lord-of-mysteries/102.html", "title": "Ch 2"},
                    {"link": "/lord-of-mysteries/101.html", "title": "Ch 1"}
                  ]
                }
              </script>
            </body></html>
        """.trimIndent()

        val result = RanobesParser.parseListPage(html, base)
        assertNotNull(result)
        assertEquals(3, result!!.pagesCount)
        assertEquals(72, result.totalChaptersHint)
        assertEquals(25, result.limit)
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
