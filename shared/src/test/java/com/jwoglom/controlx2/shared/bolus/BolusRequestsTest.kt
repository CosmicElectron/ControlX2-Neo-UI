package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** What is sent is what was shown. */
class BolusRequestsTest {
    private fun requests(
        input: BolusInput, cgm: Int = 0, iob: Long = 0, declined: Set<CorrectionKind> = emptySet(), at: Long = 1000, autopop: Boolean = true, id: Int = 77,
    ): BolusRequests {
        val snapshot = BolusCalcDataSnapshotResponse(false, cgm, iob, 180, 110, 36, true, 10_000, 25_000, 0, false, false, autopop)
        val answers = BolusAnswers(snapshot, LastBGResponse(0, 0, 0), TimeSinceResetResponse(at, at))
        val plan = planBolus(input, GlucoseUnit.MMOL, answers, declined, BolusGate(connected = true, deliveryActions = true))
        return BolusOrder.from(plan, answers)!!.toRequests(id)
    }

    @Test
    fun aTypedDoseIsSentExactly() {
        // 2.01 and many others came out one step lower: 2.01 * 1000 is 2009.9999999999998
        for (step in 1..500) {
            val units = step * 0.05
            if (units >= 25) continue
            val text = unitsText(units)
            assertEquals(text, Math.round(text.toDouble() * 1000), requests(BolusInput(units = text)).bolus.totalVolume)
        }
        assertEquals(2010, requests(BolusInput(units = "2.01")).bolus.totalVolume)
    }

    @Test
    fun aTypedDoseHasNoFoodAndNoCorrection() {
        val sent = requests(BolusInput(units = "4.1"))
        assertEquals(77, sent.bolus.bolusID)
        assertEquals(setOf(BolusType.FOOD2), sent.bolus.bolusTypes)
        assertEquals(0, sent.bolus.foodVolume)
        assertEquals(0, sent.bolus.correctionVolume)
        assertTrue(sent.entries.isEmpty())
    }

    @Test
    fun aMealWithACorrection() {
        val sent = requests(BolusInput(carbs = "45"), cgm = 182, iob = 850)
        assertEquals(5650, sent.bolus.totalVolume)
        assertEquals(4500, sent.bolus.foodVolume)
        assertEquals("2.00 for the glucose less 0.85 on board", 1150, sent.bolus.correctionVolume)
        assertEquals(setOf(BolusType.FOOD1, BolusType.FOOD2, BolusType.CORRECTION), sent.bolus.bolusTypes)
        assertEquals(45, sent.bolus.bolusCarbs)
        assertEquals(182, sent.bolus.bolusBG)
        assertEquals(850, sent.bolus.bolusIOB)

        val (glucose, carbs) = sent.entries
        glucose as RemoteBgEntryRequest
        carbs as RemoteCarbEntryRequest
        assertEquals(182, glucose.bg)
        assertTrue("it came from the sensor", glucose.getIsAutopopBg())
        assertEquals(1000, glucose.pumpTime)
        assertEquals(77, glucose.bolusId)
        assertEquals(45, carbs.carbs)
        assertEquals(77, carbs.bolusId)
    }

    @Test
    fun aCorrectionTheUserLeftOutIsNotSentAsOne() {
        val sent = requests(BolusInput(carbs = "45"), cgm = 182, declined = setOf(CorrectionKind.MORE))
        assertEquals(4500, sent.bolus.totalVolume)
        assertEquals(0, sent.bolus.correctionVolume)
        assertEquals(setOf(BolusType.FOOD1, BolusType.FOOD2), sent.bolus.bolusTypes)
    }

    @Test
    fun lessBecauseOfALowGlucoseIsNoCorrectionForThePump() {
        val sent = requests(BolusInput(carbs = "45"), cgm = 74)
        assertEquals("1.00 less than the carbs alone", 3500, sent.bolus.totalVolume)
        assertEquals(4500, sent.bolus.foodVolume)
        assertEquals(0, sent.bolus.correctionVolume)
    }

    @Test
    fun aGlucoseTypedByHandIsMarkedAsSuch() {
        val sent = requests(BolusInput(carbs = "10", glucose = "9.0"), cgm = 126)
        assertEquals(false, (sent.entries.first() as RemoteBgEntryRequest).getIsAutopopBg())
        assertEquals(162, sent.bolus.bolusBG)
    }

    @Test
    fun aGlucoseEnteredEarlierIsNotWrittenDownAgain() {
        // Each bolus made it new again, so that its fifteen minutes never ended
        val now = Instant.now()
        val snapshot = BolusCalcDataSnapshotResponse(false, 0, 0, 180, 110, 36, true, 10_000, 25_000, 0, false, false, true)
        val typed = LastBGResponse(Dates.fromInstantToJan12008EpochSeconds(now.minusSeconds(14 * 60)), 270, 0)
        val answers = BolusAnswers(snapshot, typed, TimeSinceResetResponse(1000, 1000))
        val plan = planBolus(BolusInput(carbs = "20"), GlucoseUnit.MMOL, answers, emptySet(), BolusGate(connected = true, deliveryActions = true), now, ZoneOffset.UTC)
        val order = BolusOrder.from(plan, answers)!!
        assertTrue(order.glucose is BolusGlucose.Earlier)
        val sent = order.toRequests(77)
        assertEquals(listOf(RemoteCarbEntryRequest::class), sent.entries.map { it::class })
        assertEquals("the bolus still says what it was worked out from", 270, sent.bolus.bolusBG)
    }

    @Test
    fun withoutThePumpsClockNothingIsWrittenIntoItsLog() {
        assertTrue(requests(BolusInput(carbs = "45"), cgm = 182, at = 0).entries.isEmpty())
    }

    @Test
    fun aBolusFoundRunningKnowsOnlyItsSize() {
        assertEquals(2.5, BolusOrder.found(2.5).units, 0.0)
    }
}
