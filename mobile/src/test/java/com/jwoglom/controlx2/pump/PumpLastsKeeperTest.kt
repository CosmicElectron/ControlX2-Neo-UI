package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.db.historylog.HistoryLogDao
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.presentation.screens.sections.components.home.learnHabits
import com.jwoglom.controlx2.pump.cards.PumpLasts
import com.jwoglom.controlx2.shared.forecast.BatteryNow
import com.jwoglom.controlx2.shared.forecast.ForecastLine
import com.jwoglom.controlx2.shared.forecast.ForecastWords
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.controlx2.shared.forecast.forecastBattery
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.controlx2.shared.forecast.readPumpRecords
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** How long insulin and battery last for the notification, from messages and a pretended history, on a pretended clock. */
class PumpLastsKeeperTest {
    private val zone = ZoneId.systemDefault()
    private var clock: Instant = LocalDateTime.of(2026, 12, 22, 16, 0).atZone(zone).toInstant()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)

    private val rows = CopyOnWriteArrayList<HistoryLogItem>()
    private val inner = HistoryLogDummyDao(rows)
    private val reads = AtomicInteger()
    private val dao = object : HistoryLogDao by inner {
        override fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long): Flow<List<HistoryLogItem>> {
            reads.incrementAndGet()
            return inner.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec)
        }
    }

    private var sid = 789
    private var connected = true
    private var watched = true
    private val calledBack = AtomicInteger()
    private val keeper = PumpLastsKeeper(scope, HistoryLogRepo(dao), { sid }, { connected }, { clock }, { watched }) { calledBack.incrementAndGet() }

    @After
    fun cleanUp() {
        keeper.stop()
        scope.cancel()
    }

    // --- Made-up people and what the pump says ---

    private fun item(log: HistoryLog, pump: Int) =
        HistoryLogItem(log.sequenceNum, pump, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.of(2026, 1, 1, 0, 0))

    /** Hourly records at [rate] u/h and 6 units at one in the afternoon, for five days, the battery falling about 8 % a day. */
    private fun fiveDays(rate: Float = 0.5f): List<HistoryLog> {
        val pumpNow = clockOf(clock, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH
        return (0..5 * 24).flatMap { h ->
            val time = pumpNow - h * 3600L
            val seq = 100_000L - h * 2
            val hour = Math.floorMod(time, 86_400L) / 3600
            val basal = DailyBasalHistoryLog(time, seq, hour * rate, rate, 0f, false, 40 + h / 3, 3900)
            val bolus = BolusDeliveryHistoryLog(
                time + 60, seq + 1, h, 0, setOf(BolusDeliveryHistoryLog.BolusType.FOOD1), BolusDeliveryHistoryLog.BolusSource.GUI, 0, 6000, 0, 0, 0,
                if (hour == 13L) 6000 else 0,
            )
            if (h == 0) listOf(basal) else listOf(basal, bolus)
        }
    }

    /** Made once, whatever the clock does after that. */
    private val usual by lazy { fiveDays() }

    private fun records(logs: List<HistoryLog> = usual, pump: Int = sid) {
        rows += logs.map { item(it, pump) }
    }

    private fun hears(units: Int? = 142, percent: Int? = 72, rate: Double = 0.5, charging: Boolean = false, stopped: Boolean = false, atLeast: Boolean = false) {
        units?.let { keeper.onMessage(InsulinStatusResponse(it, 0, 20)) }
        percent?.let { keeper.onMessage(CurrentBatteryV2Response(it, it, if (charging) 1 else 0, 0, 0, 0, 0)) }
        keeper.onMessage(CurrentBasalStatusResponse((rate * 1000).toLong(), (rate * 1000).toLong(), 0))
        keeper.onMessage(HomeScreenMirrorResponse(3, 255, 0, 0, 0, if (stopped) 4 else 0, 0, atLeast, true))
    }

    /** What the home page's own functions say for the same input. */
    private fun expected(
        logs: List<HistoryLog> = usual, units: Int? = 142, percent: Int? = 72, rate: Double = 0.5, charging: Boolean = false, stopped: Boolean = false, atLeast: Boolean = false,
    ): PumpLasts {
        val habits = learnHabits(readPumpRecords(logs), clock, zone)
        val words = ForecastWords(clock, zone)
        return PumpLasts(
            words.insulinGlance(forecastInsulin(InsulinNow(units, atLeast, clock, rate, stopped), habits.insulin, zone, clock)),
            words.batteryGlance(forecastBattery(BatteryNow(percent, charging, clock), habits.battery, clock)),
        )
    }

    private fun waitFor(what: () -> Boolean) {
        repeat(200) { if (!what()) Thread.sleep(25) }
        assertTrue("it did not happen in time", what())
    }

    /** Asks, and waits for whatever is worked out because of that. */
    private fun asked(): PumpLasts {
        repeat(3) {
            keeper.lasts()
            waitFor { keeper.isIdle }
        }
        return keeper.lasts()
    }

    /** Asks, and gives whatever work there is a moment to start. Nothing is to come of it. */
    private fun askedInVain(): PumpLasts {
        val before = calledBack.get()
        val answer = keeper.lasts()
        Thread.sleep(250)
        assertEquals("nothing was to be worked out", before, calledBack.get())
        return answer
    }

    // --- Tests ---

    @Test
    fun nothingIsSaidBeforeThereIsAHistory() {
        assertEquals(PumpLasts(), keeper.lasts())
        hears()
        assertEquals("at once, and not an answer to come", PumpLasts(), keeper.lasts())
        assertEquals("a history of nothing says nothing", PumpLasts(), asked())
        assertEquals("the pump's own levels are not a history", PumpLasts(), expected(logs = emptyList()))
    }

    @Test
    fun itSaysWhatTheHomePageSaysForTheSameInput() {
        records()
        hears()
        assertEquals("it never waits", PumpLasts(), keeper.lasts())
        waitFor { keeper.isIdle }
        val answer = asked()
        val home = expected()
        assertNotNull(home.insulin)
        assertNotNull(home.battery)
        assertEquals(home, answer)
        assertTrue(answer.toString(), answer.insulin!!.text.startsWith("~"))

        // The levels change: stopped, charging, "at least". Each is what the page's functions say.
        hears(stopped = true)
        assertEquals(expected(stopped = true), asked())
        assertEquals(null, keeper.lasts().insulin)
        hears(charging = true)
        assertEquals(expected(charging = true), asked())
        assertEquals(ForecastLine("charging"), keeper.lasts().battery)
        hears(units = 180, atLeast = true, percent = 40)
        val atLeast = asked()
        assertEquals(expected(units = 180, percent = 40, atLeast = true), atLeast)
        assertTrue(atLeast.toString(), atLeast.insulin!!.text.contains("+"))
        hears(units = 60, percent = 4)
        assertEquals(ForecastLine("charge now", com.jwoglom.controlx2.shared.forecast.Urgency.TONIGHT), asked().battery)
        assertEquals("the habits were learned once", 1, reads.get())
    }

    @Test
    fun anOldAnswerOfTheBatteryDoesNotSayWhetherItIsCharging() {
        records()
        hears(charging = true)
        assertEquals(ForecastLine("charging"), asked().battery)
        keeper.onMessage(CurrentBatteryV1Response(60, 60))
        assertEquals("that is not the same as no", ForecastLine("charging"), asked().battery)
        assertFalse("nothing to do with levels", keeper.onMessage(CurrentEGVGuiDataResponse(1, 130, 1, 0)))
    }

    @Test
    fun theHabitsAreLearnedOnceAndNotAgainWithinThreeHours() {
        records()
        hears()
        asked()
        assertEquals(1, reads.get())
        hears(units = 130)
        asked()
        clock = clock.plus(Duration.ofHours(2).plusMinutes(59))
        hears(units = 100)
        asked()
        assertEquals("the estimate is worked out again, the habits are not", 1, reads.get())
        clock = clock.plus(Duration.ofMinutes(2))
        hears(units = 99)
        asked()
        assertEquals("three hours have gone by", 2, reads.get())
    }

    @Test
    fun theEstimateIsWorkedOutAgainWhenALevelChangesAndOtherwiseEveryTenMinutes() {
        records()
        hears()
        asked()
        clock = clock.plus(Duration.ofMinutes(9))
        askedInVain()
        // The same level once more is nothing new.
        hears()
        askedInVain()
        clock = clock.plus(Duration.ofMinutes(1))
        asked()
        hears(rate = 0.7)
        asked()
        hears(rate = 0.7, stopped = true)
        asked()
        assertEquals(1, reads.get())
    }

    @Test
    fun theWordsAreOfTheMomentTheyAreAskedFor() {
        records()
        hears(units = 20)
        val first = asked().insulin!!
        // Seven hours on, nothing has been heard, and what lasts a day does not last that any more.
        clock = clock.plus(Duration.ofHours(7))
        val later = keeper.lasts().insulin!!
        assertNotEquals(first.text, later.text)
    }

    @Test
    fun nothingIsWorkedOutWhenNobodyAsks() {
        records()
        hears()
        clock = clock.plus(Duration.ofHours(1))
        hears(units = 120)
        clock = clock.plus(Duration.ofHours(5))
        hears(units = 90)
        Thread.sleep(300)
        assertEquals(0, reads.get())
        assertEquals(0, calledBack.get())
        // With the screen off nobody asks, even when the notification is built.
        watched = false
        assertEquals(PumpLasts(), askedInVain())
        assertEquals(0, reads.get())
        watched = true
        assertEquals(expected(units = 90), asked())
    }

    @Test
    fun nothingIsSaidAndNothingDoneWhileThePumpIsOutOfReach() {
        records()
        hears()
        connected = false
        assertEquals(PumpLasts(), askedInVain())
        assertEquals(0, reads.get())
        connected = true
        assertNotEquals(PumpLasts(), asked())
        connected = false
        assertEquals("the card says of when its numbers are", PumpLasts(), keeper.lasts())
        connected = true
        assertNotEquals("it is back at once", PumpLasts(), keeper.lasts())
    }

    @Test
    fun anotherPumpForgetsTheFirstOnesHabits() {
        val second = fiveDays(rate = 1.5f)
        records()
        records(second, pump = 790)
        hears()
        val first = asked()
        assertEquals(expected(), first)

        sid = 790
        assertEquals("the habits of the other pump are not this one's", PumpLasts(), keeper.lasts())
        val other = asked()
        assertEquals(expected(second), other)
        assertNotEquals(first, other)
        assertEquals(2, reads.get())

        // A pump that has no history yet is not told its neighbour's.
        sid = 791
        assertEquals(PumpLasts(), keeper.lasts())
        assertEquals(PumpLasts(), asked())
        sid = 789
        assertEquals(PumpLasts(), keeper.lasts())
        assertEquals(first, asked())
        assertEquals(4, reads.get())
    }

    @Test
    fun aHistoryThatArrivesLaterIsLearnedFromAsSoonAsItIsThere() {
        hears()
        assertEquals(PumpLasts(), asked())
        assertEquals(1, reads.get())
        records()
        clock = clock.plus(Duration.ofSeconds(61))
        assertEquals(expected(), asked())
        assertEquals(2, reads.get())
        // Now it is known, and three hours are three hours.
        clock = clock.plus(Duration.ofMinutes(20))
        hears(units = 120)
        asked()
        assertEquals(2, reads.get())
    }
}
