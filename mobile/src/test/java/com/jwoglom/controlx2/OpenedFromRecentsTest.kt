package com.jwoglom.controlx2

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Android keeps the intent an app was started with, and starts it with the same one again when it is opened from the list
 * of recent apps, hours later. The numbers in it were for that one time. See MainActivityMessagesTest for the sandbox.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.for.the.recent.apps"])
class OpenedFromRecentsTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var activity: ActivityController<MainActivity>? = null
    private val link = Intent(Intent.ACTION_VIEW, Uri.parse("com_jwoglom_controlx2://controlx2/bolus?units=4"))

    @Before
    fun fresh() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(context).apply { setTosAccepted(true); setServiceEnabled(true); setPumpSetupComplete(true); setAppSetupComplete(true) }
        MessageBusFactory.setInstanceForTesting(RecordingMessageBus())
        dataStore = DataStore()
        PhoneBolus.session.close()
    }

    @After
    fun close() {
        activity?.pause()?.stop()?.destroy()
        MessageBusFactory.setInstanceForTesting(null)
    }

    private fun openWith(intent: Intent, kept: Bundle? = null) {
        activity = Robolectric.buildActivity(MainActivity::class.java, intent).also { if (kept == null) it.setup() else it.setup(kept) }
        repeat(20) {
            rule.mainClock.advanceTimeBy(100)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
    }

    /** One test, because Compose lets only one with a rule run in a sandbox. */
    @Test
    fun theDoseOfALinkCountsOnce() {
        openWith(link)
        assertEquals("the link itself fills it in", "4", PhoneBolus.session.input.units)
        PhoneBolus.session.close() // the page was closed
        val kept = Bundle()
        activity!!.pause().stop().saveInstanceState(kept).destroy()

        openWith(link, kept)
        val madeAgain = PhoneBolus.session.input
        PhoneBolus.session.close()
        activity!!.pause().stop().destroy()

        openWith(Intent(link).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertEquals("made again by Android, opened from the recent apps", listOf("", ""), listOf(madeAgain.units, PhoneBolus.session.input.units))
    }
}
