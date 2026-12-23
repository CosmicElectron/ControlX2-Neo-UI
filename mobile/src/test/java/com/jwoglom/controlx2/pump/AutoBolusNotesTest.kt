package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant

class AutoBolusNotesTest {
    private var now: Instant = Instant.ofEpochSecond(1_790_000_000)
    private var on = true
    private var lastTold: String? = null
    private var sid = 7
    private val told = object : ToldBoluses {
        override fun last() = lastTold
        override fun remember(key: String) { lastTold = key }
    }
    private var notes = AutoBolusNotes(told, { on }, { sid }, { now })

    private fun onPump(moment: Instant, hoursOff: Long = 0): Long =
        Dates.fromInstantToJan12008EpochSeconds((null as PumpTime?).shows(moment).plus(Duration.ofHours(hoursOff)))

    private fun clock(hoursOff: Long = 0) = notes.onMessage(TimeSinceResetResponse(onPump(now, hoursOff), 1000))

    private fun last(
        units: Long = 620, minutesAgo: Long = 4, id: Int = 301, source: BolusSource = BolusSource.CONTROL_IQ_AUTO_BOLUS,
        status: BolusStatus = BolusStatus.COMPLETE, hoursOff: Long = 0,
    ) = LastBolusStatusV2Response(1, id, onPump(now.minus(Duration.ofMinutes(minutesAgo)), hoursOff), units, status.id(), source.id(), 2, 0, units)

    @Test
    fun anAutomaticCorrectionIsToldWithItsUnitsAndItsTime() {
        clock()
        val bolus = notes.onMessage(last())!!
        assertEquals("Control-IQ gave 0.62 u", bolus.title)
        assertEquals(0.62, bolus.units, 0.0001)
        assertEquals(now.minus(Duration.ofMinutes(4)), bolus.at)
    }

    @Test
    fun theSameBolusToldTwiceByThePumpIsToldOnce() {
        clock()
        assertEquals("Control-IQ gave 0.62 u", notes.onMessage(last())?.title)
        now = now.plus(Duration.ofMinutes(5))
        assertNull(notes.onMessage(last(minutesAgo = 9)))
        assertNull(notes.onMessage(last(minutesAgo = 9)))
    }

    @Test
    fun aRestartOfTheAppDoesNotTellItAgain() {
        clock()
        notes.onMessage(last())
        notes = AutoBolusNotes(told, { on }, { sid }, { now })
        now = now.plus(Duration.ofMinutes(5))
        clock()
        assertNull(notes.onMessage(last(minutesAgo = 9)))
    }

    @Test
    fun theNextOneIsAnotherAndTakesThePlaceOfTheLast() {
        clock()
        notes.onMessage(last())
        now = now.plus(Duration.ofMinutes(5))
        val next = notes.onMessage(last(units = 450, minutesAgo = 1, id = 302))!!
        assertEquals("Control-IQ gave 0.45 u", next.title)
        now = now.plus(Duration.ofMinutes(5))
        assertNull("the earlier one is not told again", notes.onMessage(last(units = 450, minutesAgo = 6, id = 302)))
    }

    @Test
    fun anotherPumpHasBolusNumbersOfItsOwn() {
        clock()
        notes.onMessage(last())
        sid = 8
        assertEquals("Control-IQ gave 0.62 u", notes.onMessage(last())?.title)
    }

    @Test
    fun nothingOlderThanFifteenMinutes() {
        clock()
        assertNull(notes.onMessage(last(minutesAgo = 16)))
        assertNull("and it is not marked as told", lastTold)
        assertEquals("Control-IQ gave 0.62 u", notes.onMessage(last(minutesAgo = 15))?.title)
    }

    @Test
    fun onlyWhatControlIqGaveAndWhatIsComplete() {
        clock()
        assertNull(notes.onMessage(last(source = BolusSource.GUI)))
        assertNull(notes.onMessage(last(source = BolusSource.QUICK_BOLUS)))
        assertNull(notes.onMessage(last(source = BolusSource.BLUETOOTH_REMOTE_BOLUS)))
        assertNull(notes.onMessage(last(status = BolusStatus.STOPPED_ALARM)))
        assertNull(notes.onMessage(last(status = BolusStatus.TERMINATED_PLGS)))
        assertNull(notes.onMessage(last(units = 0)))
        assertNull(notes.onMessage(CurrentBatteryV2Response(50, 50, 0, 0, 0, 0, 0)))
    }

    @Test
    fun withTheSwitchOffNothingIsToldOrUsedUp() {
        clock()
        on = false
        assertNull(notes.onMessage(last()))
        assertNull(lastTold)
        on = true
        assertEquals("Control-IQ gave 0.62 u", notes.onMessage(last())?.title)
    }

    @Test
    fun withoutTheClockOfThePumpTheAgeIsNotKnown() {
        assertNull(notes.onMessage(last()))
        assertNull(lastTold)
        clock()
        assertEquals("Control-IQ gave 0.62 u", notes.onMessage(last())?.title)
    }

    @Test
    fun aPumpWhoseClockIsOffIsReadRight() {
        clock(hoursOff = 3)
        val bolus = notes.onMessage(last(minutesAgo = 6, hoursOff = 3))!!
        assertEquals(now.minus(Duration.ofMinutes(6)), bolus.at)
        assertNull("a bolus of three hours ago is old, whatever the clock says", notes.onMessage(last(minutesAgo = 180, id = 400, hoursOff = 3)))
    }
}
