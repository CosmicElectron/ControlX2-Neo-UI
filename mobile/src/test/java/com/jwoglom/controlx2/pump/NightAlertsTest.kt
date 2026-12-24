package com.jwoglom.controlx2.pump

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.BasalStatusIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Whole nights, see [PretendedNight]. */
class NightAlertsTest {
    private fun PretendedNight.at(time: String): Instant = nextTimeItIs(LocalTime.parse(time), now, zone)

    /** From [from] at the start, so many percent an hour. */
    private fun PretendedNight.falls(from: Int, anHour: Double) {
        val begin = now
        percent = { (from - Duration.between(begin, it).toMinutes() / 60.0 * anHour).toInt().coerceAtLeast(0) }
    }

    // --- An ordinary night ------------------------------------------------------------------------------------------------------

    @Test
    fun aGoodNightIsQuietAndWakesThePhoneOnceInTheEvening() {
        val night = PretendedNight().until("21:29")
        assertEquals("before bedtime nothing", 0, night.wakeUps)
        night.until("21:35")
        val evening = night.wakeUps
        night.until("08:00")
        assertEquals(emptyList<String>(), night.told)
        assertTrue("$evening", evening in 1..4)
        assertEquals("and through the night none, while insulin runs and the pump is there", evening, night.wakeUps)
    }

    // --- The battery ------------------------------------------------------------------------------------------------------------

    @Test
    fun theBatteryRunsFlatAtTwoAndNobodyIsWokenBeforeOrLater() {
        val night = PretendedNight()
        night.falls(from = 22, anHour = 3.6)
        night.offAt = night.at("02:00")
        night.leaveBedtimeAlone()
        night.until("02:09")
        assertEquals(emptyList<String>(), night.alarms)
        night.until("02:11")
        assertEquals(1, night.alarms.size)
        assertTrue(night.alarms.single(), night.alarms.single().startsWith("02:10 ALARM The pump may be off. Battery was "))
        assertTrue(night.ringing!!.text, night.ringing!!.text.endsWith("% at 01:5" + night.ringing!!.text.substringAfter("01:5").first() + ". Charge it now."))
        // Nobody hears it. It rings again and again, and "Data has stopped" has nothing to add.
        night.until("02:45")
        assertEquals(listOf("02:10-02:20", "02:25-02:35", "02:40-"), night.rang)
        assertEquals(3, night.alarms.size)
        assertNull(night.dataStopped)
        night.ok()
        assertEquals("02:40-02:45", night.rang.last())
        night.until("06:59")
        assertEquals("up is up", 3, night.alarms.size)
        assertNull("and the notice of the day says nothing about it either", night.dataStopped)
    }

    private fun PretendedNight.leaveBedtimeAlone() {
        until("21:40")
        leaveIt()
    }

