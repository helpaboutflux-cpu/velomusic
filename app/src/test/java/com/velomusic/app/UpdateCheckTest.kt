package com.velomusic.app

import com.velomusic.app.net.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {

    @Test
    fun dottedVersionsCompareAsNumbers() {
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.1.3"))
        assertTrue(UpdateChecker.isNewer("1.1.10", "1.1.9"))
        assertTrue(UpdateChecker.isNewer("2.0", "1.99"))
        assertFalse(UpdateChecker.isNewer("1.1.1", "1.1.1"))
        assertFalse(UpdateChecker.isNewer("1.1", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("1.0.9", "1.1.0"))
    }

    @Test
    fun currentVersionIsTheBuiltOne() {
        assertEquals("2.15.11", UpdateChecker.currentVersion())
    }

    @Test
    fun releaseJsonIsReadIntoAnAsset() {
        val json = """
            {
              "tag_name": "v1.1.3",
              "name": "VeloMusic 1.1.2",
              "body": "가사 싱크 수정",
              "draft": false,
              "prerelease": false,
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/a.txt", "size": 12},
                {"name": "VeloMusic-v1.1.3.apk", "browser_download_url": "https://example.com/a.apk", "size": 12000000}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseRelease(json)
        assertEquals("1.1.3", info?.versionName)
        assertEquals("https://example.com/a.apk", info?.apkUrl)
        assertEquals(12_000_000L, info?.sizeBytes)
        assertEquals("가사 싱크 수정", info?.notes)
    }

    @Test
    fun draftWithoutApkIsIgnored() {
        val draft = """{"tag_name":"v9.9.9","draft":true,"assets":[]}"""
        assertNull(UpdateChecker.parseRelease(draft))
        val noAsset = """{"tag_name":"v9.9.9","draft":false,"assets":[{"name":"x.txt"}]}"""
        assertNull(UpdateChecker.parseRelease(noAsset))
    }
}
