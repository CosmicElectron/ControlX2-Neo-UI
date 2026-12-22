package com.jwoglom.controlx2.complications

import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.jwoglom.controlx2.complications.internal.figureTimeline
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.complications.internal.figureComplication
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.ReadingState
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/** The watch face shows a figure long after it was given one. It must never pass for a current one. */
@RunWith(RobolectricTestRunner::class)
class WatchFaceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = StatePrefs(context)
    private val now = Instant.parse("2026-12-22T04:00:00Z")
    private val zoneBefore = TimeZone.getDefault()

    @Before
    fun clean() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun zone() = TimeZone.setDefault(zoneBefore)

    private fun reading(mgdl: Int, at: Instant, status: Int = 1) = CurrentEGVGuiDataResponse(
        LocalDateTime.ofInstant(at, ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH, mgdl, status, 0,
    )

    /** In Singapore the pump's clock read as UTC lies eight hours ahead, so a reading looked new for eight hours. */
    @Test
    fun aReadingIsStoredWithTheMomentItWasTaken() {
        for (zone in listOf("Asia/Singapore", "America/New_York", "Europe/Berlin")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            prefs.remember(reading(130, now.minusSeconds(120)))
            assertEquals(zone, now.minusSeconds(120), prefs.glucose().at)
            assertEquals(ReadingState.CURRENT, prefs.glucose().state(now))
            assertEquals(ReadingState.OLD, prefs.glucose().state(now.plus(Duration.ofMinutes(15))))

            // The other way in: clientcomm passes the same pump time on as if it were UTC.
            prefs.updateCgmReading("131", Dates.fromJan12008EpochSecondsToDate(reading(131, now.minusSeconds(60)).bgReadingTimestampSeconds))
            assertEquals(zone, now.minusSeconds(60), prefs.glucose().at)
        }
    }

    @Test
    fun theUnitIsKeptAndNotGuessed() {
        assertNull(prefs.knownGlucoseUnit)
        assertEquals(GlucoseUnit.MGDL, prefs.glucoseUnit)
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        assertEquals(GlucoseUnit.MMOL, StatePrefs(context).knownGlucoseUnit)
        assertEquals(GlucoseUnit.MMOL, StatePrefs(context).glucose().unit)
    }

    @Test
    fun whichPumpIsKept() {
        assertNull(prefs.pumpModel)
        prefs.pumpModel = KnownDeviceModel.MOBI
        assertEquals(KnownDeviceModel.MOBI, StatePrefs(context).pumpModel)
    }

    @Test
    fun glucose() {
        val g = GlucoseNow(GlucoseReading.Value(130), at = now.minusSeconds(120), unit = GlucoseUnit.MMOL)
        val fresh = glucoseFace(g, now, ZoneOffset.UTC)
        assertEquals("7.2", fresh.text)
        assertEquals(Wx.colors.glucoseInRange, fresh.color)
        assertEquals("the face counts up from the reading itself", now.minusSeconds(120), fresh.since)
        assertFalse(fresh.old)
        assertEquals("Glucose 7.2 mmol/L, in range, at 3:58 am", fresh.spoken)

        val old = glucoseFace(g, now.plusSeconds(1800), ZoneOffset.UTC)
        assertTrue(old.old)
        assertEquals("the colour of a range is only for a current reading", Wx.colors.textMuted, old.color)
        assertEquals("Glucose 7.2 mmol/L, old reading at 3:58 am", old.spoken)
    }

    @Test
    fun theSensorsScale() {
        fun face(status: Int, mgdl: Int = 0): FaceText {
            prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
            prefs.remember(reading(mgdl, now.minusSeconds(60), status))
            return glucoseFace(prefs.glucose(), now)
        }
        face(2).let { assertEquals("LOW", it.text); assertEquals(Wx.colors.glucoseUrgentLow, it.color); assertEquals(it.min, it.value) }
        face(3).let { assertEquals("HIGH", it.text); assertEquals(it.max, it.value) }
        face(4, mgdl = 110).let { assertEquals("--", it.text); assertNull(it.since) }
        face(1, mgdl = 390).let { assertEquals("21.6", it.text); assertEquals("a bar cannot be more than full", it.max, it.value) }
    }

    @Test
    fun aReadingWithoutATimeIsNoNumberOnTheFace() {
        val face = glucoseFace(GlucoseNow(GlucoseReading.Value(130), at = null, unit = GlucoseUnit.MMOL), now)
        assertEquals("--", face.text)
        assertEquals("Glucose, time unclear", face.spoken)
        assertEquals("--", glucoseFace(GlucoseNow(GlucoseReading.Value(130), at = now.plusSeconds(3600), unit = GlucoseUnit.MMOL), now).text)
    }

    @Test
    fun aFigureGrowsOldOnTheFaceWithoutAWordFromTheApp() {
        val at = now.minusSeconds(120)
        fun timeline(at: Instant?, asked: Instant = now) = figureTimeline(ComplicationType.SHORT_TEXT, at, GONE_AFTER, { iobFace("1.85", at, it) }, asked) { type, face ->
            figureComplication(context, type, face, R.drawable.bolus_icon, null)
        }!!
        fun shownAt(time: Instant): Pair<String, String?> {
            val line = timeline(at)
            val data = line.timelineEntries.firstOrNull { it.validity.start <= time && time < it.validity.end }?.complicationData ?: line.defaultComplicationData
            return (data as ShortTextComplicationData).run { text.getTextAt(context.resources, time).toString() to title?.getTextAt(context.resources, time)?.toString() }
        }
        assertEquals("1.85 u" to null, shownAt(now))
        assertEquals("1.85 u" to "15m", shownAt(at.plusSeconds(15 * 60)))
        assertEquals("--" to "2h 5m", shownAt(at.plusSeconds(125 * 60)))
        assertEquals("--", shownAt(at.plus(Duration.ofDays(3))).first)
        assertEquals("nothing stored, nothing to grow old", 0, timeline(null).timelineEntries.size)
        assertEquals("one that is old already", 1, timeline(at, asked = at.plusSeconds(1800)).timelineEntries.size)
        assertEquals("the battery lasts longer", "72%", batteryFace("72", now, now.plusSeconds(7200)).text)
        assertEquals("--", batteryFace("72", now, now.plusSeconds(13 * 3600)).text)
    }

    /** The whole way: what the watch face asks this app for. */
    @Test
    fun theFaceIsAnsweredFromWhatIsKept() {
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        val service = Robolectric.buildService(CGMReadingComplicationDataSourceService::class.java).create().get()
        fun answer() = runBlocking { service.onComplicationRequest(ComplicationRequest(1, ComplicationType.SHORT_TEXT, false)) }!!
        fun text() = (answer().defaultComplicationData as ShortTextComplicationData).text.getTextAt(context.resources, Instant.now()).toString()
        assertEquals("--", text())
        prefs.remember(reading(130, Instant.now().minusSeconds(60)))
        assertEquals("7.2", text())
        assertEquals("it knows what comes next", 2, answer().timelineEntries.size)
        prefs.remember(reading(0, Instant.now().minusSeconds(30), status = 2))
        assertEquals("LOW", text())
        prefs.remember(reading(140, Instant.now().minusSeconds(2 * 3600)))
        assertEquals("--", text())
    }

    @Test
    fun nothingStoredYet() {
        assertEquals("--", glucoseFace(prefs.glucose(), now).text)
        assertEquals("this used to throw", "--", batteryFace(prefs.pumpBattery?.first, prefs.pumpBattery?.second, now).text)
        assertEquals("--", iobFace(null, null, now).text)
        assertNull(prefs.lastHeard)
    }

    @Test
    fun batteryAndInsulin() {
        prefs.remember(CurrentBatteryV1Response(72, 72))
        assertEquals("72%", batteryFace(prefs.pumpBattery?.first, prefs.pumpBattery?.second, Instant.now()).text)
        assertNotNull(prefs.lastHeard)
        assertEquals(Wx.colors.glucoseHigh, batteryFace("20", now, now).color)
        assertEquals("1.85 u", iobFace("1.85", now, now).text)
        assertTrue(iobFace("1.85", now.minusSeconds(12 * 60), now).old)
        assertFalse(iobFace("1.85", now.minusSeconds(9 * 60), now).old)
        assertTrue("fits the seven letters a short complication has", iobFace("19.95", now, now).text.length <= 7)
    }

    @Test
    fun whatTheWatchFaceGets() {
        val g = GlucoseNow(GlucoseReading.Value(130), at = now.minusSeconds(120), unit = GlucoseUnit.MMOL)
        val short = figureComplication(context, ComplicationType.SHORT_TEXT, glucoseFace(g, now), R.drawable.ic_face_glucose, null, alwaysAge = true) as ShortTextComplicationData
        assertEquals("7.2", short.text.getTextAt(context.resources, now).toString())
        // Two hours later, without a word from the app: the age on the face has gone on counting.
        assertEquals("2m", short.title!!.getTextAt(context.resources, now).toString())
        assertEquals("2h 2m", short.title!!.getTextAt(context.resources, now.plusSeconds(7200)).toString())

        val ranged = figureComplication(context, ComplicationType.RANGED_VALUE, glucoseFace(g, now), R.drawable.ic_face_glucose, null, alwaysAge = true) as RangedValueComplicationData
        assertEquals(7.2f, ranged.value, 0.05f)
        assertTrue(ranged.value in ranged.min..ranged.max)
        assertEquals(0xFF3DD6A8.toInt(), ranged.colorRamp!!.colors.first())

        // Two hours after the phone went away there is no number any more, only since when. Many faces leave out the age.
        for ((name, face) in listOf("glucose" to glucoseFace(g, now.plusSeconds(7200)), "insulin" to iobFace("1.85", now, now.plusSeconds(7200)))) {
            val later = figureComplication(context, ComplicationType.SHORT_TEXT, face, R.drawable.ic_face_glucose, null) as ShortTextComplicationData
            assertEquals(name, "--", later.text.getTextAt(context.resources, now).toString())
            assertTrue(name, later.title!!.getTextAt(context.resources, now.plusSeconds(7200)).toString().startsWith("2h"))
        }

        assertNull("age is only shown for old figures", (figureComplication(context, ComplicationType.SHORT_TEXT, iobFace("1.85", now, now), R.drawable.bolus_icon, null) as ShortTextComplicationData).title)
        assertNull(figureComplication(context, ComplicationType.LONG_TEXT, glucoseFace(g, now), R.drawable.ic_face_glucose, null))
    }
}
