package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant

class DataGapsTest {
    private val start: Instant = Instant.ofEpochSecond(1_790_000_000)
    private var now = start
    private var gaps = DataGaps(::written) { now }
    private val near = GapWorld(isWatching = true, isConnected = false, bluetoothOn = true)
    private val linked = near.copy(isConnected = true)

    private fun at(minutes: Long, seconds: Long = 0) {
        now = start.plus(Duration.ofMinutes(minutes)).plusSeconds(seconds)
    }

    /** What the clock of a pump shows that is right. */
    private fun onPump(moment: Instant, hoursOff: Long = 0): Long =
        Dates.fromInstantToJan12008EpochSeconds((null as PumpTime?).shows(moment).plus(Duration.ofHours(hoursOff)))

    private fun clock(hoursOff: Long = 0) = gaps.onMessage(TimeSinceResetResponse(onPump(now, hoursOff), 1000))
    private fun reading(minutesAgo: Long = 0, hoursOff: Long = 0) = gaps.onMessage(CurrentEGVGuiDataResponse(onPump(now.minus(Duration.ofMinutes(minutesAgo)), hoursOff), 120, 1, 0))
    private fun session(id: Int) = gaps.onMessage(CGMStatusResponse(id, 0, 0, 0))
    private fun battery() = gaps.onMessage(CurrentBatteryV2Response(50, 50, 0, 0, 0, 0, 0))
    private val running = 2
    private val startingUp = 1

    /** The minute since [start], as this test writes a time. */
    private fun written(moment: Instant): String = "minute ${Duration.between(start, moment).toMinutes()}"

    private fun gapOf(move: GapMove) = (move as? GapMove.Show)?.gap

    @Test
    fun aGapThatEndsAtMinute29IsNeverSaid() {
        battery()
        at(29)
        assertEquals(GapMove.Keep, gaps.check(near))
        battery()
        at(30)
        assertEquals(GapMove.Keep, gaps.check(near))
        at(58)
        assertEquals(GapMove.Keep, gaps.check(near))
    }

    @Test
    fun aGapThatLastsIsSaidOnceAndGoesWithTheFirstAnswer() {
        battery()
        at(29, 59)
        assertEquals(GapMove.Keep, gaps.check(near))
        at(30)
        val gap = gapOf(gaps.check(near))!!
        assertEquals(Gap(GapKind.PUMP, "Pump out of reach", "Since minute 0. Keep the phone near it."), gap)
        for (minute in listOf(31L, 45L, 120L)) {
            at(minute)
            assertEquals("once is enough", GapMove.Keep, gaps.check(near))
        }
        battery()
        assertEquals(GapMove.Clear, gaps.check(near))
        assertEquals(GapMove.Keep, gaps.check(near))
        at(150)
        assertEquals("the next gap is a new one", GapKind.PUMP, gapOf(gaps.check(near))?.kind)
    }

    @Test
    fun withBluetoothOffItSaysSo() {
        at(30)
        assertEquals("Since minute 0. Bluetooth is off.", gapOf(gaps.check(near.copy(bluetoothOn = false)))?.text)
    }

    @Test
    fun theFirstThirtyMinutesOfAServiceAreNeverAGap() {
        // The pump was silent for hours before this service began: that is not known here.
        at(29, 59)
        assertEquals(GapMove.Keep, gaps.check(near))
        at(30)
        assertEquals(GapKind.PUMP, gapOf(gaps.check(near))?.kind)
    }

    @Test
    fun aRestartOfTheServiceBeginsAgain() {
        clock()
        session(running)
        reading()
        at(40)
        assertEquals(GapKind.PUMP, gapOf(gaps.check(near))?.kind)
        // The service is begun again at minute 40, and the pump says what it knows: a reading that is 40 minutes old.
        gaps = DataGaps(::written) { now }
        clock()
        session(running)
        gaps.onMessage(CurrentEGVGuiDataResponse(onPump(start), 120, 1, 0))
        assertEquals("nothing for 30 minutes after the start", GapMove.Keep, gaps.check(linked))
        at(69, 59)
        assertEquals(GapMove.Keep, gaps.check(linked))
        battery()
        at(70)
        assertEquals("the pump has just spoken, and is asked once more before it is said", GapMove.Ask, gaps.check(linked))
    }

