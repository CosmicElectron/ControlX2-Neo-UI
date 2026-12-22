package com.jwoglom.controlx2.sync.xdrip

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

/** Review: what the xDrip+ page promises, against what really goes out. Every test here fails on the merged state. */
class XdripTruthReviewTest {
    private class Sent(val action: String, val payload: String)

    private var now: Instant = Instant.parse("2026-12-23T04:00:00Z")
    private val sent = mutableListOf<Sent>()

    private fun dispatcher(config: XdripSyncConfig) = XdripMessageDispatcher(
        broadcaster = XdripBroadcastSender({ action, _, payload -> sent += Sent(action, payload) }, { now.toEpochMilli() }),
        configProvider = { config },
        nowProvider = { now },
    )

    private fun treatments(): List<JSONObject> = sent.filter { it.action == XdripBroadcastSender.ACTION_NEW_TREATMENT }
        .flatMap { s -> JSONArray(s.payload).let { a -> (0 until a.length()).map(a::getJSONObject) } }

    /** What xDrip+ keeps: Treatments.pushTreatmentFromJson takes anything within 1500 ms of another entry as the same one. */
    private fun insulinXdripKeeps(): Double {
        val kept = mutableListOf<Pair<Long, Double>>()
        treatments().filter { it.getString("eventType") != "Temp Basal" && it.has("insulin") && it.getDouble("insulin") > 0 }.forEach { t ->
            if (kept.none { abs(it.first - t.getLong("mills")) <= 1500 }) kept += t.getLong("mills") to t.getDouble("insulin")
        }
        return kept.sumOf { it.second }
    }

    private val pumpSeconds = Dates.fromInstantToJan12008EpochSeconds(Instant.parse("2026-12-23T12:00:00Z")) // Singapore clock face

    /** The pump gives the time at which the present STATE of the bolus began (see CurrentBolusStatusResponse), so it moves. */
    @Test
    fun `one bolus of 3 units is one bolus of 3 units in xDrip`() {
        val d = dispatcher(XdripSyncConfig(enabled = true))
        d.onReceiveMessage(CurrentBolusStatusResponse(2, 77, pumpSeconds, 3000, 8, 1)) // requesting
        now = now.plusSeconds(4)
        d.onReceiveMessage(CurrentBolusStatusResponse(1, 77, pumpSeconds + 4, 3000, 8, 1)) // delivering
        assertEquals(3.0, insulinXdripKeeps(), 0.001)
    }

    @Test
    fun `a bolus stopped after half a unit does not stay a bolus of 5 units in xDrip`() {
        val d = dispatcher(XdripSyncConfig(enabled = true))
        d.onReceiveMessage(CurrentBolusStatusResponse(1, 78, pumpSeconds, 5000, 8, 1))
        now = now.plusSeconds(20)
        d.onReceiveMessage(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
        d.onReceiveMessage(LastBolusStatusResponse(1, 78, pumpSeconds + 20, 500, 1, 8, 1, 0, ByteArray(0)))
        assertEquals(0.5, insulinXdripKeeps(), 0.001)
    }

    /** The page: "At least this long between messages", 1 min. */
    @Test
    fun `with a wait of a minute the bolus still reaches xDrip`() {
        val d = dispatcher(XdripSyncConfig(enabled = true, treatmentsMinimumIntervalSeconds = 60))
        d.onReceiveMessage(CurrentBasalStatusResponse(800, 800, 0)) // the pump's basal rate comes in often
        now = now.plusSeconds(5)
        d.onReceiveMessage(InitiateBolusResponse(0, 79, 0))
        d.onReceiveMessage(CurrentBolusStatusResponse(2, 79, pumpSeconds, 3000, 8, 1))
        now = now.plusSeconds(3)
        d.onReceiveMessage(CurrentBolusStatusResponse(1, 79, pumpSeconds, 3000, 8, 1))
        repeat(20) { // still delivering, asked again and again long after the minute is over
            now = now.plusSeconds(10)
            d.onReceiveMessage(CurrentBolusStatusResponse(1, 79, pumpSeconds, 3000, 8, 1))
        }
        assertEquals(3.0, insulinXdripKeeps(), 0.001)
    }

    @Test
    fun `no sensor reading is not a glucose of 0`() {
        val d = dispatcher(XdripSyncConfig(enabled = true))
        d.onReceiveMessage(CurrentEGVGuiDataResponse(pumpSeconds, 0, 4, 0)) // UNAVAILABLE
        assertTrue(sent.none { it.action == XdripBroadcastSender.ACTION_NEW_SGV })
    }

    /** The app asks the pump each time its pages are opened, and the pump repeats its last reading. */
    @Test
    fun `a reading that is 20 minutes old is not sent as a reading of now`() {
        val d = dispatcher(XdripSyncConfig(enabled = true))
        val readAt = now.minusSeconds(20 * 60)
        val readAtOnPump = pumpSeconds - 20 * 60
        d.onReceiveMessage(CurrentEGVGuiDataResponse(readAtOnPump, 68, 1, 0))
        val mills = sent.filter { it.action == XdripBroadcastSender.ACTION_NEW_SGV }.map { JSONArray(it.payload).getJSONObject(0).getLong("mills") }
        assertFalse("sent with the time of now, but read at $readAt", mills.contains(now.toEpochMilli()))
    }

    /** xDrip+ puts this line on its home page and its watch faces. The owner reads mmol/L. */
    @Test
    fun `the status line does not give a mg-dL figure without its unit`() {
        dispatcher(XdripSyncConfig(enabled = true)).onReceiveMessage(CurrentEGVGuiDataResponse(pumpSeconds, 126, 1, 0))
        val line = sent.single { it.action == XdripBroadcastSender.ACTION_EXTERNAL_STATUSLINE }.payload
        assertFalse(line, line.contains("SGV:126") && !line.contains("mg/dL"))
    }
}
