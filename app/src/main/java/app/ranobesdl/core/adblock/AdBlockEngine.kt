package app.ranobesdl.core.adblock

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.File

/**
 * Evaluates WebView resource requests, navigation redirects, pop-ups, and cosmetic hiding rules.
 *
 * Security-check domains and core Ranobes scripts are unconditionally protected first,
 * even if a user accidentally adds an overly broad pattern to the editable rules file.
 */
class AdBlockEngine(initialRules: AdBlockRules) {

    @Volatile
    private var rules: AdBlockRules = initialRules

    @Volatile
    var enabled: Boolean = true

    fun currentRules(): AdBlockRules = rules

    fun updateRules(newRules: AdBlockRules) {
        rules = newRules
    }

    /**
     * Returns true if [url] belongs to a security check or core Ranobes asset that must never be blocked.
     */
    fun isProtectedUrl(url: String): Boolean {
        val lower = url.lowercase()
        val parsed = url.toHttpUrlOrNull()
        val host = parsed?.host?.lowercase().orEmpty()

        // Always protect security challenge keywords
        val protectedKeywords = (AdBlockRules.DEFAULT_PROTECTED_KEYWORDS + rules.protectedUrlKeywords)
            .distinct()
        if (protectedKeywords.any { lower.contains(it.lowercase()) }) {
            return true
        }

        // Always protect security challenge hosts
        if (hostMatchesAny(host, SECURITY_CHECK_HOSTS)) {
            return true
        }

        // Core first-party Ranobes scripts/stylesheets/pages are protected unless explicitly an ad path
        val isCoreRanobes = hostMatchesAny(host, CORE_RANOBES_HOSTS)
        if (isCoreRanobes) {
            val path = parsed?.encodedPath?.lowercase().orEmpty()
            val isExplicitAdPath = path.contains("/ads/") || path.contains("adsbygoogle") || path.contains("popunder")
            if (!isExplicitAdPath) return true
        }

        // User-configured protected hosts (excluding explicit ad paths)
        if (hostMatchesAny(host, rules.protectedHosts)) {
            val isExplicitAdHost = hostMatchesAny(host, rules.blockedHosts)
            if (!isExplicitAdHost) return true
        }

        return false
    }

    /**
     * Decides whether a sub-resource request (script, xhr, image, iframe) should be blocked.
     * Never blocks main-frame navigations here; those are handled by [shouldBlockNavigation].
     */
    fun shouldBlockRequest(url: String, isMainFrame: Boolean = false): Boolean {
        if (!enabled || isMainFrame) return false
        if (url.isBlank() || !url.startsWith("http", ignoreCase = true)) return false
        if (isProtectedUrl(url)) return false

        val parsed = url.toHttpUrlOrNull() ?: return false
        val host = parsed.host.lowercase()
        val lower = url.lowercase()

        if (hostMatchesAny(host, rules.blockedHosts)) return true
        if (rules.blockedUrlPatterns.any { pattern -> lower.contains(pattern.lowercase()) }) return true
        return false
    }

    /**
     * Decides whether a main-frame redirect or pop-up navigation should be blocked.
     */
    fun shouldBlockNavigation(targetUrl: String, isPopup: Boolean = false): Boolean {
        if (!enabled) return false
        if (targetUrl.isBlank()) return isPopup
        if (targetUrl.startsWith("javascript:", ignoreCase = true)) return false
        if (isProtectedUrl(targetUrl)) return false

        val parsed = targetUrl.toHttpUrlOrNull() ?: return isPopup
        val host = parsed.host.lowercase()

        if (hostMatchesAny(host, rules.blockedRedirectHosts) || hostMatchesAny(host, rules.blockedHosts)) {
            return true
        }
        // Block unknown third-party pop-ups while allowing Ranobes / security check / login windows
        if (isPopup && !hostMatchesAny(host, CORE_RANOBES_HOSTS) && !hostMatchesAny(host, SECURITY_CHECK_HOSTS)) {
            return true
        }
        return false
    }

    /**
     * Builds a safe, idempotent JavaScript snippet that injects a CSS rule hiding known ad containers
     * without touching `#arrticle`, chapter text, or security challenge elements.
     */
    fun buildCosmeticCssScript(): String? {
        if (!enabled) return null
        val selectors = rules.cosmeticSelectors
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains("vb-challenge") && !it.contains("cf-") && !it.contains("arrticle") }
        if (selectors.isEmpty()) return null

        val css = selectors.joinToString(", ") + " { display: none !important; visibility: hidden !important; height: 0 !important; }"
        val escapedCss = JSONObject.quote(css)
        return """
            (function() {
                var id = 'ranobesdl-adblock-style';
                var el = document.getElementById(id);
                if (!el) {
                    el = document.createElement('style');
                    el.id = id;
                    (document.head || document.documentElement).appendChild(el);
                }
                el.textContent = $escapedCss;
            })();
        """.trimIndent()
    }

    private fun hostMatchesAny(host: String, candidates: List<String>): Boolean {
        if (host.isEmpty()) return false
        return candidates.any { raw ->
            val target = raw.trim().lowercase()
            target.isNotEmpty() && (host == target || host.endsWith(".$target"))
        }
    }

    companion object {
        private const val ASSET_FILE = "adblock_rules.json"
        private const val LOCAL_FILE = "adblock_rules.json"

        private val CORE_RANOBES_HOSTS = listOf("ranobes.net", "ranobes.top", "ranobes.com")
        private val SECURITY_CHECK_HOSTS = listOf(
            "challenges.cloudflare.com",
            "cloudflare.com",
            "hcaptcha.com",
            "newassets.hcaptcha.com",
            "recaptcha.net",
            "www.gstatic.com",
        )

        fun rulesFile(context: Context): File = File(context.filesDir, LOCAL_FILE)

        fun loadFromStorage(context: Context): AdBlockEngine {
            val file = rulesFile(context)
            if (!file.exists()) {
                copyDefaultRules(context, file)
            }
            val parsed = runCatching { AdBlockRules.fromJson(file.readText(Charsets.UTF_8)) }
                .getOrElse {
                    copyDefaultRules(context, file)
                    runCatching { AdBlockRules.fromJson(file.readText(Charsets.UTF_8)) }
                        .getOrDefault(AdBlockRules())
                }
            return AdBlockEngine(parsed)
        }

        fun readRawRulesText(context: Context): String {
            val file = rulesFile(context)
            if (!file.exists()) copyDefaultRules(context, file)
            return file.readText(Charsets.UTF_8)
        }

        fun saveRawRulesText(context: Context, rawJson: String): Result<AdBlockRules> = runCatching {
            val parsed = AdBlockRules.fromJson(rawJson)
            val file = rulesFile(context)
            val tmp = File(context.filesDir, "$LOCAL_FILE.tmp")
            tmp.writeText(parsed.toJson(2), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(parsed.toJson(2), Charsets.UTF_8)
                tmp.delete()
            }
            parsed
        }

        fun resetToDefaults(context: Context): AdBlockRules {
            val file = rulesFile(context)
            copyDefaultRules(context, file)
            return runCatching { AdBlockRules.fromJson(file.readText(Charsets.UTF_8)) }
                .getOrDefault(AdBlockRules())
        }

        private fun copyDefaultRules(context: Context, target: File) {
            runCatching {
                context.assets.open(ASSET_FILE).use { input ->
                    target.writeBytes(input.readBytes())
                }
            }
        }
    }
}
