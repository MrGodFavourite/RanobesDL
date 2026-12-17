package app.ranobesdl.core.update

/**
 * Semantic Version (SemVer 2.0.0) parser and comparator with optional `versionCode` fallback.
 *
 * Accepts tags with or without a leading `v`/`V`, 2- or 3-component numbers, optional pre-release
 * tags (e.g. `3.2.0-beta.1`, `v3.2.0-rc2`), and ignores build metadata (`+...`).
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
) : Comparable<SemanticVersion> {

    val isPrerelease: Boolean get() = preRelease.isNotEmpty()

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        // Stable release > any pre-release of the same major.minor.patch
        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1

        val maxParts = maxOf(preRelease.size, other.preRelease.size)
        for (i in 0 until maxParts) {
            val a = preRelease.getOrNull(i)
            val b = other.preRelease.getOrNull(i)
            if (a == null) return -1
            if (b == null) return 1
            if (a == b) continue

            val aNum = a.toLongOrNull()
            val bNum = b.toLongOrNull()
            return when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // Numeric identifiers always have lower precedence than non-numeric
                bNum != null -> 1
                else -> a.compareTo(b, ignoreCase = true)
            }
        }
        return 0
    }

    override fun toString(): String {
        val base = "$major.$minor.$patch"
        return if (preRelease.isEmpty()) base else "$base-${preRelease.joinToString(".")}"
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            """^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$"""
        )
        private val VERSION_CODE_REGEX = Regex(
            """(?i)(?:versionCode|version_code)\s*[:=]\s*(\d+)"""
        )

        fun parseOrNull(raw: String?): SemanticVersion? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return null
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: 0
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            val preRaw = match.groupValues[4]
            val preParts = if (preRaw.isBlank()) {
                emptyList()
            } else {
                preRaw.split('.').filter { it.isNotBlank() }
            }
            return SemanticVersion(major, minor, patch, preParts)
        }

        fun extractVersionCode(body: String?): Int? {
            if (body.isNullOrBlank()) return null
            return VERSION_CODE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        /**
         * Returns true when [remoteTag] represents a newer release than [currentVersionName].
         * Uses SemVer comparison first, falling back to [remoteVersionCode] vs [currentVersionCode]
         * when tags are equal or unparseable.
         */
        fun isRemoteNewer(
            remoteTag: String,
            currentVersionName: String,
            remoteVersionCode: Int? = null,
            currentVersionCode: Int? = null,
        ): Boolean {
            val remote = parseOrNull(remoteTag)
            val current = parseOrNull(currentVersionName)
            if (remote != null && current != null) {
                val cmp = remote.compareTo(current)
                if (cmp != 0) return cmp > 0
                if (remoteVersionCode != null && currentVersionCode != null) {
                    return remoteVersionCode > currentVersionCode
                }
                return false
            }
            if (remoteVersionCode != null && currentVersionCode != null) {
                return remoteVersionCode > currentVersionCode
            }
            return remoteTag.trim().removePrefix("v").removePrefix("V") !=
                currentVersionName.trim().removePrefix("v").removePrefix("V")
        }
    }
}