    @Test
    fun withContactBackTheAlarmIsGoneByItself() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 7 }
        night.does {}
        night.does { isInReach = false }.until("23:11")
        assertNotNull(night.ringing)
        night.does { isInReach = true }
        assertNull(night.ringing)
        assertEquals("alarm over", night.told.last().substringAfter(' '))
        night.does { isInReach = false }.until("23:22")
        assertEquals("a new gap is a new one", 2, night.alarms.size)
    }

    @Test
    fun thePhoneTakenOutOfTheRoomWithAGoodBatteryIsNoAlarm() {
        val night = PretendedNight(start = "22:30")
        night.percent = { 60 }
        night.ends = { NightEnds(battery = night.at("22:00").plus(Duration.ofDays(4))) }
        night.does {}.until("23:00")
        night.does { isInReach = false }.until("07:00")
        assertEquals(emptyList<String>(), night.alarms)
        assertEquals("only the notice that data has stopped", 1, night.told.size)
        assertTrue(night.told.single(), night.told.single().contains("data: Pump out of reach"))
    }

    @Test
    fun withEightPercentItIsOne() {
        val night = PretendedNight(start = "22:30")
        night.percent = { 8 }
        night.does {}.until("23:00")
        night.does { isInReach = false }.until("07:00")
        assertEquals("23:10 ALARM The pump may be off. Battery was 8 % at 22:56. Charge it now.", night.told.first())
        assertTrue("never both: ${night.told}", night.told.none { "data" in it })
    }

    @Test
    fun onTheChargerThePumpHasNotSwitchedItselfOff() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 8 }
        night.charging = true
        night.does {}
        night.does { isInReach = false }.until("07:00")
        assertEquals(emptyList<String>(), night.alarms)
    }

    @Test
    fun aBatteryThatHasRunOutByTheEstimateIsTakenToBeEmpty() {
        val night = PretendedNight(start = "22:30")
        night.percent = { 24 }
        night.does {}
        night.ends = { NightEnds(battery = night.at("03:20")) }
        night.does { isInReach = false }.until("03:19")
        assertEquals("until then it is only out of reach", listOf("23:00 data: Pump out of reach"), night.told)
        night.until("03:22")
        assertEquals("03:20 ALARM The pump may be off. Battery was 24 % at 22:30. Charge it now.", night.alarms.single())
        assertNull("the alarm takes the place of the notice", night.dataStopped)
    }

    @Test
    fun aBatteryAlarmOfThePumpCountsWhateverTheFigureSays() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 34 }
        night.alarm = AlarmResponseType.BATTERY_SHUTDOWN_ALARM
        night.does {}
        night.does { isInReach = false }.until("23:12")
        assertEquals(1, night.alarms.size)
    }

    @Test
    fun contactLostInTheAfternoonIsToldWhenTheNightBegins() {
        val night = PretendedNight(start = "17:00")
        night.percent = { 9 }
        night.does {}
        night.does { isInReach = false }.until("21:59")
        assertEquals(listOf("17:30 data: Pump out of reach"), night.told)
        night.until("22:01")
        assertEquals("22:00 ALARM The pump may be off. Battery was 9 % at 17:00. Charge it now.", night.alarms.single())
        night.ok()
        night.until("21:00")
        assertEquals(1, night.alarms.size)
    }

    @Test
    fun aPumpThatHasBeenAwayForADayIsLeftInPeace() {
        val night = PretendedNight(start = "12:00", settings = NightSettings(warnsWhenOff = false))
        night.percent = { 9 }
        night.does {}
        night.does { isInReach = false }.until("11:59")
        night.until("13:00")
        night.changes(NightSettings())
        night.until("12:00")
        assertEquals(emptyList<String>(), night.alarms)
    }

    /** The phone thinks it is connected, and the pump has gone. */
    @Test
    fun aLinkThatOnlySeemsToStandIsAskedFirst() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 6 }
        night.does {}
        night.isDumb = true
        night.until("23:10")
        assertEquals(emptyList<String>(), night.alarms)
        assertTrue("it is asked", night.questions > 0)
        night.until("23:12")
        assertEquals(1, night.alarms.size)
        assertTrue(night.told.none { "data" in it })
    }

    @Test
    fun withBluetoothOffItSaysSo() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 8 }
        night.does {}
        night.does { bluetoothOn = false }.until("23:12")
        assertEquals("Battery was 8 % at 23:00. Bluetooth is off.", night.ringing?.text)
    }

    // --- From when to when it rings -------------------------------------------------------------------------------------------------

    private fun lost(at: String = "23:00") = PretendedNight(start = at).apply {
        percent = { 8 }
        does {}
        does { isInReach = false }
    }

    @Test
    fun everyWayOutEndsTheBell() {
        val ways = mapOf<String, PretendedNight.() -> Unit>(
            "OK, a swipe or a tap" to { ok() },
            "10 minutes" to { later() },
            "contact is back" to { does { isInReach = true } },
            "the switch" to { changes(NightSettings(warnsWhenOff = false)) },
            "another pump" to { rules.onPump(1); rules.onPump(2); look() },
        )
        for ((why, way) in ways) {
            val night = lost().until("23:12")
            assertEquals(why, listOf("23:10-"), night.rang)
            night.way()
            assertEquals(why, listOf("23:10-23:12"), night.rang)
            assertNull("$why: and nothing silent is left", night.ringing)
        }
        val stop = PretendedNight(start = "23:00")
        stop.does { icon = BasalStatusIcon.SUSPEND }.until("23:22")
        stop.does { icon = BasalStatusIcon.BASAL }
        assertEquals("insulin runs again", listOf("23:20-23:22"), stop.rang)
        assertNull(stop.ringing)
    }

    @Test
    fun itRingsAgainAfterFiveQuietMinutesUntilTheNightIsOver() {
        val night = lost("04:48").until("06:59")
        assertEquals(listOf("04:58-05:08", "05:13-05:23", "05:28-05:38", "05:43-05:53", "05:58-06:08", "06:13-06:23", "06:28-06:38", "06:43-06:53", "06:58-"), night.rang)
        night.until("07:01")
        assertEquals("06:58-07:00", night.rang.last())
        assertNull("no alarm stands there silently", night.ringing)
        assertEquals("what nobody has heard is still told", "The pump may be off", night.saysStopped?.title)
        assertNull("and by one only", night.dataStopped)
        val rounds = night.rang.size
        night.until("21:59")
        assertEquals(rounds, night.rang.size)
        night.until("22:05")
        assertEquals("the next night", "22:00-", night.rang.last())
        assertNull(night.saysStopped)
    }

    @Test
    fun theNoticeOfTheMorningGoesWhenThePumpIsBack() {
        val night = lost("06:40").until("07:30")
        assertEquals(listOf("06:50-07:00"), night.rang)
        night.does { isInReach = true }
        assertNull(night.saysStopped)
        assertEquals("notice over", night.told.last().substringAfter(' '))
    }

    @Test
    fun insulinThatIsStillStoppedInTheMorningIsSaidOnceMoreAsByDay() {
        val night = PretendedNight(start = "06:30")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("07:02")
        assertEquals(listOf("06:50-07:00"), night.rang)
        assertNull(night.ringing)
        assertEquals("No insulin for 30 minutes", night.saysStopped?.title)
        night.until("08:00")
        assertEquals("once", 1, night.told.count { "30 minutes" in it })
        night.does { icon = BasalStatusIcon.BASAL }
        assertNull(night.saysStopped)
    }

    /** Asked for with "10 minutes" shortly before seven. */
    @Test
    fun whatSomebodyAskedForRingsAfterTheNightTooForOneRound() {
        val night = lost("06:40").until("06:55")
        night.later()
        night.until("08:00")
        assertEquals(listOf("06:50-06:55", "07:05-07:15"), night.rang)
        assertNull(night.ringing)
        assertEquals("The pump may be off", night.saysStopped?.title)
    }

    @Test
    fun afterTheAppWasKilledTheBellGoesOnWithinMinutes() {
        val night = lost().until("23:12")
        night.appDies()
        night.until("23:30")
        assertEquals("three minutes at most, then as before", listOf("23:10-23:12", "23:15-23:20", "23:25-"), night.rang)
        assertEquals("the words stand where they stood", 3, night.alarms.size)
    }

    @Test
    fun anAppThatIsKilledWhileItIsQuietDoesNotWakeAnybodySooner() {
        val night = lost().until("23:21")
        night.appStartsAgain()
        assertNotNull(night.ringing)
        night.until("23:30")
        assertEquals(listOf("23:10-23:20", "23:25-"), night.rang)
    }

    /** Asked first after a start, because the pump is there. The bell must not wait for its next round. */
    @Test
    fun afterAStartWithThePumpInReachItRingsAsSoonAsThePumpHasAnswered() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:22")
        night.phoneOff()
        night.until("23:26")
        night.phoneOn()
        night.until("23:28")
        assertEquals(listOf("23:20-23:22", "23:26-"), night.rang)
    }

    // --- Insulin that is stopped ---------------------------------------------------------------------------------------------------

    @Test
    fun theCartridgeRunsEmptyAtThree() {
        val night = PretendedNight()
        night.leaveBedtimeAlone()
        night.until("03:00")
        night.does {
            units = { 0 }
            icon = BasalStatusIcon.SUSPEND
            alarm = AlarmResponseType.EMPTY_CARTRIDGE_ALARM
            trouble = Trouble("Cartridge empty", "Insulin has stopped")
        }
        night.until("03:19")
        assertEquals(emptyList<String>(), night.told)
        night.until("03:21")
        assertEquals("03:20 ALARM No insulin for 20 minutes. Cartridge empty, since 03:00. Look at the pump.", night.told.single().replace("03:19", "03:20"))
        night.does {
            icon = BasalStatusIcon.BASAL
            alarm = null
            units = { 180 }
        }
        assertNull("insulin runs again", night.ringing)
        night.until("07:00")
        assertEquals(1, night.alarms.size)
    }

    @Test
    fun stoppedForAShowerIsNotTold() {
        val night = PretendedNight(start = "22:10")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("22:25")
        night.does { icon = BasalStatusIcon.BASAL }.until("06:00")
        assertEquals(emptyList<String>(), night.told)
    }

    @Test
    fun aCartridgeChangeOfTwelveMinutesIsNotTold() {
        val night = PretendedNight(start = "19:00")
        night.does { icon = BasalStatusIcon.SUSPEND }
        // While it is being filled the pump shows no sign at all.
        night.until("19:05").does { icon = BasalStatusIcon.HIDE }
        night.until("19:12").does { icon = BasalStatusIcon.BASAL }
        night.until("23:00")
        assertEquals(emptyList<String>(), night.told)
    }

    @Test
    fun aCartridgeChangeThatIsForgottenIsToldOnceByDayAndRingsWhenTheNightBegins() {
        val night = PretendedNight(start = "19:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("19:06")
        night.does { icon = BasalStatusIcon.HIDE }.until("21:59")
        assertEquals(listOf("19:20 No insulin for 20 minutes. Since 19:00. Start it again on the pump."), night.told)
        night.until("22:01")
        assertEquals("22:00 ALARM No insulin for 3 hours. Since 19:00. Start it again on the pump.", night.alarms.single())
        assertNull("the notice of the day has gone", night.saysStopped)
    }

    @Test
    fun aStopByDayIsAnOrdinaryNoticeAndGoesWhenInsulinRuns() {
        val night = PretendedNight(start = "14:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("14:50")
        assertEquals("No insulin for 20 minutes", night.saysStopped?.title)
        assertEquals("once", 1, night.told.size)
        night.does { icon = BasalStatusIcon.TEMP_RATE }
        assertNull(night.saysStopped)
        night.does { icon = BasalStatusIcon.SUSPEND }.until("15:15")
        assertNotNull("the next stop is another one", night.saysStopped)
    }

    /** What looks like no basal and is not a stop. */
    @Test
    fun basalHeldBackOrSetToZeroIsNotStopped() {
        for (icon in listOf(BasalStatusIcon.HYPO_SUSPEND_BASAL_IQ, BasalStatusIcon.ATTENUATED_BASAL, BasalStatusIcon.ZERO_BASAL, BasalStatusIcon.ZERO_TEMP_RATE, BasalStatusIcon.HIDE)) {
            val night = PretendedNight(start = "22:30")
            night.does { this.icon = icon }.until("06:00")
            assertEquals("$icon", emptyList<String>(), night.told)
        }
    }

    @Test
    fun putAwayForTenMinutesAndStillTrue() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:21")
        night.later()
        assertNull(night.ringing)
        night.until("23:30")
        assertEquals(1, night.alarms.size)
        night.until("23:32")
        assertEquals(2, night.alarms.size)
        assertTrue(night.alarms.last(), "No insulin for 31 minutes" in night.alarms.last())
        night.later()
        night.until("23:36").does { icon = BasalStatusIcon.BASAL }
        night.until("23:59")
        assertEquals("it is not true any more", 2, night.alarms.size)
    }

    @Test
    fun okEndsItForThisStopAndNotForTheNext() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:21")
        night.ok()
        night.until("01:00")
        assertEquals(1, night.alarms.size)
        night.does { icon = BasalStatusIcon.BASAL }.until("01:10")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("01:31")
        assertEquals(2, night.alarms.size)
    }

    /** A stop that was heard of before the phone was carried out of the room says nothing about now. */
    @Test
    fun aStopThatNobodyCanConfirmIsNotCalledOneOfNow() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:10")
        night.does { isInReach = false }.until("23:25")
        assertEquals(emptyList<String>(), night.told)
        night.does { isInReach = true }.until("23:26")
        assertEquals("back within half an hour it is the same stop", 1, night.alarms.size)
        night.later()
        night.does { isInReach = false }.until("23:40")
        assertEquals("Insulin was stopped", night.ringing?.title)
    }

    /** Charged at last, and insulin does not start by itself. */
    @Test
    fun afterAFlatBatteryTheStoppedInsulinIsToldToo() {
        val night = PretendedNight(start = "01:00")
        night.percent = { 3 }
        night.does {}
        night.does { isInReach = false }.until("01:11")
        night.ok()
        night.until("01:20")
        night.does {
            isInReach = true
            charging = true
            icon = BasalStatusIcon.SUSPEND
        }
        night.until("01:41")
        assertEquals(2, night.alarms.size)
        assertTrue(night.alarms.last(), "No insulin for 20 minutes" in night.alarms.last())
    }

    // --- The bedtime check ------------------------------------------------------------------------------------------------------------

    @Test
    fun withAnEstimateItCountsWhetherTheNightIsCovered() {
        val night = PretendedNight()
        night.percent = { 22 }
        night.units = { 31 }
        night.ends = { NightEnds(battery = night.at("03:40"), insulin = night.at("04:10")) }
        night.until("21:31")
        assertEquals(listOf("21:30 Charge the pump, change the cartridge. 22 %, lasts until about 03. 31 u, lasts until about 04."), night.told)

        val hourToSpare = PretendedNight()
        hourToSpare.percent = { 22 }
        hourToSpare.ends = { NightEnds(battery = hourToSpare.at("07:59"), insulin = hourToSpare.at("20:00")) }
        assertEquals("less than an hour to spare", 1, hourToSpare.until("21:31").told.size)

        val enough = PretendedNight()
        enough.percent = { 22 }
        enough.units = { 24 }
        enough.ends = { NightEnds(battery = enough.at("08:01"), insulin = enough.at("08:01")) }
        assertEquals("under 35, and it lasts", emptyList<String>(), enough.until("21:31").told)
    }

    @Test
    fun withoutAnEstimateThirtyFiveDecides() {
        fun told(percent: Int, units: Int): String? = PretendedNight().let { n ->
            n.percent = { percent }
            n.units = { units }
            n.until("21:35").told.singleOrNull()
        }
        assertEquals("21:30 Charge the pump before you sleep. 34 % left", told(34, 90))
        assertEquals("21:30 Change the cartridge before you sleep. 34 u left", told(35, 34))
        assertNull(told(35, 35))
    }

    @Test
    fun underTwentyIsAlwaysToldWhateverTheEstimateSays() {
        val night = PretendedNight()
        night.percent = { 19 }
        night.units = { 19 }
        night.ends = { NightEnds(it.plus(Duration.ofDays(2)), it.plus(Duration.ofDays(2))) }
        assertEquals(listOf("21:30 Charge the pump, change the cartridge. 19 % left. 19 u left."), night.until("21:35").told)
    }

    @Test
    fun itIsSaidOnceMoreAfterFortyFiveMinutesAndNotAgain() {
        val night = PretendedNight()
        night.percent = { 28 }
        night.until("23:59")
        assertEquals(listOf("21:30", "22:15"), night.told.map { it.take(5) })
        night.until("07:00")
        assertEquals(2, night.told.size)
        night.until("21:35")
        assertEquals("the next evening again", 3, night.told.count { "Charge the" in it })
    }

    @Test
    fun leaveItIsForThisNight() {
        val night = PretendedNight()
        night.percent = { 28 }
        night.until("21:35")
        night.leaveIt()
        night.until("21:20")
        assertEquals(1, night.told.size)
        night.until("21:35")
        assertEquals(2, night.told.count { "Charge the" in it })
    }

    @Test
    fun onTheChargerThereIsNothingToSay() {
        val night = PretendedNight()
        night.percent = { 18 }
        night.charging = true
        night.until("22:10")
        assertEquals(emptyList<String>(), night.told)
        // Taken off again before the second look.
        night.charging = false
        night.until("22:20")
        assertEquals("22:15 Charge the pump before you sleep. 18 % left", night.told.single())
    }

    @Test
    fun itGoesByItselfWhenThePumpChargesOrHasANewCartridge() {
        val night = PretendedNight()
        night.percent = { 28 }
        night.units = { 12 }
        night.until("21:35")
        night.does { charging = true }
        assertEquals(NightWords("Change the cartridge before you sleep", "12 u left"), night.bedtime)
        night.does { units = { 180 } }
        assertNull(night.bedtime)
        night.does {
            charging = false
            percent = { 91 }
        }
        night.until("07:00")
        assertEquals("nothing more", "bedtime over", night.told.last().substringAfter(' '))
    }

    /** An older pump does not say that it charges. Its figure rises. */
    @Test
    fun aRisingBatteryIsACharge() {
        val night = PretendedNight()
        night.charging = null
        night.percent = { 28 }
        night.until("21:35")
        night.does { percent = { 30 } }
        assertNotNull("the figure wanders", night.bedtime)
        night.does { percent = { 40 } }
        assertNull(night.bedtime)
    }

    @Test
    fun outOfReachItGoesByWhatWasHeardLately() {
        val night = PretendedNight(start = "20:00")
        night.percent = { 28 }
        night.does {}
        night.does { isInReach = false }.until("21:35")
        assertEquals("21:30 Charge the pump before you sleep. 28 % left", night.told.last())
    }

    @Test
    fun outOfReachForLongerItWaitsForThePump() {
        val night = PretendedNight(start = "18:00")
        night.percent = { 28 }
        night.does {}
        night.does { isInReach = false }.until("23:10")
        assertTrue("${night.told}", night.told.none { "Charge" in it })
        night.does { isInReach = true }.until("23:12")
        assertEquals("23:10 Charge the pump before you sleep. 28 % left", night.told.last())

        val late = PretendedNight(start = "18:00")
        late.percent = { 28 }
        late.does {}
        late.does { isInReach = false }.until("00:10")
        late.does { isInReach = true }.until("06:00")
        assertTrue("after midnight somebody sleeps: ${late.told}", late.told.none { "Charge" in it })
    }

    @Test
    fun theFirstEveningThatHasBegunWithoutItGoesOnWithoutIt() {
        val night = PretendedNight(start = "22:30", kept = null)
        night.percent = { 28 }
        night.does {}.until("21:29")
        assertEquals(emptyList<String>(), night.told)
        night.until("21:31")
        assertEquals(1, night.told.size)
    }

    @Test
    fun anotherTimeForTheCheckHoldsFromThisEveningOn() {
        val night = PretendedNight(start = "21:00")
        night.percent = { 28 }
        night.changes(NightSettings(bedtime = LocalTime.of(23, 0)))
        night.until("22:59")
        assertEquals(emptyList<String>(), night.told)
        night.until("23:01")
        assertEquals(1, night.told.size)
    }

    // --- The clock, the app and the phone -----------------------------------------------------------------------------------------------

    /** In the night of 29 March 2026 the clocks go from 2 to 3 in Berlin, and in that of 25 October from 3 to 2. */
    @Test
    fun aNightInWhichTheClocksChange() {
        for (date in listOf(LocalDate.of(2026, 3, 28), LocalDate.of(2026, 10, 24))) {
            val night = PretendedNight(date = date)
            night.percent = { 28 }
            night.until("21:35")
            night.leaveIt()
            night.until("01:55").does { icon = BasalStatusIcon.SUSPEND }
            val stopped = night.now
            while (night.alarms.isEmpty() && Duration.between(stopped, night.now) < Duration.ofHours(2)) night.until(night.wallTime().plusMinutes(1).toLocalTime().toString().take(5))
            // The pump is asked once more before the alarm, so it is a few seconds after 20 minutes.
            assertTrue("$date", Duration.between(stopped, night.now).toMinutes() in 20L..21L)
            night.ok()
            night.until("21:29")
            assertEquals(1, night.told.count { "Charge the" in it })
            night.until("21:31")
            assertEquals("the next evening, by the clock on the wall", 2, night.told.count { "Charge the" in it })
        }
    }

    @Test
    fun aClockThatIsSetByHandChangesNothingAboutHowLongItHasBeen() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:10")
        night.setsClock(Duration.ofHours(-3))
        assertEquals(emptyList<String>(), night.told)
        night.until("20:21")
        // It is evening again on the wall, so it is an ordinary notice.
        assertEquals("20:20 No insulin for 20 minutes. Since 20:00. Start it again on the pump.", night.told.single())
    }

    @Test
    fun inAnotherTimeZoneTheEveningIsTheOneThere() {
        val night = PretendedNight(start = "18:00")
        night.percent = { 28 }
        night.does {}
        night.zone = ZoneId.of("America/New_York")
        night.look()
        night.until("21:29")
        assertEquals(emptyList<String>(), night.told)
        night.until("21:31")
        assertEquals(1, night.told.size)
    }

    @Test
    fun thePhoneStartsAgainAtOneAndGoesOn() {
        val night = PretendedNight()
        night.percent = { 8 }
        night.until("21:35")
        night.leaveIt()
        night.until("00:50")
        night.offAt = night.at("00:55")
        night.until("01:00")
        night.phoneOff()
        night.until("01:03")
        night.phoneOn()
        night.until("01:07")
        assertEquals("the link was lost at 00:55", 1, night.alarms.size)
        assertTrue(night.alarms.single(), night.alarms.single().startsWith("01:05"))
        night.ok()
        night.phoneOff()
        night.until("01:10")
        night.phoneOn()
        night.until("06:00")
        assertEquals("put away before the restart is put away", 1, night.alarms.size)
        assertEquals("and the bedtime check is not begun anew: ${night.told}", 1, night.told.count { "Charge the" in it })
    }

    @Test
    fun whatRangWhenThePhoneWentOffRingsAgain() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 8 }
        night.does {}
        night.does { isInReach = false }.until("23:11")
        night.phoneOff()
        night.until("23:13")
        night.phoneOn()
        assertNotNull("nobody has put it away", night.ringing)
    }

    @Test
    fun whatWasToldIsRememberedWhenTheAppStartsAgain() {
        val night = PretendedNight(start = "14:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("14:25")
        night.appStartsAgain()
        night.until("15:30")
        assertEquals("told once", 1, night.told.size)
        val asleep = PretendedNight(start = "23:00")
        asleep.does { icon = BasalStatusIcon.SUSPEND }.until("23:10")
        asleep.appStartsAgain()
        asleep.until("23:21")
        assertEquals("and since when it is so", "23:20 ALARM No insulin for 20 minutes. Since 23:00. Start it again on the pump.", asleep.told.single())
    }

    @Test
    fun aCheckThatThePhoneSleptThroughSwitchedOffIsMadeUpFor() {
        val night = PretendedNight()
        night.percent = { 28 }
        night.does {}
        night.phoneOff()
        night.until("21:50")
        night.phoneOn()
        night.does {}.until("21:52")
        assertEquals("21:50 Charge the pump before you sleep. 28 % left", night.told.single())
    }

    /** The second look belongs to the evening. Somebody who is asleep at 3 is not told to charge the pump before sleeping. */
    @Test
    fun aSecondLookThatThePhoneMissedIsNotMadeUpForInTheNight() {
        val night = PretendedNight()
        night.percent = { 28 }
        night.until("21:50")
        night.phoneOff()
        night.until("03:00")
        night.phoneOn()
        night.does {}.until("06:59")
        assertEquals(listOf("21:30 Charge the pump before you sleep. 28 % left"), night.told)
    }

    /** Android ends the app in a quiet night, and nothing starts it again. An alarm of its own does, within the hour. */
    @Test
    fun anAppThatIsGoneInTheNightIsBackWithinTheHour() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 60 }
        night.does {}.until("01:00")
        assertEquals("while it is there, that alarm never goes off", 0, night.wakeUps)
        night.appDies()
        night.does { icon = BasalStatusIcon.SUSPEND }
        night.until("02:21")
        assertEquals(1, night.alarms.size)
        assertTrue(night.alarms.single(), "No insulin for 20 minutes" in night.alarms.single())
    }

    /** By day there is one at the beginning of the night, also when there is no bedtime check. */
    @Test
    fun anAppThatIsGoneByDayIsBackWhenTheNightBegins() {
        val night = PretendedNight(start = "15:00", settings = NightSettings(checksAtBedtime = false))
        night.does {}
        night.appDies()
        night.does { icon = BasalStatusIcon.SUSPEND }.until("22:21")
        assertEquals("22:20 ALARM No insulin for 20 minutes. Since 22:00. Start it again on the pump.", night.alarms.single())
    }

    /** Then everything that was kept lies in the future, and nothing would be due before the clock is there again. */
    @Test
    fun aClockThatWasSetBackWhileTheAppWasGoneHoldsNothingUp() {
        val night = PretendedNight(start = "03:00")
        night.percent = { 6 }
        night.does { icon = BasalStatusIcon.SUSPEND }
        night.does { isInReach = false }
        night.appDies()
        night.setsClockUnseen(Duration.ofHours(-2))
        night.appStartsAgain()
        night.does { isInReach = true }.until("01:21")
        assertEquals(1, night.alarms.size)
        assertTrue(night.alarms.single(), night.alarms.single().startsWith("01:20 ALARM No insulin for 20 minutes"))
    }

    @Test
    fun aClockThatWasADayAheadDoesNotCostTheNextCheck() {
        val night = PretendedNight(start = "12:00")
        night.percent = { 28 }
        night.does {}
        night.setsClock(Duration.ofDays(1))
        night.until("21:35")
        night.leaveIt()
        night.setsClock(Duration.ofDays(-1))
        night.until("21:00")
        val before = night.told.count { "Charge the" in it }
        night.until("21:35")
        assertEquals(before + 1, night.told.count { "Charge the" in it })
    }

    /** "Data has stopped" has just asked for something else. That is no answer to whether insulin runs. */
    @Test
    fun aQuestionOfTheOtherNoticeDoesNotPutTheAlarmOff() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:18")
        night.otherNoticeAsks()
        night.until("23:21")
        assertEquals(1, night.alarms.size)
    }

    /** The one before was nearly empty. That says nothing about the new one, and its alarm ends with it. */
    @Test
    fun whatAnotherPumpHasSaidIsNotTrueOfThisOne() {
        val night = PretendedNight(start = "23:00")
        night.percent = { 5 }
        night.rules.onPump(111)
        night.does {}
        night.does { isInReach = false }.until("23:11")
        assertNotNull(night.ringing)
        night.rules.onPump(222)
        night.look()
        assertNull(night.ringing)
        night.until("06:00")
        assertEquals(1, night.alarms.size)
    }

    @Test
    fun withEverySwitchOffNothingIsSaidAndNothingWakesThePhone() {
        val night = PretendedNight(settings = NightSettings(checksAtBedtime = false, warnsWhenOff = false, warnsWhenStopped = false))
        night.warnsWhenDataStops = false
        night.percent = { 4 }
        night.units = { 0 }
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:00")
        assertEquals(NightTimes(null, null), night.rules.next(night.world()))
        night.does { isInReach = false }.until("07:00")
        assertEquals(emptyList<String>(), night.told)
        assertEquals(NightTimes(null, null), night.rules.next(night.world()))
    }

    @Test
    fun aSwitchTurnedOffTakesBackWhatItHasSaid() {
        val night = PretendedNight(start = "23:00")
        night.does { icon = BasalStatusIcon.SUSPEND }.until("23:21")
        night.changes(NightSettings(warnsWhenStopped = false))
        assertNull(night.ringing)
        night.does { isInReach = false; percent = { 8 } }
    }

    @Test
    fun withDataStopsOffTheAlarmStillComesAndTheOtherWayRound() {
        val night = PretendedNight(start = "23:00", settings = NightSettings(warnsWhenOff = false))
        night.percent = { 8 }
        night.does {}
        night.does { isInReach = false }.until("00:00")
        assertEquals("without the alarm the notice speaks", listOf("23:30 data: Pump out of reach"), night.told)
    }

    // --- What the phone sleeps through ----------------------------------------------------------------------------------------------------

    /** The regular round of questions does not run while the phone sleeps. The levels are asked for when the pump says something anyway. */
    @Test
    fun theLevelsStayNewWhileThePhoneSleeps() {
        val night = PretendedNight(start = "22:30")
        night.falls(from = 40, anHour = 10.0)
        night.does {}
        val before = night.wakeUps
        night.until("01:25")
        assertEquals("without an alarm ${night.told}", before, night.wakeUps)
        night.does { isInReach = false }.until("01:40")
        assertEquals(emptyList<String>(), night.alarms)
        val low = PretendedNight(start = "22:30")
        low.falls(from = 40, anHour = 10.0)
        low.does {}
        low.offAt = low.at("02:00")
        low.until("02:12")
        assertEquals("the last level is from shortly before the end", 1, low.alarms.size)
    }

    @Test
    fun wordsForHowLong() {
        assertEquals(listOf("20 minutes", "59 minutes", "1 hour", "1 h 10 min", "2 hours", "3 h 5 min"), listOf(20L, 59, 60, 70, 120, 185).map(::minutesInWords))
    }
}
