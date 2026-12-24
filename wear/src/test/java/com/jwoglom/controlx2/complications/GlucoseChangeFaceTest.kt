package com.jwoglom.controlx2.complications

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.snapshots.pumpSeconds
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** "Glucose, arrow and change": the change since the reading before is the title, from the readings this watch has heard. */
@RunWith(RobolectricTestRunner::class)
class GlucoseChangeFaceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = StatePrefs(context)
    private val now: Instant = Instant.ofEpochSecond(Instant.now().epochSecond)

    @Before
    fun clean() {
        for (file in listOf("WearX2", "glucose_trace")) context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun hears(secondsAgo: Long, mgdl: Int) = prefs.remember(CurrentEGVGuiDataResponse(pumpSeconds(now.minusSeconds(secondsAgo)), mgdl, 1, 0), now.minusSeconds(secondsAgo))
    private fun arrow(icon: Int) = prefs.remember(HomeScreenMirrorResponse(icon, 255, 0, 0, 0, 0, 0, false, true), now)

    private data class Shown(val text: String, val title: String?, val image: Int, val spoken: String)

    private fun ask(type: ComplicationType, at: Instant = now): Shown {
        val line = runBlocking { Robolectric.buildService(GlucoseChangeComplicationDataSourceService::class.java).create().get().onComplicationRequest(ComplicationRequest(1, type, false)) }!!
        val data = line.timelineEntries.firstOrNull { it.validity.start <= at && at < it.validity.end }?.complicationData ?: line.defaultComplicationData
        return shown(data, at)
    }

    private fun shown(data: ComplicationData, at: Instant): Shown {
        fun ComplicationText?.says() = this?.getTextAt(context.resources, at)?.toString()
        return when (data) {
            is ShortTextComplicationData -> Shown(data.text.says()!!, data.title.says(), data.monochromaticImage!!.image.resId, data.contentDescription.says()!!)
            is RangedValueComplicationData -> Shown(data.text.says()!!, data.title.says(), data.monochromaticImage!!.image.resId, data.contentDescription.says()!!)
            else -> error("$data")
        }
    }

    private val both = listOf(ComplicationType.SHORT_TEXT, ComplicationType.RANGED_VALUE)

    @Test
    fun theChangeIsTheTitleAndTheArrowTheImage() {
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        hears(360, 97)
        hears(60, 103)
        arrow(3)
        for (type in both) ask(type).let {
            assertEquals("5.7", it.text)
            assertEquals("+0.3", it.title)
            assertEquals(R.drawable.ic_face_arrow_rising_slowly, it.image)
            assertTrue(it.spoken, it.spoken.endsWith("up 0.3 since the last reading"))
        }
    }

    @Test
    fun inMgPerDlItIsWhole() {
        prefs.updateGlucoseUnit(GlucoseUnit.MGDL)
        hears(330, 140)
        hears(30, 128)
        assertEquals("\u221212", ask(ComplicationType.SHORT_TEXT).title)
    }

    @Test
    fun withoutTheReadingBeforeThereIsNoTitle() {
        hears(60, 103)
        for (type in both) assertNull(ask(type).title)
        // Two readings that are not one step apart.
        clean()
        hears(900, 90)
        hears(60, 103)
        for (type in both) assertNull(ask(type).title)
    }

    /** Long after the reading it goes with it, and the face has none of it any more. */
    @Test
    fun theChangeGoesWithAnOldReading() {
        hears(360, 97)
        hears(60, 103)
        ask(ComplicationType.SHORT_TEXT, now.plusSeconds(11 * 60 + 30)).let {
            assertEquals("--", it.text)
            assertNull(it.title)
        }
    }

    @Test
    fun thePreviewHasAChange() {
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        val preview = Robolectric.buildService(GlucoseChangeComplicationDataSourceService::class.java).create().get().getPreviewData(ComplicationType.RANGED_VALUE)!!
        assertEquals("+0.3", shown(preview, Instant.now()).title)
    }
}
