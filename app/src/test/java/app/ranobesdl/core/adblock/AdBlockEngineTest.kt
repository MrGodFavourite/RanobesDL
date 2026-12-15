package app.ranobesdl.core.adblock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockEngineTest {

    private fun defaultEngine(): AdBlockEngine = AdBlockEngine(
        AdBlockRules(
            blockedHosts = listOf("doubleclick.net", "an.yandex.ru", "popads.net", "googlesyndication.com"),
            blockedUrlPatterns = listOf("/pagead/", "adsbygoogle"),
            blockedRedirectHosts = listOf("popads.net", "adsterra.com"),
            cosmeticSelectors = listOf("ins.adsbygoogle", "[id^='yandex_rtb']", ".cf-turnstile"),
        )
    )

    @Test
    fun blocksKnownAdAndTrackerSubresources() {
        val engine = defaultEngine()
        assertTrue(engine.shouldBlockRequest("https://googleads.g.doubleclick.net/pagead/ads?id=1"))
        assertTrue(engine.shouldBlockRequest("https://an.yandex.ru/system/context.js"))
        assertTrue(engine.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
    }

    @Test
    fun neverBlocksSecurityChecksOrCoreRanobesScripts() {
        val engine = defaultEngine()
        assertFalse(engine.shouldBlockRequest("https://ranobes.net/templates/ranobes/js/main.js"))
        assertFalse(engine.shouldBlockRequest("https://ranobes.top/engine/classes/js/jquery.js"))
        assertFalse(engine.shouldBlockRequest("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertFalse(engine.shouldBlockRequest("https://ranobes.net/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1"))
        assertFalse(engine.shouldBlockRequest("https://newassets.hcaptcha.com/captcha/v1/api.js"))
        assertFalse(engine.shouldBlockRequest("https://ranobes.net/vb-challenge/verify"))
    }

    @Test
    fun blocksAdPopupsAndRedirectsWhileAllowingRanobesNavigation() {
        val engine = defaultEngine()
        assertTrue(engine.shouldBlockNavigation("https://popads.net/pop?id=99", isPopup = true))
        assertTrue(engine.shouldBlockNavigation("https://adsterra.com/redirect", isPopup = false))
        assertTrue(engine.shouldBlockNavigation("https://random-spam-site.example/offer", isPopup = true))
        assertFalse(engine.shouldBlockNavigation("https://ranobes.net/novels/12345.html", isPopup = false))
        assertFalse(engine.shouldBlockNavigation("https://challenges.cloudflare.com/turnstile", isPopup = true))
    }

    @Test
    fun disablingEngineAllowsAllRequests() {
        val engine = defaultEngine()
        engine.enabled = false
        assertFalse(engine.shouldBlockRequest("https://an.yandex.ru/system/context.js"))
        assertFalse(engine.shouldBlockNavigation("https://popads.net/pop", isPopup = true))
    }

    @Test
    fun cosmeticScriptExcludesChallengeSelectors() {
        val engine = defaultEngine()
        val script = engine.buildCosmeticCssScript()
        assertNotNull(script)
        assertTrue(script!!.contains("adsbygoogle"))
        assertFalse(script.contains("cf-turnstile"))
    }
}
