package app.ranobesdl.core.adblock

import org.json.JSONArray
import org.json.JSONObject

data class AdBlockRules(
    val version: Int = 1,
    val protectedHosts: List<String> = DEFAULT_PROTECTED_HOSTS,
    val protectedUrlKeywords: List<String> = DEFAULT_PROTECTED_KEYWORDS,
    val blockedHosts: List<String> = emptyList(),
    val blockedUrlPatterns: List<String> = emptyList(),
    val blockedRedirectHosts: List<String> = emptyList(),
    val cosmeticSelectors: List<String> = emptyList(),
) {
    fun toJson(indentSpaces: Int = 2): String {
        val obj = JSONObject().apply {
            put("version", version)
            put("protectedHosts", JSONArray(protectedHosts))
            put("protectedUrlKeywords", JSONArray(protectedUrlKeywords))
            put("blockedHosts", JSONArray(blockedHosts))
            put("blockedUrlPatterns", JSONArray(blockedUrlPatterns))
            put("blockedRedirectHosts", JSONArray(blockedRedirectHosts))
            put("cosmeticSelectors", JSONArray(cosmeticSelectors))
        }
        return obj.toString(indentSpaces)
    }

    companion object {
        val DEFAULT_PROTECTED_HOSTS = listOf(
            "ranobes.net",
            "ranobes.top",
            "ranobes.com",
            "challenges.cloudflare.com",
            "cloudflare.com",
            "hcaptcha.com",
            "newassets.hcaptcha.com",
            "recaptcha.net",
            "www.google.com",
            "www.gstatic.com",
        )

        val DEFAULT_PROTECTED_KEYWORDS = listOf(
            "vb-challenge",
            "vb_challenge",
            "cdn-cgi/challenge-platform",
            "turnstile",
            "hcaptcha",
            "recaptcha",
        )

        fun fromJson(raw: String): AdBlockRules {
            val obj = JSONObject(raw)
            return AdBlockRules(
                version = obj.optInt("version", 1),
                protectedHosts = obj.optStringList("protectedHosts").ifEmpty { DEFAULT_PROTECTED_HOSTS },
                protectedUrlKeywords = obj.optStringList("protectedUrlKeywords").ifEmpty { DEFAULT_PROTECTED_KEYWORDS },
                blockedHosts = obj.optStringList("blockedHosts"),
                blockedUrlPatterns = obj.optStringList("blockedUrlPatterns"),
                blockedRedirectHosts = obj.optStringList("blockedRedirectHosts"),
                cosmeticSelectors = obj.optStringList("cosmeticSelectors"),
            )
        }

        private fun JSONObject.optStringList(key: String): List<String> {
            val arr = optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).trim().takeIf { it.isNotEmpty() }
            }
        }
    }
}