    @Test
    fun withoutReadingsOnlyWhileTheSensorRunsAndThePumpIsThere() {
        clock()
        session(running)
        reading()
        // The pump goes on answering, the reading does not come.
        at(10); battery()
        at(20); battery()
        at(29, 59)
        assertEquals(GapMove.Keep, gaps.check(linked))
        at(30)
        assertEquals("asked first", GapMove.Ask, gaps.check(linked))
        at(30, 30)
        assertEquals(GapMove.Keep, gaps.check(linked))
        at(31)
        assertEquals(
            Gap(GapKind.READINGS, "No sensor readings", "Since minute 0."),
            gapOf(gaps.check(linked)),
        )
        at(45); battery()
        at(60)
        assertEquals("said once", GapMove.Keep, gaps.check(linked))
        reading()
        assertEquals("the next reading takes it away", GapMove.Clear, gaps.check(linked))
    }

    @Test
    fun theWordsKnowControlIq() {
        clock()
        session(running)
        reading()
        gaps.onMessage(ControlIQInfoV2Response(true, 70, 1, 40, 0, 0, 0, 0, 0, 0, 0, 0))
        at(30); battery(); gaps.check(linked)
        at(31)
        assertEquals("Since minute 0. Control-IQ cannot adjust.", gapOf(gaps.check(linked))?.text)
    }

    @Test
    fun aSensorThatIsStartingUpOrStoppedHasNoReadingsToMiss() {
        clock()
        session(startingUp)
        reading()
        at(10); battery(); at(20); battery()
        at(45); battery()
        assertEquals(GapMove.Keep, gaps.check(linked))
        session(0)
        assertEquals(GapMove.Keep, gaps.check(linked))
        session(running)
        assertEquals("a session that has just begun has only the old reading", GapMove.Keep, gaps.check(linked))
        at(60); battery(); session(running)
        at(74); battery()
        assertEquals(GapMove.Keep, gaps.check(linked))
        at(75)
        assertEquals("30 minutes without its first one are a gap, asked first", GapMove.Ask, gaps.check(linked))
    }

    @Test
    fun aPumpOutOfReachThatComesBackWithoutReadings() {
        clock()
        session(running)
        reading()
        at(30)
        gaps.check(near)
        at(50)
        clock(); session(running); reading(minutesAgo = 50)
        assertEquals("the pump's gap is over at once", GapMove.Clear, gaps.check(linked))
        assertEquals("and the sensor is asked", GapMove.Ask, gaps.check(linked))
        at(50, 1)
        at(51, 2)
        assertEquals(GapKind.READINGS, gapOf(gaps.check(linked))?.kind)
    }

    @Test
    fun neverBothAtOnceAndThePumpComesFirst() {
        clock()
        session(running)
        reading()
        at(10); battery(); at(20); battery()
        at(31)
        gaps.check(linked)
        at(32)
        assertEquals(GapKind.READINGS, gapOf(gaps.check(linked))?.kind)
        // The pump goes silent as well: after the 30 minutes since its last word, its gap takes the place of the other.
        at(50, 1)
        assertEquals("asked once before it is called silent", GapMove.Ask, gaps.check(linked))
        at(51, 2)
        assertEquals(GapKind.PUMP, gapOf(gaps.check(linked))?.kind)
        assertEquals(GapMove.Keep, gaps.check(linked))
    }

