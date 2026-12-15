package com.myuntis.app

import com.myuntis.app.data.repository.AppUpdateEvaluator
import com.myuntis.app.data.repository.AppUpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateEvaluatorTest {

    @Test
    fun comparesVersionNamesNumerically() {
        assertTrue(AppUpdateEvaluator.compareVersionNames("1.0.1", "1.0.0") > 0)
        assertTrue(AppUpdateEvaluator.compareVersionNames("1.10.0", "1.2.0") > 0)
        assertEquals(0, AppUpdateEvaluator.compareVersionNames("v1.0.0", "1.0.0"))
        assertTrue(AppUpdateEvaluator.compareVersionNames("1.0.0", "1.0.1") < 0)
    }

    @Test
    fun parsesVersionJsonAndDetectsNewerCommitOnSameVersion() {
        val json = """
            {
              "versionName": "1.0.0",
              "versionCode": 1,
              "commit": "deadbeef1234567890",
              "commitShort": "deadbee",
              "builtAt": "2026-12-15T12:00:00Z",
              "apkUrl": "https://github.com/azidiu/MyUntis/releases/download/latest/MyUntis.apk"
            }
        """.trimIndent()

        val candidate = AppUpdateEvaluator.parseVersionJson(json)
        assertNotNull(candidate)

        // Different CI commit triggers update
        val newerEval = AppUpdateEvaluator.evaluate(
            candidates = listOf(candidate!!),
            installedVersionName = "1.0.0",
            installedVersionCode = 1,
            installedCommit = "cafebabe00001111"
        )
        assertTrue(newerEval.updateAvailable)

        // Same CI commit -> up to date
        val sameEval = AppUpdateEvaluator.evaluate(
            candidates = listOf(candidate),
            installedVersionName = "1.0.0",
            installedVersionCode = 1,
            installedCommit = "deadbeef1234567890"
        )
        assertFalse(sameEval.updateAvailable)

        // Local build without GIT_COMMIT on identical version -> no false positive
        val localEval = AppUpdateEvaluator.evaluate(
            candidates = listOf(candidate),
            installedVersionName = "1.0.0",
            installedVersionCode = 1,
            installedCommit = ""
        )
        assertFalse(localEval.updateAvailable)
    }

    @Test
    fun detectsSemverTaggedGitHubReleaseEvenOnLocalBuild() {
        val releasesJson = """
            [
              {
                "tag_name": "latest",
                "name": "MyUntis Latest",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/azidiu/MyUntis/releases/tag/latest",
                "assets": [
                  {
                    "name": "MyUntis.apk",
                    "browser_download_url": "https://github.com/azidiu/MyUntis/releases/download/latest/MyUntis.apk"
                  }
                ]
              },
              {
                "tag_name": "v1.2.0",
                "name": "Release 1.2.0",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/azidiu/MyUntis/releases/tag/v1.2.0",
                "assets": [
                  {
                    "name": "MyUntis.apk",
                    "browser_download_url": "https://github.com/azidiu/MyUntis/releases/download/v1.2.0/MyUntis.apk"
                  }
                ]
              }
            ]
        """.trimIndent()

        val candidates = AppUpdateEvaluator.parseReleasesJson(releasesJson)
        val result = AppUpdateEvaluator.evaluate(
            candidates = candidates,
            installedVersionName = "1.0.0",
            installedVersionCode = 1,
            installedCommit = ""
        )
        assertTrue(result.updateAvailable)
        assertEquals("1.2.0", result.bestCandidate?.versionName)
        assertEquals(
            "https://github.com/azidiu/MyUntis/releases/download/v1.2.0/MyUntis.apk",
            result.bestCandidate?.downloadUrl
        )
    }

    @Test
    fun versionSummaryLineMatchesGermanCopyWhenUpToDate() {
        val upToDate = AppUpdateState(
            installedVersionName = "1.0.0",
            installedVersionCode = 1,
            installedCommit = "",
            updateAvailable = false
        )
        assertEquals("Aktuellste Version v1.0.0 installiert", upToDate.versionSummaryLine)

        val withUpdate = AppUpdateState(
            installedVersionName = "1.0.0",
            installedVersionCode = 1,
            installedCommit = "",
            updateAvailable = true,
            latestVersionName = "1.0.1"
        )
        assertTrue(withUpdate.versionSummaryLine.contains("v1.0.1"))
    }
}
