package com.jwoglom.controlx2.sync.xdrip

import com.jwoglom.controlx2.sync.xdrip.models.XdripDeviceStatusPayload
import com.jwoglom.controlx2.sync.xdrip.models.XdripSgvPayload
import com.jwoglom.controlx2.sync.xdrip.models.XdripTreatmentPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XdripBroadcastSenderTest {
    @Test
    fun sendSgv_suppressesDuplicatePayloads() {
        val sent = mutableListOf<Triple<String, String, String>>()
        var now = 1000L
        val sender = XdripBroadcastSender(
            sendBroadcastFn = { action, extra, payload -> sent.add(Triple(action, extra, payload)) },
            nowMillisFn = { now }
        )

        assertTrue(sender.sendSgv("[{\"sgv\":100}]"))
        assertFalse(sender.sendSgv("[{\"sgv\":100}]"))

        assertEquals(1, sent.size)
        assertEquals(XdripBroadcastSender.ACTION_NEW_SGV, sent[0].first)
        assertEquals(XdripSgvPayload.EXTRA_KEY, sent[0].second)
    }

    @Test
    fun sendDeviceStatus_obeysMinimumInterval() {
        val sent = mutableListOf<Triple<String, String, String>>()
        var now = 1000L
        val sender = XdripBroadcastSender(
            sendBroadcastFn = { action, extra, payload -> sent.add(Triple(action, extra, payload)) },
            nowMillisFn = { now }
        )

        assertTrue(sender.sendDeviceStatus("{\"a\":1}", minimumIntervalSeconds = 5))
        now = 3000L
        assertFalse(sender.sendDeviceStatus("{\"a\":2}", minimumIntervalSeconds = 5))
        now = 7000L
        assertTrue(sender.sendDeviceStatus("{\"a\":2}", minimumIntervalSeconds = 5))

        assertEquals(2, sent.size)
        assertEquals(XdripBroadcastSender.ACTION_NEW_DEVICE_STATUS, sent[0].first)
        assertEquals(XdripDeviceStatusPayload.EXTRA_KEY, sent[0].second)
    }

    /** xDrip+ takes NEW_FOOD for the same thing as NEW_TREATMENT, so sending both was sending twice. */
    @Test
    fun sendTreatments_goesOutOnceAndAtOnce() {
        val sent = mutableListOf<Triple<String, String, String>>()
        val sender = XdripBroadcastSender(
            sendBroadcastFn = { action, extra, payload -> sent.add(Triple(action, extra, payload)) },
            nowMillisFn = { 1000L }
        )

        sender.sendTreatments("[{\"mills\":1}]")
        sender.sendTreatments("[{\"mills\":2}]")

        assertEquals(listOf("[{\"mills\":1}]", "[{\"mills\":2}]"), sent.map { it.third })
        assertTrue(sent.all { it.first == XdripBroadcastSender.ACTION_NEW_TREATMENT && it.second == XdripTreatmentPayload.EXTRA_KEY })
    }
}
