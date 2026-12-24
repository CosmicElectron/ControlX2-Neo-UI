package com.jwoglom.controlx2.util

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppVersionCheckTest {
    private fun release(tag: String, page: String = "$ReleasesUrl/tag/$tag", name: String = "") =
        JSONObject().put("tag_name", tag).put("html_url", page).put("name", name)

    @Test
    fun releasesAreCounted() {
        assertEquals(3, releaseNumber("v1.0.0-20261223-r3"))
        assertEquals(12, releaseNumber("1.0.0-20261223-r12"))
        assertNull("the original's names have no count", releaseNumber("v1.0.0-20261223"))
    }

    @Test
    fun onlyALaterReleaseIsAnUpdate() {
        val installed = "1.0.0-20261223-r9"
        assertEquals(UpdateAnswer.UpToDate, readRelease(release("v1.0.0-20261223-r9"), installed))
        assertEquals("ten comes after nine", UpdateAnswer.Newer("v1.1.0-r10", "$ReleasesUrl/tag/v1.1.0-r10"), readRelease(release("v1.1.0-r10"), installed))
        assertEquals("a build of one's own may be ahead", UpdateAnswer.UpToDate, readRelease(release("v1.1.0-r8"), installed))
        assertEquals("not one of ours", UpdateAnswer.UpToDate, readRelease(release("nightly"), installed))
        assertEquals("Release ten", (readRelease(release("v1.1.0-r10", name = "Release ten"), installed) as UpdateAnswer.Newer).name)
    }

    /**
     * The comparison as it stands in the releases 2 to 5, letter by letter the same in all four. Release 2 only knows
     * the page by its earlier name. It must not be changed: these apps are on phones.
     */
    private class InstalledRelease(val name: String, private val releasesUrl: String = "https://github.com/CosmicElectron/ControlX2-Neo-UI/releases") {
        private fun releaseNumber(version: String): Int? = Regex("""-r(\d{1,6})$""").find(version.trim())?.groupValues?.get(1)?.toInt()

        fun readRelease(release: JSONObject, installed: String): UpdateAnswer {
            val tag = release.optString("tag_name")
            val offered = releaseNumber(tag) ?: return UpdateAnswer.UpToDate
            val mine = releaseNumber(installed) ?: 0
            if (offered <= mine) return UpdateAnswer.UpToDate
            // Only a page of this fork is ever opened, whatever the answer says.
            val page = release.optString("html_url").takeIf { it.startsWith("$releasesUrl/") } ?: releasesUrl
            return UpdateAnswer.Newer(release.optString("name").ifBlank { tag }, page)
        }
    }

    private fun isTold(app: InstalledRelease) {
        val next = "1.0.0-20261223-r7"
        val answer = app.readRelease(release(next), app.name)
        assertEquals(next, (answer as UpdateAnswer.Newer).name)
        assertEquals("its own name again is no news", UpdateAnswer.UpToDate, app.readRelease(release(app.name), app.name))
    }

    @Test
    fun release2SeesTheNextOne() = isTold(InstalledRelease("1.0.0-20260504-r2", "https://github.com/CosmicElectron/controlX2/releases"))

    @Test
    fun release3SeesTheNextOne() = isTold(InstalledRelease("1.0.0-20260504-r3"))

    @Test
    fun release4SeesTheNextOne() = isTold(InstalledRelease("1.0.0-20260504-r4"))

    @Test
    fun release5SeesTheNextOne() = isTold(InstalledRelease("1.0.0-20260504-r5"))

    @Test
    fun noOtherPageIsEverOpened() {
        val answer = readRelease(release("v2-r10", page = "https://example.com/app.apk"), "1-r1") as UpdateAnswer.Newer
        assertEquals(ReleasesUrl, answer.page)
    }
}
