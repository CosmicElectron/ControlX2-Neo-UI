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
        assertEquals(3, releaseNumber("v1.0.0-20260504-r3"))
        assertEquals(12, releaseNumber("1.0.0-20260504-r12"))
        assertNull("the original's names have no count", releaseNumber("v1.0.0-20260504"))
    }

    @Test
    fun onlyALaterReleaseIsAnUpdate() {
        val installed = "1.0.0-20260504-r9"
        assertEquals(UpdateAnswer.UpToDate, readRelease(release("v1.0.0-20260504-r9"), installed))
        assertEquals("ten comes after nine", UpdateAnswer.Newer("v1.1.0-r10", "$ReleasesUrl/tag/v1.1.0-r10"), readRelease(release("v1.1.0-r10"), installed))
        assertEquals("a build of one's own may be ahead", UpdateAnswer.UpToDate, readRelease(release("v1.1.0-r8"), installed))
        assertEquals("not one of ours", UpdateAnswer.UpToDate, readRelease(release("nightly"), installed))
        assertEquals("Release ten", (readRelease(release("v1.1.0-r10", name = "Release ten"), installed) as UpdateAnswer.Newer).name)
    }

    @Test
    fun noOtherPageIsEverOpened() {
        val answer = readRelease(release("v2-r10", page = "https://example.com/app.apk"), "1-r1") as UpdateAnswer.Newer
        assertEquals(ReleasesUrl, answer.page)
    }
}
