package com.jwoglom.controlx2.pump

import android.app.Application
import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.testutil.NotificationButtons
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PumpNotificationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val heard: Instant = Instant.parse("2026-12-22T06:32:00Z")
    private fun notice(connected: Boolean, numbers: PumpNumbers = PumpNumbers(1.25, 142, 85), lastHeard: Instant? = heard) =
        pumpNotice(connected, numbers, lastHeard) { "2:32 pm" }

    @Before
    fun setUp() {
        rememberThatCardsAreDrawn(app)
        Prefs(app).setPumpSetupComplete(true)
    }

    @After
    fun cleanUp() {
        app.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun connectedItShowsTheNumbers() {
        assertEquals(PumpNotice("1.25 u of insulin on board", "142 u left in the pump, battery 85 %"), notice(true))
        assertEquals(PumpNotice("Connected to the pump", "Battery 85 %"), notice(true, PumpNumbers(battery = 85)))
        assertEquals(PumpNotice("Connected to the pump", null), notice(true, PumpNumbers()))
    }

    @Test
    fun outOfReachItShowsNoOldNumbers() {
        assertEquals(PumpNotice("The pump is out of reach", "Last heard from it at 2:32 pm"), notice(false))
        assertEquals(PumpNotice("Looking for the pump", null), notice(false, PumpNumbers(), lastHeard = null))
    }

    @Test
    fun aButtonThatWouldLeadNowhereIsLeftOut() {
        fun buttons() = NotificationButtons(app, pumpNotification(app, pumpNotificationContent(app, true, PumpNumbers(1.25, 142, 85), heard))).inOpen
        assertEquals(listOf("Temp rate", "Bolus"), buttons())
        Prefs(app).setPumpModelName("t:slim X2")
        assertEquals("a t:slim X2 takes no temporary rate from an app", listOf("Bolus"), buttons())
        Prefs(app).setPumpModelName("Tandem Mobi")
        Prefs(app).setShowBolusNotificationButton(false)
        assertEquals(listOf("Temp rate"), buttons())
        Prefs(app).setShowTempRateNotificationButton(false)
        assertEquals(emptyList<String>(), buttons())
        Prefs(app).setShowBolusNotificationButton(true)
        Prefs(app).setPumpSetupComplete(false)
        assertEquals("no pump was paired yet", emptyList<String>(), buttons())
    }

    /** The same numbers a little later were a new notification, with both cards and both pictures of the chart. */
    @Test
    fun theSameAnswersAgainAreNothingNew() {
        val now = heard.plusSeconds(30)
        fun content(heard: Instant) = pumpNotificationContent(app, true, PumpNumbers(1.25, 142, 85), heard, now = now)
        assertEquals(content(heard), content(heard.plusSeconds(3)))
        val n = pumpNotification(app, content(heard))
        assertEquals("the card says itself how old its numbers are", false, n.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
    }
}