    @Test
    fun aSilentPumpWhoseLinkIsUpIsAskedOnceFirst() {
        at(30)
        assertEquals(GapMove.Ask, gaps.check(linked))
        at(30, 20)
        assertEquals("it has its minute", GapMove.Keep, gaps.check(linked))
        battery()
        assertEquals("it answered", GapMove.Keep, gaps.check(linked))
        at(60, 30)
        assertEquals(GapMove.Ask, gaps.check(linked))
        at(61, 31)
        assertEquals(GapKind.PUMP, gapOf(gaps.check(linked))?.kind)
    }

    @Test
    fun aPumpWhoseClockIsNotKnownGivesNoGap() {
        session(running)
        reading()
        at(50); battery(); at(80); battery()
        assertEquals(GapMove.Keep, gaps.check(linked))
    }

    @Test
    fun aReadingOfAnUnclearTimeIsNoGap() {
        clock()
        session(running)
        at(1)
        // Said to be taken two hours from now.
        gaps.onMessage(CurrentEGVGuiDataResponse(onPump(now.plus(Duration.ofHours(2))), 120, 1, 0))
        at(40); battery()
        assertEquals(GapMove.Keep, gaps.check(linked))
    }

    @Test
    fun noNoticeWhileTheLinkIsOffTheWatchHoldsThePumpOrBeforeThePairing() {
        // One switch in the world stands for all three: the app's link, the watch and a pump that was never paired.
        at(45)
        assertEquals(GapMove.Keep, gaps.check(near.copy(isWatching = false)))
        assertEquals("with it on, there is one", GapKind.PUMP, gapOf(gaps.check(near))?.kind)
    }

    @Test
    fun theSwitchTurnedOffInTheMiddleTakesTheNoticeBack() {
        at(31)
        assertEquals(GapKind.PUMP, gapOf(gaps.check(near))?.kind)
        assertEquals(GapMove.Clear, gaps.check(near.copy(isWatching = false)))
        assertEquals(GapMove.Keep, gaps.check(near.copy(isWatching = false)))
        assertEquals("on again, it is still a gap", GapKind.PUMP, gapOf(gaps.check(near))?.kind)
    }

    @Test
    fun theAlarmIsForTheMomentWhenSomethingIsDue() {
        assertEquals(start.plus(Duration.ofMinutes(30)), gaps.nextCheck())
        at(10); battery()
        assertEquals("30 minutes after the last word", start.plus(Duration.ofMinutes(40)), gaps.nextCheck())
        at(12); clock(); session(running); reading(minutesAgo = 5)
        assertEquals("the reading, which is the older", start.plus(Duration.ofMinutes(37)), gaps.nextCheck())
        at(38)
        assertEquals("the pump is left", start.plus(Duration.ofMinutes(42)), gaps.nextCheck())
        assertEquals(GapMove.Ask, gaps.check(linked))
        assertEquals("and the minute that the pump has to answer", start.plus(Duration.ofMinutes(39)), gaps.nextCheck())
        at(43)
        assertNull("nothing is left to wait for", gaps.nextCheck())
    }

    @Test
    fun theAlarmIsMovedAtMostOnceAMinuteExceptToAnEarlierTime() {
        var moment = start
        val set = mutableListOf<Instant>()
        var cancelled = 0
        val plan = AlarmPlan({ moment }, { set += it }, { cancelled++ })
        plan.plan(start.plus(Duration.ofMinutes(30)))
        moment = start.plusSeconds(10)
        plan.plan(start.plus(Duration.ofMinutes(31)))
        moment = start.plusSeconds(59)
        plan.plan(start.plus(Duration.ofMinutes(32)))
        assertEquals("later times wait for the minute to end", 1, set.size)
        moment = start.plusSeconds(61)
        plan.plan(start.plus(Duration.ofMinutes(33)))
        assertEquals(2, set.size)
        moment = start.plusSeconds(62)
        plan.plan(start.plus(Duration.ofMinutes(20)))
        assertEquals("an earlier time at once", 3, set.size)
        plan.plan(start.plus(Duration.ofMinutes(20)))
        assertEquals("the same again is nothing", 3, set.size)
        plan.plan(null)
        assertEquals(1, cancelled)
        plan.plan(null)
        assertEquals("taken back once", 1, cancelled)
        plan.plan(start.plus(Duration.ofMinutes(40)))
        assertEquals(4, set.size)
    }

