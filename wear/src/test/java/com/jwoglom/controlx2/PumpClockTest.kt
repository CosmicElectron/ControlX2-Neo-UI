package com.jwoglom.controlx2

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.presentation.ui.chart.GlucoseTrace
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ApiVersionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.xmlpull.v1.XmlPullParser
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * What the watch keeps while its app is closed, from a pump whose clock is not right. The watch face and the waiting screen
 * live on it.
 */
@RunWith(RobolectricTestRunner::class)
class PumpClockTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val kept get() = StatePrefs(context)
    private val now: Instant = Instant.ofEpochSecond(Instant.now().epochSecond)
    private val zoneBefore = TimeZone.getDefault()

    @Before
    fun clean() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
        for (file in listOf("WearX2", "glucose_trace")) context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
        PumpState.setPumpAPIVersion(null)
    }

    @After
    fun zone() {
        TimeZone.setDefault(zoneBefore)
        PumpState.setPumpAPIVersion(null)
    }

    /** What a pump writes down for this moment when its clock is this much ahead. */
    private fun shows(at: Instant, ahead: Duration): Long =
        LocalDateTime.ofInstant(at.plus(ahead), ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun reading(at: Instant, ahead: Duration) = CurrentEGVGuiDataResponse(shows(at, ahead), 130, 1, 0)
    private fun clock(at: Instant, ahead: Duration) = TimeSinceResetResponse(shows(at, ahead), 1000)
    private fun iob() = ControlIQIOBResponse(1850, 0, 1850, 1850, 0)

    @Test
    fun aReadingOfFortyMinutesAgoIsNotNewBecauseThePumpIsAhead() {
        val ahead = Duration.ofMinutes(38)
        val taken = now.minusSeconds(40 * 60)
        assertFalse(kept.remember(reading(taken, ahead), now))
        assertTrue("the face has to be drawn again", kept.remember(clock(now, ahead), now))
        assertEquals(taken, kept.glucose().at)
        assertEquals("the chart has it there too", listOf(taken.epochSecond), GlucoseTrace.load(context, now).map { it.timestamp })
        assertFalse("the same clock once more changes nothing", kept.remember(clock(now.plusSeconds(60), ahead), now.plusSeconds(60)))
    }

    @Test
    fun aLiveReadingIsNotOldBecauseThePumpIsBehind() {
        val behind = Duration.ofHours(-3)
        // Each call reads what is written down, so this is also what a new start of the process knows.
        kept.remember(clock(now.minusSeconds(3600), behind), now.minusSeconds(3600))
        kept.remember(reading(now.minusSeconds(60), behind), now)
        assertEquals(now.minusSeconds(60), kept.glucose().at)
        // clientcomm passes on the same reading once more, with the pump's bare time.
        kept.updateCgmReading("130", Dates.fromJan12008EpochSecondsToDate(shows(now.minusSeconds(60), behind)))
        assertEquals(now.minusSeconds(60), kept.glucose().at)
    }

    @Test
    fun whatTheChartHeardBeforeMovesWithTheFirstWordAboutTheClock() {
        val behind = Duration.ofMinutes(-90)
        for (minutes in listOf(15L, 10L, 5L)) kept.remember(reading(now.minusSeconds(minutes * 60), behind), now.minusSeconds(minutes * 60))
        kept.remember(clock(now, behind), now)
        val places = listOf(15L, 10L, 5L).map { now.epochSecond - it * 60 }
        assertEquals(places, GlucoseTrace.load(context, now).map { it.timestamp })
        // Somebody puts the clock right. What was heard before keeps its place.
        kept.remember(clock(now.plusSeconds(300), Duration.ZERO), now.plusSeconds(300))
        assertEquals(now.minusSeconds(300), kept.glucose().at)
        assertEquals(places, GlucoseTrace.load(context, now).map { it.timestamp })
    }

    /** New York on 1 November 2026: the clock goes from 01:59 back to 01:00, at 06:00 UTC. */
    @Test
    fun inTheHourThatComesTwiceNothingIsNewerThanItIs() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val silent = Instant.parse("2026-11-01T05:30:00Z")
        kept.remember(reading(silent, Duration.ZERO), silent.plusSeconds(120))
        val anHourOn = silent.plusSeconds(3720)
        kept.remember(reading(silent, Duration.ZERO), anHourOn)
        assertEquals("the sensor's last word stays where it was", silent, kept.glucose().at)
        assertFalse(kept.glucose().isOfNow(anHourOn))

        // Heard in the second pass, and before the pump has said its time: it may look old, but never the other way round.
        clean()
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val taken = anHourOn.minusSeconds(60)
        kept.remember(reading(taken, Duration.ZERO), anHourOn)
        assertFalse(kept.glucose().isOfNow(anHourOn))
        kept.remember(clock(anHourOn, Duration.ZERO), anHourOn)
        assertEquals(taken, kept.glucose().at)
        assertTrue(kept.glucose().isOfNow(anHourOn))
        assertEquals("in the chart too", listOf(taken.epochSecond), GlucoseTrace.load(context, anHourOn).map { it.timestamp })
    }

    @Test
    fun aReadingWithoutATimeHasNone() {
        kept.updateGlucoseUnit(GlucoseUnit.MMOL)
        kept.remember(CurrentEGVGuiDataResponse(0, 130, 1, 0), now)
        assertEquals("7.2", kept.glucose().text)
        assertNull("it used to be from 2008", kept.glucose().at)
        kept.updateCgmReading("130", Dates.fromJan12008EpochSecondsToDate(0))
        assertNull(kept.glucose().at)
        kept.remember(clock(now, Duration.ZERO), now)
        assertNull(kept.glucose().at)
    }

    @Test
    fun anotherPumpStartsFromNothing() {
        assertFalse(kept.pumpIs("tslim X2 ***789"))
        kept.remember(clock(now, Duration.ofHours(2)), now)
        kept.remember(reading(now, Duration.ofHours(2)), now)
        kept.remember(iob(), now)
        assertFalse("the same one", kept.pumpIs("tslim X2 ***789"))
        assertNotNull(kept.pumpIOB)
        assertTrue(kept.pumpIs("tslim X2 ***123"))
        assertNull(kept.pumpIOB)
        assertNull(kept.pumpTime)
        assertFalse(kept.glucose().hasFigure)
        assertTrue(GlucoseTrace.load(context, now).isEmpty())
    }

    // --- The service that listens while the app is closed --------------------------------------------------------------------

    private fun service(): PhoneCommService = Robolectric.buildService(PhoneCommService::class.java).create().get()
    private fun PhoneCommService.hears(message: Message, path: String = MessagePaths.FROM_PUMP_RECEIVE_MESSAGE) = onMessage(path, PumpMessageSerializer.toBytes(message))

    @Test
    fun theServiceLearnsTheClockAndTheVersionToo() {
        val service = service()
        val ahead = Duration.ofMinutes(38)
        val taken = now.minusSeconds(20 * 60)
        service.hears(reading(taken, ahead), MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE)
        service.hears(clock(Instant.now(), ahead))
        assertTrue(Duration.between(taken, kept.glucose().at).abs() < Duration.ofSeconds(5))
        assertEquals("the chart fills while the app is closed", 1, GlucoseTrace.load(context).size)

        service.hears(ApiVersionResponse(3, 5))
        assertEquals(ApiVersion(3, 5), kept.pumpApi)
        assertEquals(ApiVersion(3, 5), PumpState.getPumpAPIVersion())
    }

    /** The app on the watch was installed after the unit was chosen on the phone and after the pump had connected. */
    @Test
    fun theServiceAsksForTheUnitItWasNeverTold() {
        val service = service()
        val asked = mutableListOf<String>()
        val bus = service.messageBus
        service.messageBus = object : MessageBus by bus {
            override fun sendMessage(path: String, data: ByteArray, sender: MessageBusSender) { asked += path }
        }
        service.hears(ApiVersionResponse(3, 5))
        service.hears(ApiVersionResponse(3, 5))
        assertEquals("once, because an older phone app does not answer", listOf(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED), asked)

        service.onMessage(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, "MMOL".toByteArray())
        assertEquals(GlucoseUnit.MMOL, kept.knownGlucoseUnit)
        val later = service()
        later.messageBus = service.messageBus
        later.hears(ApiVersionResponse(3, 5))
        assertEquals("it is known now", 1, asked.size)
    }

    @Test
    fun onlyTheThreeAreReadFromTheStreamOfEverything() {
        assertTrue(isKeptFromTheStream(PumpMessageSerializer.toBytes(clock(now, Duration.ZERO))))
        assertTrue(isKeptFromTheStream(PumpMessageSerializer.toBytes(ApiVersionResponse(2, 5))))
        assertTrue(isKeptFromTheStream(PumpMessageSerializer.toBytes(HomeScreenMirrorResponse(3, 255, 0, 0, 0, 0, 0, false, true))))
        assertFalse(isKeptFromTheStream(PumpMessageSerializer.toBytes(CurrentBatteryV1Response(72, 72))))
        assertFalse(isKeptFromTheStream("not even json".toByteArray()))
    }

    @Test
    fun theNotificationNamesTheTimeAndNoticesAPumpThatIsAway() {
        val service = service()
        fun shown() = shadowOf(shadowOf(service).lastForegroundNotification)
        assertEquals("ControlX2 is running", shown().contentTitle.toString())
        service.onMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        assertEquals("Pump connected", shown().contentTitle.toString())
        assertTrue(shown().contentText.toString().startsWith("Last heard "))
        service.onMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_connected".toByteArray())
        assertEquals("Pump not connected", shown().contentTitle.toString())
    }

    // --- After a restart of the watch ---------------------------------------------------------------------------------------------

    private fun startedAfter(action: String): String? {
        StartReceiver().onReceive(context, Intent(action))
        return shadowOf(context as Application).nextStartedService?.component?.className
    }

    @Test
    fun afterARestartTheWatchListensToThePhoneAgain() {
        assertNull("a watch that never heard a pump is left alone", startedAfter(Intent.ACTION_BOOT_COMPLETED))
        kept.remember(iob(), now)
        assertEquals(PhoneCommService::class.java.name, startedAfter(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(PhoneCommService::class.java.name, startedAfter(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertNull(startedAfter(Intent.ACTION_TIME_CHANGED))
        kept.setDeviceRole(DeviceRole.PUMP_HOST)
        assertNull("a link to the pump is only started by the user", startedAfter(Intent.ACTION_BOOT_COMPLETED))
    }

    // --- A watch that holds the link itself ------------------------------------------------------------------------------------------

    @Test
    fun theWatchesOwnServiceAsksForWhatThePhonesDoes() {
        assertEquals(
            listOf(
                "CurrentBatteryV2Request", "ControlIQIOBRequest", "InsulinStatusRequest", "HistoryLogStatusRequest",
                "CurrentBasalStatusRequest", "TimeSinceResetRequest", "LastBolusStatusV2Request",
                "CurrentEGVGuiDataRequest", "HomeScreenMirrorRequest",
            ),
            everyFiveMinutes(ApiVersion(2, 5)).map { it.javaClass.simpleName },
        )
    }

    @Test
    fun nothingOfTheWatchGoesIntoABackup() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val leftOut = mutableMapOf<String, MutableSet<String>>()
        val rules = context.resources.getXml(R.xml.data_extraction_rules)
        var way = ""
        while (rules.next() != XmlPullParser.END_DOCUMENT) {
            if (rules.eventType != XmlPullParser.START_TAG) continue
            if (rules.name == "exclude") leftOut.getOrPut(way) { mutableSetOf() } += rules.getAttributeValue(null, "domain") else way = rules.name
        }
        for (each in listOf("cloud-backup", "device-transfer")) {
            assertTrue(each, leftOut.getValue(each).containsAll(listOf("root", "file", "database", "sharedpref")))
        }
    }
}
