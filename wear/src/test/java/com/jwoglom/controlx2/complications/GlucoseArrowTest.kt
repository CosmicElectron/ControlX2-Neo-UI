package com.jwoglom.controlx2.complications

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import com.jwoglom.controlx2.PhoneCommService
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.complications.internal.arrowIcon
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.isArrowOf
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.snapshots.pumpSeconds
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The arrow on the watch face says where glucose goes now. It must never be older than its reading, or that of another one. */
@RunWith(RobolectricTestRunner::class)
class GlucoseArrowTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = StatePrefs(context)
    private val now: Instant = Instant.ofEpochSecond(Instant.now().epochSecond)

    @Before
    fun clean() {
        for (file in listOf("WearX2", "glucose_trace")) context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun reading(at: Instant, mgdl: Int = 130, status: Int = 1) = CurrentEGVGuiDataResponse(pumpSeconds(at), mgdl, status, 0)

    /** @param icon the pump's number: 0 none, 1 double up, 2 up, 3 up right, 4 flat, 5 down right, 6 down, 7 double down */
    private fun arrow(icon: Int) = HomeScreenMirrorResponse(icon, 255, 0, 0, 0, 0, 0, false, true)
    private fun trend(at: Instant = now) = prefs.glucose().trendAt(at)
    private fun seconds(s: Long) = now.plusSeconds(s)

    // --- What the watch keeps -----------------------------------------------------------------------------------------------

    @Test
    fun theArrowIsKeptWithItsReading() {
        prefs.remember(reading(now.minusSeconds(5)), now)
        assertNull(trend())
        assertTrue("the face has to be drawn again", prefs.remember(arrow(3), seconds(1)))
        assertEquals(GlucoseTrend.RISING_SLOWLY, trend(seconds(1)))
        assertEquals("also after a new start", GlucoseTrend.RISING_SLOWLY, StatePrefs(context).glucose().trendAt(seconds(1)))
        assertFalse("the same once more changes nothing", prefs.remember(arrow(3), seconds(2)))
        assertTrue(prefs.remember(arrow(4), seconds(60)))
        assertEquals(GlucoseTrend.STEADY, trend(seconds(60)))
        assertTrue("the pump shows none any more", prefs.remember(arrow(0), seconds(90)))
        assertNull(trend(seconds(90)))
    }

    @Test
    fun itComesALittleBeforeItsReading() {
        prefs.remember(arrow(6), now)
        assertFalse(prefs.glucose().hasFigure)
        prefs.remember(reading(now.minusSeconds(5)), seconds(2))
        assertEquals(GlucoseTrend.FALLING, trend(seconds(2)))
        // clientcomm passes the same reading on once more, without anything else.
        prefs.remember(reading(now.minusSeconds(5)), seconds(40))
        assertEquals(GlucoseTrend.FALLING, trend(seconds(40)))
    }

    @Test
    fun theArrowOfTheReadingBeforeIsNotShownWithTheNext() {
        prefs.remember(reading(now), seconds(1))
        prefs.remember(arrow(1), seconds(2))
        prefs.remember(reading(seconds(300), 150), seconds(301))
        assertNull(trend(seconds(301)))
        prefs.remember(arrow(4), seconds(302))
        assertEquals(GlucoseTrend.STEADY, trend(seconds(302)))
        // The next reading is due. An arrow that comes now may already be about it.
        assertFalse(prefs.remember(arrow(7), seconds(601)))
        assertEquals(GlucoseTrend.STEADY, trend(seconds(601)))
        prefs.remember(reading(seconds(600), 120), seconds(602))
        assertEquals(GlucoseTrend.FALLING_FAST, trend(seconds(602)))
    }

    /** The next reading does not come, and the pump takes its arrow away. The watch must not go on saying that it falls. */
    @Test
    fun whenThePumpShowsNoArrowAnyMoreItGoesAtOnce() {
        prefs.remember(reading(now), now)
        prefs.remember(arrow(7), seconds(1))
        assertTrue("the face has to be drawn again", prefs.remember(arrow(0), seconds(400)))
        assertNull(trend(seconds(400)))
        assertFalse(prefs.remember(arrow(2), seconds(401)))
        assertNull("one that comes now may be about the next reading", trend(seconds(401)))
    }

    /** The face asks on a thread of its own, also in the middle of a new reading. */
    @Test
    fun theFaceNeverGetsTheNumberOfOneReadingWithTheArrowOfAnother() {
        prefs.remember(arrow(1), now)
        prefs.remember(reading(now, 100), now)
        val mixed = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val done = java.util.concurrent.atomic.AtomicBoolean()
        val face = kotlin.concurrent.thread {
            while (!done.get()) prefs.glucose().let { if (it.trend != (if (it.text == "100") GlucoseTrend.RISING_FAST else GlucoseTrend.FALLING_FAST)) mixed += "${it.text} ${it.trend}" }
        }
        for (i in 1L..150) {
            prefs.remember(arrow(if (i % 2 == 0L) 1 else 7), seconds(300 * i + 1))
            prefs.remember(reading(seconds(300 * i), if (i % 2 == 0L) 100 else 200), seconds(300 * i + 2))
        }
        done.set(true)
        face.join()
        assertEquals(emptyList<String>(), mixed.distinct())
    }

    @Test
    fun anArrowGoesWithItsReading() {
        prefs.remember(reading(now), now)
        prefs.remember(arrow(2), seconds(1))
        assertEquals(GlucoseTrend.RISING, trend(seconds(11 * 60)))
        assertNull(trend(seconds(11 * 60 + 1)))
        prefs.remember(reading(seconds(3600), 0, status = 4), seconds(3600))
        prefs.remember(arrow(2), seconds(3601))
        assertNull("no reading, no arrow", trend(seconds(3601)))
        prefs.remember(CurrentEGVGuiDataResponse(0, 130, 1, 0), seconds(3700))
        prefs.remember(arrow(2), seconds(3701))
        assertNull("nor for one of an unknown time", trend(seconds(3701)))
    }

    @Test
    fun belowTheScaleItIsStillKnownThatItFalls() {
        prefs.remember(reading(now, 0, status = 2), now)
        prefs.remember(arrow(7), now)
        assertEquals(GlucoseTrend.FALLING_FAST, trend())
    }

    @Test
    fun anotherPumpForgetsIt() {
        prefs.pumpIs("tslim X2 ***789")
        prefs.remember(reading(now), now)
        prefs.remember(arrow(2), now)
        assertTrue(prefs.pumpIs("tslim X2 ***123"))
        assertNull(prefs.glucose().trend)
        prefs.remember(reading(now, 99), seconds(3))
        assertNull("not from the other one's last words either", trend(seconds(3)))
    }

    @Test
    fun whichArrowIsOfWhichReading() {
        fun told(told: Long, readAt: Long = 0, heardAt: Long = 5) = isArrowOf(seconds(told), seconds(readAt), seconds(heardAt))
        assertTrue(told(5))
        assertTrue("a moment before", told(1))
        assertFalse("before the sensor took it", told(-1))
        assertFalse("long before it was heard", told(20, heardAt = 60))
        assertTrue(told(240))
        assertFalse("the next one is near", told(275))
        assertTrue("an old one that was only heard now", told(481, heardAt = 480))
        assertTrue("the pump's clock is ahead", told(3, readAt = 120, heardAt = 5))
        assertTrue(told(240, readAt = 500, heardAt = 5))
        assertFalse("and the next one is near all the same", told(305, readAt = 500, heardAt = 5))
        assertFalse(isArrowOf(now, null, now))
        assertFalse(isArrowOf(now, now, null))
    }

    // --- What the watch face gets -------------------------------------------------------------------------------------------

    private inline fun <reified T : SuspendingTimelineComplicationDataSourceService> ask(type: ComplicationType, at: Instant = now): Shown {
        val line = runBlocking { Robolectric.buildService(T::class.java).create().get().onComplicationRequest(ComplicationRequest(1, type, false)) }!!
        val data = line.timelineEntries.firstOrNull { it.validity.start <= at && at < it.validity.end }?.complicationData ?: line.defaultComplicationData
        return shown(data, at)
    }

    private data class Shown(val text: String, val title: String?, val image: Int, val ambient: Int?, val spoken: String, val value: Float?, val min: Float?, val max: Float?)

    private fun shown(data: ComplicationData, at: Instant): Shown {
        fun ComplicationText?.says() = this?.getTextAt(context.resources, at)?.toString()
        fun MonochromaticImage?.id() = this!!.image.resId
        return when (data) {
            is ShortTextComplicationData -> Shown(data.text.says()!!, data.title.says(), data.monochromaticImage.id(), data.monochromaticImage?.ambientImage?.resId, data.contentDescription.says()!!, null, null, null)
            is RangedValueComplicationData -> Shown(data.text.says()!!, data.title.says(), data.monochromaticImage.id(), data.monochromaticImage?.ambientImage?.resId, data.contentDescription.says()!!, data.value, data.min, data.max)
            else -> error("$data")
        }
    }

    private val both = listOf(ComplicationType.SHORT_TEXT, ComplicationType.RANGED_VALUE)

    @Test
    fun withArrowTheFaceGetsWhatGlucoDataHandlerGivesIt() {
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        prefs.remember(reading(now.minusSeconds(120), 184), now)
        for (type in both) ask<GlucoseArrowComplicationDataSourceService>(type).let {
            assertEquals("10.2", it.text)
            assertEquals("the drop while the arrow is not known", R.drawable.ic_face_glucose, it.image)
            assertNull("a title would take the place of the image", it.title)
        }
        prefs.remember(arrow(3), now)
        for (type in both) ask<GlucoseArrowComplicationDataSourceService>(type).let {
            assertEquals("10.2", it.text)
            assertEquals(R.drawable.ic_face_arrow_rising_slowly, it.image)
            assertEquals("also in the always-on display", R.drawable.ic_face_arrow_rising_slowly, it.ambient)
            assertNull(it.title)
            assertTrue(it.spoken, it.spoken.startsWith("Glucose 10.2 mmol/L, high, rising slowly, at "))
        }
        ask<GlucoseArrowComplicationDataSourceService>(ComplicationType.RANGED_VALUE).let {
            assertEquals(10.2f, it.value!!, 0.05f)
            assertEquals(2.2f, it.min!!, 0.05f)
            assertEquals(16.65f, it.max!!, 0.05f)
        }
        prefs.updateGlucoseUnit(GlucoseUnit.MGDL)
        ask<GlucoseArrowComplicationDataSourceService>(ComplicationType.RANGED_VALUE).let {
            assertEquals("184", it.text)
            assertEquals(listOf(184f, 40f, 300f), listOf(it.value, it.min, it.max))
            assertTrue(it.spoken, it.spoken.startsWith("Glucose 184 mg/dL, high, rising slowly, at "))
        }
    }

    /** There is no age next to it, so nothing would tell that the number is old. */
    @Test
    fun withArrowTheNumberGoesAsSoonAsItIsOldAndWithoutAWordFromTheApp() {
        prefs.remember(reading(now.minusSeconds(120)), now)
        prefs.remember(arrow(3), now)
        val stale = prefs.glucose().at!!.plus(ReadingAge.STALE_AFTER)
        for (type in both) {
            assertEquals("130", ask<GlucoseArrowComplicationDataSourceService>(type, stale.minusSeconds(1)).text)
            for (later in listOf(Duration.ZERO, Duration.ofMinutes(2), Duration.ofHours(1), Duration.ofDays(3))) ask<GlucoseArrowComplicationDataSourceService>(type, stale.plus(later)).let {
                assertEquals("$later", "--", it.text)
                assertEquals(R.drawable.ic_face_old, it.image)
                assertNull(it.title)
                assertEquals("an empty bar", it.min, it.value)
                assertTrue(it.spoken, it.spoken.startsWith("Glucose, nothing new since "))
            }
        }
    }

    @Test
    fun withArrowAnOldOrMissingReadingIsNoNumber() {
        for (type in both) assertEquals("--" to null, ask<GlucoseArrowComplicationDataSourceService>(type).run { text to title })
        for (minutes in listOf(12L, 300L)) {
            prefs.remember(reading(now.minusSeconds(minutes * 60)), now)
            prefs.remember(arrow(3), now)
            for (type in both) ask<GlucoseArrowComplicationDataSourceService>(type).let {
                assertEquals("$minutes min", "--", it.text)
                assertEquals(R.drawable.ic_face_old, it.image)
            }
        }
    }

    @Test
    fun withAgeTheArrowTakesThePlaceOfTheDropAndTheAgeStays() {
        prefs.remember(reading(now.minusSeconds(120)), now)
        for (type in both) assertEquals(R.drawable.ic_face_glucose to "2m", ask<CGMReadingComplicationDataSourceService>(type).run { image to title })
        prefs.remember(arrow(5), now)
        for (type in both) assertEquals(R.drawable.ic_face_arrow_falling_slowly to "2m", ask<CGMReadingComplicationDataSourceService>(type).run { image to title })
        val old = ask<CGMReadingComplicationDataSourceService>(ComplicationType.RANGED_VALUE, now.plusSeconds(20 * 60))
        assertEquals(listOf("130", "22m", R.drawable.ic_face_old), listOf(old.text, old.title, old.image))
        assertFalse(old.spoken, "falling" in old.spoken)
        val gone = ask<CGMReadingComplicationDataSourceService>(ComplicationType.SHORT_TEXT, now.plusSeconds(3600))
        assertEquals(listOf("--", "1h 2m"), listOf(gone.text, gone.title))
    }

    @Test
    fun everyDirectionHasItsArrow() {
        assertEquals("seven pictures", 7, GlucoseTrend.entries.map(::arrowIcon).toSet().size)
        for ((icon, trend) in GlucoseTrend.entries.withIndex()) {
            clean()
            prefs.remember(reading(now), now)
            prefs.remember(arrow(icon + 1), now)
            assertEquals(trend, trend())
            val spoken = glucoseFace(prefs.glucose(), now, ZoneOffset.UTC).spoken
            assertTrue(spoken, ", ${trend.label}, at " in spoken)
        }
    }

    @Test
    fun aFaceWithoutATimeHasNoArrow() {
        val g = GlucoseNow(GlucoseReading.Value(130), GlucoseTrend.RISING, at = null)
        assertNull(glucoseFace(g, now).trend)
        assertNull(glucoseFace(g.copy(at = now.plusSeconds(3600)), now).trend)
    }

    @Test
    fun thePreviewIsRecognised() {
        val preview = Robolectric.buildService(GlucoseArrowComplicationDataSourceService::class.java).create().get().getPreviewData(ComplicationType.RANGED_VALUE)!!
        assertEquals(listOf("130", R.drawable.ic_face_arrow_rising_slowly), shown(preview, Instant.now()).run { listOf(text, image) })
    }

    // --- When it is drawn again ---------------------------------------------------------------------------------------------

    private var counted = 0

    /** Which figures the watch face was asked to draw again since the last look. */
    private fun asked(): List<String> {
        val all = shadowOf(context as Application).broadcastIntents.filter { it.action == "android.support.wearable.complications.ACTION_REQUEST_UPDATE_ALL" }
        @Suppress("DEPRECATION")
        return all.drop(counted).map { i: Intent -> i.getParcelableExtra<ComponentName>("android.support.wearable.complications.EXTRA_PROVIDER_COMPONENT")!!.shortClassName.substringAfterLast('.') }
            .also { counted = all.size }
    }

    private val glucose = listOf("CGMReadingComplicationDataSourceService", "GlucoseArrowComplicationDataSourceService")

    /** The way of the phone with the app closed: the reading on the way for services, everything on the way of all. */
    @Test
    fun aReadingAndItsArrowAreDrawnOnceAndTheSameReadingNotAgain() {
        val service = Robolectric.buildService(PhoneCommService::class.java).create().get()
        fun hears(message: Message) {
            val bytes = PumpMessageSerializer.toBytes(message)
            service.onMessage(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, bytes)
            if (message is CurrentEGVGuiDataResponse) service.onMessage(MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE, bytes)
            // clientcomm reads it on another thread
            repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        }
        fun wait(d: Duration) = shadowOf(Looper.getMainLooper()).idleFor(d)
        val at = now.minusSeconds(30)

        hears(reading(at))
        assertEquals("it waits for the arrow", emptyList<String>(), asked())
        hears(arrow(3))
        assertEquals(glucose, asked())
        wait(Duration.ofSeconds(5))
        hears(reading(at))
        hears(arrow(3))
        assertEquals("nothing new", emptyList<String>(), asked())
        hears(arrow(4))
        assertEquals("only the arrow is new", glucose, asked())

        // Five minutes later. The clock of this test does not move, so the arrow does.
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().putString("StatePrefs_arrow", "▶;;${now.minusSeconds(300).toEpochMilli()}").commit()
        hears(reading(now.minusSeconds(1), 140))
        assertEquals(emptyList<String>(), asked())
        wait(Duration.ofSeconds(3))
        assertEquals("the arrow got lost, the reading does not wait for it", glucose, asked())

        service.onMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        service.onMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***123".toByteArray())
        assertTrue("another pump: its figures go from the face", asked().containsAll(glucose + "PumpBatteryComplicationDataSourceService"))
        assertFalse(prefs.glucose().hasFigure)
    }

    @Test
    fun theSameLookIsAskedForAgainOnlyAfterAWhile() {
        prefs.remember(reading(now), now)
        assertTrue(prefs.isNewOnTheFace(now))
        assertFalse(prefs.isNewOnTheFace(seconds(30)))
        assertTrue("in case Android has lost it", prefs.isNewOnTheFace(seconds(300)))
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        assertTrue("another unit", prefs.isNewOnTheFace(seconds(301)))
        assertTrue("the watch's clock was set back", prefs.isNewOnTheFace(now.minusSeconds(3600)))
    }
}
