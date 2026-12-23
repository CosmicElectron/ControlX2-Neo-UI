package com.jwoglom.controlx2

import android.app.AlertDialog
import android.content.Context
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SetMaxBolusLimitResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/**
 * The pump says no after the question or the page was closed: nobody on the screen waits for the answer any more, so
 * MainActivity shows it in a box of its own. See MainActivityMessagesTest for the sandbox.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.of.its.own"])
class LateRefusalTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val bus = RecordingMessageBus()
    private lateinit var activity: ActivityController<MainActivity>

    @Before
    fun open() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().putBoolean("service-enabled", true).commit()
        MessageBusFactory.setInstanceForTesting(bus)
        dataStore = DataStore()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
    }

    @After
    fun close() {
        activity.pause().stop().destroy()
        MessageBusFactory.setInstanceForTesting(null)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun boxAfter(message: Message): String {
        ShadowDialog.reset()
        bus.simulateIncomingMessage(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(message))
        idle()
        val box = ShadowDialog.getLatestDialog() as? AlertDialog ?: return ""
        return box.findViewById<TextView>(android.R.id.message)?.text.toString()
    }

    @Test
    fun aRefusalAfterGoingBackFromTheBolusQuestionNamesNoClass() {
        val text = boxAfter(BolusPermissionResponse(1, 0, 1))
        assertEquals("nothing is left to do, so no box", "", text)
    }

    @Test
    fun aRefusalOfALimitAfterLeavingThePageNamesNoClass() {
        val text = boxAfter(SetMaxBolusLimitResponse(1))
        assertFalse(text, "Response" in text)
        assertTrue(text, "did not accept" in text)
    }

    /** The bolus itself went out right behind the carbs and is being given. A box that says "failed" invites a second one. */
    @Test
    fun aRefusalToWriteDownTheCarbsOfABolusSaysThatItIsAboutTheCarbs() {
        val text = boxAfter(RemoteCarbEntryResponse(1))
        assertFalse(text, "Response" in text || "failed" in text.lowercase())
        assertTrue(text, "carbs" in text && "not about the bolus" in text)
    }

    /** A bolus that no page of this phone shows, such as one from the watch. "A change" would not say what it was. */
    @Test
    fun aRefusedBolusIsCalledABolus() {
        val words = com.jwoglom.controlx2.presentation.pump.lateRefusal("response.control.InitiateBolusResponse")
        assertTrue(words.title, "bolus" in words.title)
    }
}
