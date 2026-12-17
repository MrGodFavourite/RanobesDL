package app.ranobesdl.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVersionTest {

    @Test
    fun parsesStandardAndPrefixedVersions() {
        val v1 = SemanticVersion.parseOrNull("v3.2.0")
        assertNotNull(v1)
        assertEquals(SemanticVersion(3, 2, 0), v1)

        val v2 = SemanticVersion.parseOrNull("3.10.2-beta.1+build.42")
        assertNotNull(v2)
        assertEquals(SemanticVersion(3, 10, 2, listOf("beta", "1")), v2)
        assertTrue(v2!!.isPrerelease)

        val vShort = SemanticVersion.parseOrNull("V4.1")
        assertEquals(SemanticVersion(4, 1, 0), vShort)
    }

    @Test
    fun returnsNullForInvalidVersions() {
        assertNull(SemanticVersion.parseOrNull(""))
        assertNull(SemanticVersion.parseOrNull("nightly"))
        assertNull(SemanticVersion.parseOrNull("release-2026"))
    }

    @Test
    fun comparesNumericComponentsProperly() {
        assertTrue(SemanticVersion.isRemoteNewer("v3.10.0", "3.2.0"))
        assertTrue(SemanticVersion.isRemoteNewer("3.2.1", "3.2.0"))
        assertFalse(SemanticVersion.isRemoteNewer("v3.2.0", "3.2.0"))
        assertFalse(SemanticVersion.isRemoteNewer("v3.1.9", "3.2.0"))
    }

    @Test
    fun comparesPrereleasePrecedencePerSemVer() {
        // Stable > pre-release of same base version
        assertTrue(SemanticVersion.isRemoteNewer("v3.2.0", "3.2.0-beta.2"))
        assertFalse(SemanticVersion.isRemoteNewer("v3.2.0-beta.2", "3.2.0"))

        // Pre-release numeric ordering (beta.10 > beta.2)
        assertTrue(SemanticVersion.isRemoteNewer("v3.2.0-beta.10", "3.2.0-beta.2"))
        assertTrue(SemanticVersion.isRemoteNewer("v3.2.0-rc.1", "3.2.0-beta.9"))
    }

    @Test
    fun fallsBackToVersionCodeWhenTagsMatch() {
        assertTrue(
            SemanticVersion.isRemoteNewer(
                remoteTag = "v3.2.0",
                currentVersionName = "3.2.0",
                remoteVersionCode = 12,
                currentVersionCode = 11,
            )
        )
        assertFalse(
            SemanticVersion.isRemoteNewer(
                remoteTag = "v3.2.0",
                currentVersionName = "3.2.0",
                remoteVersionCode = 11,
                currentVersionCode = 11,
            )
        )
        assertEquals(42, SemanticVersion.extractVersionCode("Release notes\nversionCode: 42"))
    }
}
