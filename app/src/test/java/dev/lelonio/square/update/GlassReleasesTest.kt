package dev.lelonio.square.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glass-only self updater (v1.0.1): only `glass-v*` tags, right asset, store fallback. */
class GlassReleasesTest {

    private val releases = """
        [
          {
            "tag_name": "v2.15.14",
            "name": "VeloMusic v2.15.14",
            "body": "ordinary VeloMusic release",
            "assets": [{ "name": "VeloMusic-v2.15.14.apk", "browser_download_url": "https://example.com/velomusic.apk", "size": 8000000 }]
          },
          {
            "tag_name": "glass-v1.1.0",
            "name": "Haze v1.1.0",
            "body": "1.1.0 — Haze, White Labs' first work",
            "prerelease": false,
            "assets": [
              { "name": "app-release.apk", "browser_download_url": "https://example.com/other.apk", "size": 1 },
              { "name": "Haze-v1.1.0.apk", "browser_download_url": "https://example.com/Haze-v1.1.0.apk", "size": 29000000 }
            ]
          },
          {
            "tag_name": "glass-v1.0.1",
            "name": "VeloMusic Glass v1.0.1",
            "body": "1.0.1 — glass rebrand",
            "prerelease": false,
            "assets": [
              { "name": "app-release.apk", "browser_download_url": "https://example.com/other.apk", "size": 1 },
              { "name": "VeloMusicGlass-v1.0.1.apk", "browser_download_url": "https://example.com/VeloMusicGlass-v1.0.1.apk", "size": 28000000 }
            ]
          },
          {
            "tag_name": "glass-v1.0.0",
            "body": "first",
            "assets": [{ "name": "VeloMusicGlass-v1.0.0.apk", "browser_download_url": "https://example.com/VeloMusicGlass-v1.0.0.apk", "size": 27900000 }]
          },
          {
            "tag_name": "lite-v1.1.10",
            "assets": [{ "name": "VeloMusicLite-v1.1.10.apk", "browser_download_url": "https://example.com/lite.apk", "size": 1 }]
          }
        ]
    """.trimIndent()

    @Test fun newestGlassReleaseWins() {
        val newest = GlassReleases.newest(releases)
        assertNotNull(newest)
        assertEquals("1.1.0", newest!!.version)
        assertEquals("https://example.com/Haze-v1.1.0.apk", newest.url)
        assertEquals(29000000L, newest.bytes)
        assertTrue(newest.notes.contains("1.1.0"))
    }

    @Test fun legacyVeloMusicGlassAssetsStillResolve() {
        val parsed = GlassReleases.parseReleases(releases)
        val legacy = parsed.first { it.version == "1.0.1" }
        assertEquals("https://example.com/VeloMusicGlass-v1.0.1.apk", legacy.url)
        assertEquals(28000000L, legacy.bytes)
    }

    @Test fun ordinaryVeloMusicTagsAreIgnored() {
        val parsed = GlassReleases.parseReleases(releases)
        assertEquals(listOf("1.1.0", "1.0.1", "1.0.0"), parsed.map { it.version })
        assertTrue(parsed.none { it.url.contains("velomusic.apk") || it.url.contains("lite.apk") })
    }

    @Test fun onlyOrdinaryReleasesMeansNoUpdate() {
        val onlyMain = """
            [{ "tag_name": "v2.15.14", "assets": [{ "name": "VeloMusic-v2.15.14.apk", "browser_download_url": "https://example.com/v.apk", "size": 8 }] }]
        """.trimIndent()
        assertNull(GlassReleases.newest(onlyMain))
        assertTrue(GlassReleases.parseReleases("not json").isEmpty())
    }

    @Test fun oneZeroOneIsNewerThanInstalledOneZeroZero() {
        assertTrue(Updater.isNewer("1.0.1", "1.0.0"))
        assertFalse(Updater.isNewer("1.0.0", "1.0.1"))
        assertFalse(Updater.isNewer("1.0.1", "1.0.1"))
    }

    @Test fun storeCatalogueIsTheFallback() {
        val store = """
            { "version": 2, "apps": [
              { "id": "velomusic", "versionName": "2.15.13", "apkUrl": "https://example.com/velomusic.apk", "sizeBytes": 1 },
              { "id": "velomusic-glass", "versionName": "1.0.1", "apkUrl": "https://example.com/velo-store/apk/VeloMusicGlass-v1.0.1.apk", "sizeBytes": 28111111, "whatsNew": "1.0.1 — rebrand" }
            ] }
        """.trimIndent()
        val entry = GlassReleases.fromStore(store)
        assertNotNull(entry)
        assertEquals("1.0.1", entry!!.version)
        assertEquals("https://example.com/velo-store/apk/VeloMusicGlass-v1.0.1.apk", entry.url)
        assertEquals(28111111L, entry.bytes)
        assertTrue(entry.notes.contains("rebrand"))
        assertNull(GlassReleases.fromStore("{}"))
    }

    @Test fun updaterPointsAtOurRepository() {
        assertEquals("helpaboutflux-cpu/velomusic", Updater.REPO)
        assertTrue(Updater.RELEASES_URL.startsWith("https://github.com/helpaboutflux-cpu/velomusic/releases"))
        assertEquals("glass-v", Updater.GLASS_TAG)
        assertEquals("Haze-", Updater.GLASS_ASSET_PREFIX)
        assertEquals(listOf("Haze-", "VeloMusicGlass-"), Updater.GLASS_ASSET_PREFIXES)
    }
}
