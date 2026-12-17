package app.ranobesdl.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GithubReleaseAssetSelectionTest {

    private val sampleAssets = listOf(
        GithubReleaseAsset("RanobesDL-v3.2.0-arm64-v8a.apk", "https://example/arm64.apk", 18_000_000L),
        GithubReleaseAsset("RanobesDL-v3.2.0-armeabi-v7a.apk", "https://example/armv7.apk", 16_500_000L),
        GithubReleaseAsset("RanobesDL-v3.2.0-universal.apk", "https://example/universal.apk", 22_000_000L),
        GithubReleaseAsset("RanobesDL-v3.2.0-arm64-v8a.apk.sha256", "https://example/arm64.sha256", 96L),
        GithubReleaseAsset("checksums.sha256", "https://example/checksums.sha256", 300L),
    )

    @Test
    fun selectsExactPrimaryAbiWhenAvailable() {
        val picked = GithubReleaseClient.selectBestApkAsset(
            assets = sampleAssets,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        )
        assertEquals("RanobesDL-v3.2.0-arm64-v8a.apk", picked?.name)
    }

    @Test
    fun fallsBackToUniversalWhenNoAbiMatches() {
        val picked = GithubReleaseClient.selectBestApkAsset(
            assets = sampleAssets,
            supportedAbis = listOf("x86_64"),
        )
        assertEquals("RanobesDL-v3.2.0-universal.apk", picked?.name)
    }

    @Test
    fun prefersReleaseApkOverDebugApkForSameAbi() {
        val mixed = listOf(
            GithubReleaseAsset("RanobesDL-v3.2.0-arm64-v8a-debug.apk", "https://example/d.apk", 10L),
            GithubReleaseAsset("RanobesDL-v3.2.0-arm64-v8a.apk", "https://example/r.apk", 10L),
        )
        val picked = GithubReleaseClient.selectBestApkAsset(mixed, listOf("arm64-v8a"))
        assertEquals("RanobesDL-v3.2.0-arm64-v8a.apk", picked?.name)
    }

    @Test
    fun returnsNullWhenOnlyNonApkAssetsExist() {
        val noApks = listOf(
            GithubReleaseAsset("checksums.sha256", "https://example/checksums.sha256", 200L),
            GithubReleaseAsset("source.zip", "https://example/source.zip", 500L),
        )
        assertNull(GithubReleaseClient.selectBestApkAsset(noApks, listOf("arm64-v8a")))
    }

    @Test
    fun findsCompanionSha256AssetAndParsesDigest() {
        val apk = sampleAssets.first()
        val shaAsset = GithubReleaseClient.findSha256Asset(sampleAssets, apk)
        assertEquals("RanobesDL-v3.2.0-arm64-v8a.apk.sha256", shaAsset?.name)

        val expectedHash = "a".repeat(64)
        val parsed = GithubReleaseClient.parseSha256FromText(
            text = "$expectedHash  RanobesDL-v3.2.0-arm64-v8a.apk\n${"b".repeat(64)}  RanobesDL-v3.2.0-universal.apk",
            apkFileName = apk.name,
        )
        assertEquals(expectedHash, parsed)
    }
}
