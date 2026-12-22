package com.jwoglom.controlx2.sync.xdrip

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolexCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogStreamResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.TimeZone
import kotlin.math.abs

/**
 * What xDrip+ ends up with, by its own rules (Treatments.pushTreatmentFromJson, BgReading.bgReadingInsertFromJson and
 * ExternalStatusService in its public source), for what really happens on a pump.
 */
class XdripReceivedTest {
    private class Sent(val action: String, val payload: String)

    private var now: Instant = Instant.parse("2026-12-23T04:00:00Z")

    /** How far the pump's clock is ahead of the real local time. */
    private var clockAhead: Duration = Duration.ZERO
    private var config = XdripSyncConfig(enabled = true)
    private var unit = GlucoseUnit.MMOL
    private var pumpSid = 111
    private val sent = mutableListOf<Sent>()
    private val prefs = object : XdripSentStore {
        var text: String? = null
        override fun load() = text
        override fun save(text: String) { this.text = text }
    }
    private lateinit var dispatcher: XdripMessageDispatcher
    private val zoneBefore = TimeZone.getDefault()

    /** The app starts and connects: the pump says what its clock shows. */
    private fun start(pumpTellsTime: Boolean = true) {
        dispatcher = XdripMessageDispatcher(
            broadcaster = XdripBroadcastSender({ action, _, payload -> sent += Sent(action, payload) }, { now.toEpochMilli() }),
            configProvider = { config },
            nowProvider = { now },
            glucoseUnitProvider = { unit },
            pumpSidProvider = { pumpSid },
            sentStore = prefs,
        )
        if (pumpTellsTime) pumpSays(clock())
    }

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
        start()
    }

    @After fun tearDown() = TimeZone.setDefault(zoneBefore)

    private fun pumpSays(vararg messages: Message) = messages.forEach(dispatcher::onReceiveMessage)

    /** A moment as the pump writes it: seconds on its clock face. */
    private fun onPump(at: Instant): Long = Dates.fromInstantToJan12008EpochSeconds(at.plus(Duration.ofHours(8)).plus(clockAhead))
    private fun clock() = TimeSinceResetResponse(onPump(now), 1_000_000)
    private fun last(id: Int, given: Long, ended: Instant, type: Int = 8, status: Int = 3) =
        LastBolusStatusV2Response(1, id, onPump(ended), given, status, 1, type, 0, given)
    private fun history(vararg logs: HistoryLog) = HistoryLogStreamResponse(logs.size, 0, logs.map { it.cargo })
    private fun later(seconds: Long) { now = now.plusSeconds(seconds) }

    private fun payloads(action: String) = sent.filter { it.action == action }.map { it.payload }
    private fun entries(action: String): List<JSONObject> =
        payloads(action).flatMap { p -> JSONArray(p).let { a -> (0 until a.length()).map(a::getJSONObject) } }

    /** Time and insulin. Anything within 1500 ms of another entry is the same one, and keeps its first amount above 0. */
    private fun boluses(): List<Pair<Long, Double>> {
        val kept = mutableListOf<Pair<Long, Double>>()
        entries(XdripBroadcastSender.ACTION_NEW_TREATMENT).filter { it.getString("eventType") != "Temp Basal" }.forEach { t ->
            val mills = t.getLong("mills")
            val same = kept.indexOfFirst { abs(it.first - mills) <= 1500 }
            if (same < 0) kept += mills to t.optDouble("insulin", 0.0)
            else if (kept[same].second == 0.0) kept[same] = kept[same].first to t.optDouble("insulin", 0.0)
        }
        return kept
    }

    private fun assertBoluses(vararg expected: Pair<Instant, Double>) {
        assertEquals(expected.map { it.second }, boluses().map { it.second })
        expected.zip(boluses()).forEach { (e, got) -> assertEquals(e.first.toEpochMilli().toDouble(), got.first.toDouble(), 1000.0) }
        assertEquals("sent more than once", expected.size, entries(XdripBroadcastSender.ACTION_NEW_TREATMENT).size)
    }

    // --- Boluses ----------------------------------------------------------------------------------------------------------

    /** The pump gives the time at which the present state of the bolus began, so it moves while the bolus runs. */
    @Test
    fun `one bolus of 3 units is one bolus of 3 units, from when it ended`() {
        pumpSays(InitiateBolusResponse(0, 77, 0), CurrentBolusStatusResponse(2, 77, onPump(now), 3000, 8, 1))
        later(4)
        pumpSays(CurrentBolusStatusResponse(1, 77, onPump(now), 3000, 8, 1))
        assertBoluses() // nothing is known of what is given until it has ended
        later(100)
        val ended = now
        pumpSays(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0), last(77, 3000, ended))
        assertBoluses(ended to 3.0)
    }

    @Test
    fun `a bolus stopped after half a unit is a bolus of half a unit`() {
        pumpSays(CurrentBolusStatusResponse(1, 78, onPump(now), 5000, 8, 1))
        later(20)
        val ended = now
        pumpSays(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0), last(78, 500, ended, status = 0))
        assertBoluses(ended to 0.5)
    }

    @Test
    fun `a bolus that gave nothing leaves nothing`() {
        later(20)
        pumpSays(last(78, 0, now, status = 0), last(79, 0, now, status = 5))
        assertBoluses()
    }

    @Test
    fun `the same answer again and again is one bolus`() {
        later(60)
        val ended = now
        repeat(30) {
            pumpSays(last(80, 1250, ended))
            later(60)
            if (it % 5 == 0) pumpSays(clock()) // the measured distance of the clocks moves by up to a second
        }
        assertBoluses(ended to 1.25)
    }

    @Test
    fun `a restart of the app does not send it again`() {
        later(60)
        val ended = now
        pumpSays(last(80, 1250, ended))
        later(300)
        start()
        pumpSays(last(80, 1250, ended))
        assertBoluses(ended to 1.25)
    }

    @Test
    fun `a bolus that ends while the app restarts still arrives`() {
        pumpSays(CurrentBolusStatusResponse(1, 81, onPump(now), 2000, 8, 1))
        later(60)
        val ended = now
        later(60)
        start()
        pumpSays(last(81, 2000, ended))
        assertBoluses(ended to 2.0)
    }

    /** The answer to a bolus request, and basal rates that come in often, used to take the only place in a minute. */
    @Test
    fun `a waiting time never holds back a bolus`() {
        config = XdripSyncConfig(enabled = true, treatmentsMinimumIntervalSeconds = 60)
        pumpSays(CurrentBasalStatusResponse(800, 800, 0))
        later(5)
        pumpSays(InitiateBolusResponse(0, 79, 0), CurrentBolusStatusResponse(1, 79, onPump(now), 3000, 8, 1))
        later(10)
        val first = now
        pumpSays(last(79, 3000, first))
        later(10)
        val second = now
        pumpSays(last(80, 1000, second))
        assertBoluses(first to 3.0, second to 1.0)
    }

    /** pumpX2's recordings: both parts carry one id, and after the end only the later part is told of. */
    @Test
    fun `both parts of an extended bolus arrive, each when it has ended`() {
        later(60)
        val nowPart = now
        pumpSays(last(82, 1500, nowPart))
        later(3600)
        pumpSays(last(82, 1500, nowPart))
        val laterPart = now
        repeat(2) { pumpSays(last(82, 420, laterPart, type = 4, status = 0)) }
        assertBoluses(nowPart to 1.5, laterPart to 0.42)
    }

    @Test
    fun `the clock of the pump can be off by hours`() {
        clockAhead = Duration.ofHours(-3)
        pumpSays(clock())
        later(60)
        val ended = now
        later(240)
        pumpSays(last(83, 1000, ended))
        assertBoluses(ended to 1.0)
    }

    /** The home page asks for the last bolus as soon as there is a connection, before the pump has said the time. */
    @Test
    fun `a bolus waits until the pump has said what its clock shows`() {
        clockAhead = Duration.ofHours(5)
        later(60)
        val ended = now
        start(pumpTellsTime = false)
        pumpSays(last(84, 1000, ended))
        assertBoluses()
        later(1)
        pumpSays(clock())
        assertBoluses(ended to 1.0)
    }

    @Test
    fun `switching it on sends no old bolus`() {
        config = XdripSyncConfig(enabled = false)
        prefs.text = null
        start()
        val before = now
        later(600)
        pumpSays(last(90, 4000, before))
        config = XdripSyncConfig(enabled = true)
        start()
        pumpSays(last(90, 4000, before), history(BolusCompletedHistoryLog(onPump(before), 5, 3, 90, 0f, 4f, 4f)))
        assertBoluses()
        later(30)
        val ended = now
        pumpSays(last(91, 700, ended))
        assertBoluses(ended to 0.7)
    }

    @Test
    fun `what was given while boluses were switched off is not made up for`() {
        config = config.copy(sendTreatments = false)
        later(60)
        val meanwhile = now
        pumpSays(last(92, 2000, meanwhile))
        later(60)
        config = config.copy(sendTreatments = true)
        pumpSays(last(92, 2000, meanwhile))
        assertBoluses()
    }

    @Test
    fun `another pump starts anew, with its own numbers`() {
        later(60)
        val first = now
        pumpSays(last(5, 1000, first))
        later(60)
        val beforePairing = now
        later(60)
        pumpSid = 222
        start()
        pumpSays(last(4, 9000, beforePairing))
        later(60)
        val second = now
        pumpSays(last(5, 2000, second)) // the same number as on the first pump
        assertBoluses(first to 1.0, second to 2.0)
    }

    /** The pump tells only of its last bolus. The ones before it come with the history after a time without a connection. */
    @Test
    fun `boluses given out of reach arrive from the history, and only once`() {
        later(1000)
        val one = now
        later(1000)
        val two = now
        later(1000)
        val three = now
        later(1000)
        start()
        pumpSays(last(102, 3000, three))
        val logs = history(
            BolusCompletedHistoryLog(onPump(three), 30, 3, 102, 0f, 3.0f, 3.0f),
            BolexCompletedHistoryLog(onPump(two), 20, 3, 101, 0f, 0.1f, 0.1f),
            BolusCompletedHistoryLog(onPump(one), 10, 0, 100, 0f, 1.2300001f, 2.0f),
        )
        pumpSays(logs, logs, last(102, 3000, three))
        assertBoluses(three to 3.0, two to 0.1, one to 1.23)
    }

    // --- Readings ---------------------------------------------------------------------------------------------------------

    private fun readings() = entries(XdripBroadcastSender.ACTION_NEW_SGV)
    private fun reading(at: Instant, mgdl: Int, status: Int = 1, rate: Int = 0) = CurrentEGVGuiDataResponse(onPump(at), mgdl, status, rate)

    @Test
    fun `no sensor reading is not a glucose of 0`() {
        pumpSays(reading(now, 0, status = 4), reading(now, 120, status = 0), CurrentEGVGuiDataResponse(0, 0, 4, 0))
        assertTrue(readings().isEmpty())
    }

    /** The app asks each time its pages are opened, and the pump repeats its last reading. */
    @Test
    fun `a reading keeps its own time and is sent once`() {
        clockAhead = Duration.ofMinutes(12)
        pumpSays(clock())
        val readAt = now.minusSeconds(20 * 60)
        repeat(3) {
            pumpSays(reading(readAt, 68))
            later(60)
        }
        start()
        pumpSays(reading(readAt, 68))
        assertEquals(readAt.toEpochMilli().toDouble(), readings().single().getLong("mills").toDouble(), 1000.0)
        assertEquals(68, readings().single().getInt("mgdl"))
    }

    /** Readings are not exactly 5 minutes apart, so with a wait of 5 minutes every second one was lost. */
    @Test
    fun `no reading is lost to a waiting time`() {
        config = config.copy(cgmSgvMinimumIntervalSeconds = 300)
        repeat(4) {
            pumpSays(reading(now, 100 + it))
            later(299)
        }
        assertEquals(listOf(100, 101, 102, 103), readings().map { it.getInt("mgdl") })
    }

    /** xDrip+ writes LOW up to 39 and HIGH from 400 (BgGraphBuilder.unitized_string). */
    @Test
    fun `below and above the scale arrive as what xDrip shows as LOW and HIGH`() {
        pumpSays(reading(now, 0, status = 2))
        later(300)
        pumpSays(reading(now, 0, status = 3))
        assertEquals(listOf(39, 400), readings().map { it.getInt("mgdl") })
    }

    /** From pumpX2's recordings: 251, 265, 261 and 257 mg/dL, 5 minutes apart, came with the rates 18, 20, 13 and 4. */
    @Test
    fun `the trend rate is in tenths`() {
        listOf(18 to "FortyFiveUp", 20 to "SingleUp", 13 to "FortyFiveUp", 4 to "Flat", -12 to "FortyFiveDown", 127 to "NOT_COMPUTABLE").forEach { (rate, arrow) ->
            later(300)
            pumpSays(reading(now, 200, rate = rate))
            assertEquals(arrow, readings().last().getString("direction"))
        }
    }

    // --- Pump status and status line --------------------------------------------------------------------------------------

    private fun line() = payloads(XdripBroadcastSender.ACTION_EXTERNAL_STATUSLINE).last()
    private fun iob(milliUnits: Long) = ControlIQIOBResponse(milliUnits, 0, 0, 0, 0)
    private fun battery(percent: Int) = CurrentBatteryV2Response(0, percent, 0, 0, 0, 0, 0)

    @Test
    fun `the status line gives glucose in the chosen unit, with the unit and the time`() {
        pumpSays(reading(now.minusSeconds(120), 126))
        assertEquals("SGV:7.0 mmol/L 11:58", line())
        unit = GlucoseUnit.MGDL
        later(1)
        pumpSays(battery(80))
        assertEquals("12:00 Batt:80 SGV:126 mg/dL 11:58", line())
    }

    /** xDrip+ shows the last line for 5 hours after the pump is gone. */
    @Test
    fun `the status line says how old its oldest number is`() {
        pumpSays(CurrentBasalStatusResponse(800, 800, 0))
        later(360)
        pumpSays(iob(1200), InsulinStatusResponse(150, 0, 20), battery(80), reading(now, 126))
        assertEquals("12:00 IOB:1.20U 0.80U/h Cart:150U Batt:80 SGV:7.0 mmol/L 12:06", line())
    }

    @Test
    fun `what was heard long ago is not sent as if it were new`() {
        pumpSays(iob(4000), InsulinStatusResponse(150, 0, 20), reading(now, 60))
        later(3 * 3600)
        pumpSays(battery(70))
        assertEquals("15:00 Batt:70", line())
        val pump = JSONObject(payloads(XdripBroadcastSender.ACTION_NEW_DEVICE_STATUS).last()).getJSONObject("pump")
        assertFalse(pump.has("reservoir"))
        assertEquals(70, pump.getJSONObject("battery").getInt("percent"))
    }

    @Test
    fun `a lost reading leaves the status line`() {
        pumpSays(battery(80), reading(now, 60))
        later(60)
        pumpSays(reading(now, 0, status = 4))
        assertEquals("12:00 Batt:80", line())
    }

    @Test
    fun `the longest status line fits into what xDrip keeps`() {
        pumpSays(iob(12350), CurrentBasalStatusResponse(12350, 12350, 0), InsulinStatusResponse(300, 0, 20), battery(100), reading(now, 190))
        assertEquals("12:00 IOB:12.35U 12.35U/h Cart:300U Batt:100 SGV:10.5 mmol/L 12:00", line())
        assertTrue(line().length <= 70)
    }
}
