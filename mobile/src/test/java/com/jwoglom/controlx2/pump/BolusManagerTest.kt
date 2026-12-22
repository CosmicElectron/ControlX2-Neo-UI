package com.jwoglom.controlx2.pump

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** The approval buttons. Each one must act on the bolus it stands under, and on no other. */
@RunWith(AndroidJUnit4::class)
class BolusManagerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = BolusManager(app) { _, _ -> }
    private fun request(milliunits: Long, id: Int) = InitiateBolusRequest(milliunits, id, 0, 0, 0, 0, 0, 0)

    @After
    fun cleanUp() {
        BolusManager.cancelAutoApproveStatic(app)
        app.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun notifications(): List<Notification> =
        shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications

    private fun Notification.button(title: String): Intent =
        shadowOf(actions.first { it.title.startsWith(title) }.actionIntent).savedIntent

    @Test
    fun theButtonOfTheSecondRequestIsNotTheFirstOnes() {
        // BOL-D28: Android gave the second notification the button of the first one
        manager.confirmBolusRequest(request(2000, 11), BolusManager.BolusRequestSource.PHONE)
        manager.confirmBolusRequest(request(4000, 12), BolusManager.BolusRequestSource.PHONE)
        val (first, second) = notifications().sortedBy { it.actions[1].title.toString() }
        assertEquals("Confirm 2.00u", first.actions[1].title)
        assertArrayEquals(PumpMessageSerializer.toBytes(request(2000, 11)), first.button("Confirm").getByteArrayExtra("request"))
        assertEquals("Confirm 4.00u", second.actions[1].title)
        assertArrayEquals(PumpMessageSerializer.toBytes(request(4000, 12)), second.button("Confirm").getByteArrayExtra("request"))
    }

    @Test
    fun onlyTheStoredRequestIsStillWanted() {
        manager.confirmBolusRequest(request(2000, 11), BolusManager.BolusRequestSource.PHONE)
        assertTrue(manager.isStillWanted(request(2000, 11)))
        assertFalse(manager.isStillWanted(request(4000, 12)))
        manager.resetBolusPrefs()
        assertFalse(manager.isStillWanted(request(2000, 11)))
    }

    @Test
    fun aTimerOfTheWatchNeverApprovesALaterBolus() {
        Prefs(app).setWearBolusAutoApproveTimeoutSeconds(30)
        manager.confirmBolusRequest(request(2000, 11), BolusManager.BolusRequestSource.WEAR)
        manager.confirmBolusRequest(request(4000, 12), BolusManager.BolusRequestSource.PHONE)
        shadowOf(app).clearBroadcastIntents()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        assertEquals("nothing is approved by itself", 0, shadowOf(app).broadcastIntents.size)
    }
}