    // --- A pump that goes on speaking, minute by minute --------------------------------------------------------------------------------

    /** The regular round of the service: the pump says its time, the last reading and the state of the session, and the rules look each minute. */
    private fun live(minutes: LongRange, off: Duration = Duration.ZERO, session: (Long) -> Int = { running }, reading: (Long) -> Long): List<String> {
        val said = mutableListOf<String>()
        for (m in minutes) {
            at(m)
            if (m % 5 == 0L) {
                gaps.onMessage(TimeSinceResetResponse(onPump(now) + off.seconds, 1000))
                gaps.onMessage(CurrentEGVGuiDataResponse(onPump(start.plus(Duration.ofMinutes(reading(m)))) + off.seconds, 120, 1, 0))
                session(session(m))
            }
            when (val move = gaps.check(linked)) {
                is GapMove.Show -> said += "$m: ${move.gap.title}. ${move.gap.text}"
                GapMove.Clear -> said += "$m: gone"
                else -> {}
            }
        }
        return said
    }

    /** The pump's clock is set by hand. Every other age in the app is right with such a clock, and so is this one. */
    @Test
    fun aClockThatIsOffHidesNoGap() {
        for (off in listOf(0L, 4, 6, 60, -60, 480)) {
            at(0)
            gaps = DataGaps(::written) { now }
            assertEquals("off by $off minutes", listOf("51: No sensor readings. Since minute 20."), live(0L..140L, Duration.ofMinutes(off)) { minOf(it, 20) })
        }
    }

    /** The old sensor ends at 30, the new one starts up until 100, and its first reading comes four minutes later. */
    @Test
    fun aNewSensorIsNotCalledSilentTheMinuteItBegins() {
        assertEquals(
            emptyList<String>(),
            live(0L..130L, session = { if (it in 30 until 100) startingUp else running }) { if (it < 30) it else if (it < 104) 29 else it },
        )
    }

    /** Whatever is said must stay true as long as it stands. */
    @Test
    fun aPumpThatComesBackAfterHoursNamesTheRealLastReading() {
        live(0L..20L) { it }
        at(50); gaps.check(near)
        at(200); clock(); reading(minutesAgo = 180); gaps.check(linked); gaps.check(linked)
        at(201, 1)
        assertEquals("Since minute 20.", gapOf(gaps.check(linked))?.text)
    }

    @Test
    fun theWordsFollowWhatIsTrueWithoutANewNotice() {
        at(31)
        assertEquals("Since minute 0. Bluetooth is off.", gapOf(gaps.check(near.copy(bluetoothOn = false)))?.text)
        at(36)
        val held = Gap(GapKind.PUMP, "Pump out of reach", "Since minute 0. t:connect may be holding it.")
        assertEquals("Bluetooth came on, and Tandem's own app is there", GapMove.Reword(held), gaps.check(near.copy(inTheWay = "t:connect")))
        assertEquals(GapMove.Keep, gaps.check(near.copy(inTheWay = "t:connect")))
        val on = Gap(GapKind.PUMP, "Pump out of reach", "Since minute 0. Keep the phone near it.")
        assertEquals(GapMove.Reword(on), gaps.check(near))
        assertEquals(GapMove.Keep, gaps.check(near))
        assertEquals("the link is up again: asked first", GapMove.Ask, gaps.check(linked))
        at(37, 1)
        assertEquals(GapMove.Reword(Gap(GapKind.PUMP, "The pump does not answer", "Since minute 0.")), gaps.check(linked))
    }
}
