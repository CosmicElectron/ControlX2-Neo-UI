package com.jwoglom.controlx2

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.pump.NightWords
import com.jwoglom.controlx2.pump.nightAlarmNotification
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Whoever taps the alarm of the night is up. Android only opens the app then. See MainActivityMessagesTest for the sandbox. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.for.the.alarm.at.night"])
class NightAlarmTappedTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val memory = context.getSharedPreferences("night_alerts", Context.MODE_PRIVATE)

    @Before
    fun fresh() {
        MessageBusFactory.setInstanceForTesting(RecordingMessageBus())
        dataStore = DataStore()
    }

    @After
    fun close() = MessageBusFactory.setInstanceForTesting(null)

    private fun open(intent: Intent) {
        memory.edit().clear().putString("off", "RINGS").commit()
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        shadowOf(Looper.getMainLooper()).idle()
        activity.pause().stop().destroy()
    }

    /** One test, because Compose lets only one with a rule run in a sandbox. */
    @Test
    fun theTapPutsItAwayAndOpeningTheAppDoesNot() {
        val tap = shadowOf(nightAlarmNotification(context, NightWords("The pump may be off", ""), isSilent = true).contentIntent).savedIntent
        open(tap)
        assertEquals("OVER", memory.getString("off", null))
        open(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
        assertEquals("opened for something else", "RINGS", memory.getString("off", null))
        open(Intent(tap).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertEquals("the tap of another night, kept by Android", "RINGS", memory.getString("off", null))
    }
}
