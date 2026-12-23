package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.READS_LOW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ControlIqForecastTest {
    private val now = 1_800_000_000L
    private val last = CgmDataPoint(now - 60, 140f)
    private fun record(secondsAgo: Long = 60, x100: Int = 12_840) = CycleGuess(now - secondsAgo, x100)
    private fun forecast(
        record: CycleGuess? = record(), last: CgmDataPoint? = this.last, on: Boolean? = true, connected: Boolean = true, current: Boolean = true, at: Long = now,
    ) = controlIqForecast(record, last, on, connected, current, at)

    @Test
    fun `the prediction is drawn from the last reading to 30 minutes after it`() {
        val f = forecast()!!
        assertEquals(128, f.mgdl)
        assertEquals(last.timestamp + 30 * 60, f.at)
    }

    @Test
    fun `a record up to ten minutes old counts`() {
        val old = CgmDataPoint(now - 600, 140f)
        assertEquals(128, forecast(record(600), last = old)!!.mgdl)
        assertNull(forecast(record(601), last = CgmDataPoint(now - 601, 140f)))
        assertNull(forecast(record(3600), last = CgmDataPoint(now - 3600, 140f)))
    }

    /** The reading it belongs to can be as old as the record. */
    @Test
    fun `an old record is none even when the reading is of now`() {
        val oldRecord = CycleGuess(now - 11 * 60, 12_800)
        assertNull(forecast(oldRecord, last = CgmDataPoint(now - 11 * 60, 140f), at = now))
        assertNull("not a newer reading's", forecast(oldRecord))
    }

    @Test
    fun `without Control-IQ there is none`() {
        assertNull(forecast(on = false))
        assertNull(forecast(on = null))
    }

    @Test
    fun `out of reach or with an old reading there is none`() {
        assertNull(forecast(connected = false))
        assertNull(forecast(current = false))
        assertNull(forecast(last = null))
        assertNull(forecast(record = null))
    }

    /** The record holds 2000 where the pump has no prediction. That is no 20 mg/dL. */
    @Test
    fun `the floor of 20 mg per dl is none`() {
        assertNull(forecast(record(x100 = 2000)))
        assertNull(forecast(record(x100 = 1500)))
        assertNull(forecast(record(x100 = 0)))
        assertEquals(20, forecast(record(x100 = 2001))!!.mgdl)
        assertEquals(40, forecast(record(x100 = 4000))!!.mgdl)
    }

    @Test
    fun `a prediction that no sensor could reach is none`() {
        assertNull(forecast(record(x100 = 90_000)))
    }

    @Test
    fun `LOW is no starting point`() {
        assertNull(forecast(last = CgmDataPoint(now - 60, READS_LOW.toFloat())))
    }

    /** The pump's clock was off and has been put right by the reader; what is left over is a record from a moment that has not come. */
    @Test
    fun `a record from the future is none`() {
        assertNull(forecast(CycleGuess(now + 3 * 60, 12_800)))
        assertEquals(128, forecast(CycleGuess(now + 60, 12_800))!!.mgdl)
        assertNull("another cycle than the reading's", forecast(CycleGuess(now - 60 - 4 * 60, 12_800)))
    }
}
