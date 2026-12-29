package com.example.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun versionComparisonHandlesSemverAndPrefixes() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.0.1", "1.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.10.0", "1.2.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("2.0", "1.9.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("V1.2.0-beta.1", "1.1.9"))

        assertFalse(AppUpdateChecker.isNewerVersion("v1.0.0", "1.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0", "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.9.5", "1.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("invalid", "1.0"))
    }

    @Test
    fun releaseJsonParserPrefersApkAssetAndSkipsDrafts() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "name": "Access 1.2.0 — V3 Neural Guard",
              "body": "Adds Earned Break detection and pre-spike notifications.",
              "html_url": "https://github.com/G-Sury-A/Access/releases/tag/v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/G-Sury-A/Access/releases/download/v1.2.0/checksums.txt"
                },
                {
                  "name": "access-v1.2.0.apk",
                  "browser_download_url": "https://github.com/G-Sury-A/Access/releases/download/v1.2.0/access-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateChecker.parseLatestReleaseJson(json)
        assertNotNull(parsed)
        assertEquals("1.2.0", parsed!!.latestVersion)
        assertEquals("v1.2.0", parsed.tagName)
        assertEquals(
            "https://github.com/G-Sury-A/Access/releases/download/v1.2.0/access-v1.2.0.apk",
            parsed.preferredOpenUrl
        )

        val draftJson = """{"tag_name":"v9.9.9","html_url":"https://github.com/x","draft":true}"""
        assertNull(AppUpdateChecker.parseLatestReleaseJson(draftJson))
    }
}
