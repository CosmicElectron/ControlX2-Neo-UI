package com.jwoglom.controlx2.util

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.isAppReloadWaiting
import com.jwoglom.controlx2.shared.util.reloadAppWhen
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** A restart of the app takes the link to the pump away for a moment, and with it the way to stop a running bolus. */
@RunWith(AndroidJUnit4::class)
class AppReloadTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val line = object : PhoneBolus.Line {
        var connected = true
        override fun isConnected() = connected
        override fun send(type: SendType, messages: List<Message>) {}
        override fun requestBolus(request: InitiateBolusRequest) {}
        override fun forgetRequest(bolusId: Int) {}
    }
    private var restarts = 0
    private fun ask() = reloadAppWhen(app, restart = { restarts++ }) { !PhoneBolus.needsLink }
    private fun later(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Before
    fun aBolusRuns() {
        PhoneBolus.serve(app, line) {}
        PhoneBolus.session.flow.follow(4.1, 11)
        PhoneBolus.fromService(InitiateBolusResponse(0, 11, 0))
        PhoneBolus.fromService(CurrentBolusStatusResponse(1, 11, 100, 4100, 8, 0))
    }

    private fun itIsOver() {
        PhoneBolus.fromService(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
        PhoneBolus.fromService(LastBolusStatusResponse(1, 11, 100, 4100, BolusStatus.COMPLETE.id(), 0, 0, 0, byteArrayOf(0, 0)))
    }

    @After
    fun cleanUp() {
        itIsOver()
        PhoneBolus.session.flow.done()
        PhoneBolus.stopServing(line)
        later(2)
        assertFalse(isAppReloadWaiting)
    }

    @Test
    fun itWaitsForTheEndOfTheBolus() {
        ask()
        later(60)
        assertEquals(0, restarts)
        assertTrue(isAppReloadWaiting)
        ask()
        itIsOver()
        later(1)
        assertEquals("asked for twice, done once", 1, restarts)
        ask()
        assertEquals("and at once when nothing runs", 2, restarts)
    }

    /** A stuck link is what the restart is for. The bolus is picked up again after it. */
    @Test
    fun withoutALinkThereIsNothingToWaitFor() {
        ask()
        later(5)
        assertEquals(0, restarts)
        line.connected = false
        later(1)
        assertEquals(1, restarts)
    }
}
