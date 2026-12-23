package com.jwoglom.controlx2.pump

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.testutil.NotificationButtons
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** Right after an installation the notification shade may not be able to draw the cards, and Android would end the app for it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CardTrialTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var passed = 0

    private fun pump(asCard: Boolean = cardsAreDrawn(app)) = pumpNotification(app, pumpNotificationContent(app, true, PumpNumbers(1.25, 142, 85), Instant.now()), asCard)
    private fun trial() = CardTrial(app, card = { pump(asCard = true) }, onPassed = { passed++ })
    private fun later(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun onTrial(): Notification? = manager.activeNotifications.firstOrNull { it.id == TRIAL_NOTIFICATION_ID }?.notification

    /** What Android does with a card that it cannot draw, if it does not belong to a foreground service. */
    private fun theShadeFails() = manager.cancel(TRIAL_NOTIFICATION_ID)

    @Before
    fun setUp() {
        Prefs(app).setPumpSetupComplete(true)
        Prefs(app).setPumpModelName("t:slim X2")
        shadowOf(app.getSystemService(Context.POWER_SERVICE) as PowerManager).turnScreenOn(true)
    }

    @After
    fun cleanUp() {
        PhoneBolus.approval = null
    }

    @Suppress("DEPRECATION")
    @Test
    fun untilThenTheNotificationNeedsNothingOfTheAppsFile() {
        val plain = pump()
        assertNull(plain.contentView)
        assertNull(plain.bigContentView)
        assertEquals("1.25 u of insulin on board", plain.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("142 u left in the pump, battery 85 %", plain.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Bolus"), plain.actions.map { it.title })
        rememberThatCardsAreDrawn(app)
        assertNotNull(pump().bigContentView)
        assertNull("the card has its own", pump().actions)
    }

    @Suppress("DEPRECATION")
    @Test
    fun aCardThatStaysHasBeenDrawn() {
        val trial = trial()
        trial.start()
        assertNull("the plain one comes first", onTrial())
        later(CardTrial.FIRST_AFTER_MS)
        assertNotNull(onTrial()!!.bigContentView)
        assertFalse(cardsAreDrawn(app))
        later(CardTrial.DRAWN_WITHIN_MS)
        assertTrue(cardsAreDrawn(app))
        assertNull("it has done its work", onTrial())
        assertEquals(1, passed)
        trial.stop()
    }

    @Test
    fun aCardThatIsThrownAwayIsTriedAgainLater() {
        val trial = trial()
        trial.start()
        repeat(2) {
            later(if (it == 0) CardTrial.FIRST_AFTER_MS else CardTrial.PAUSE_MS)
            assertNotNull(onTrial())
            theShadeFails()
            later(CardTrial.DRAWN_WITHIN_MS)
            assertFalse(cardsAreDrawn(app))
        }
        later(CardTrial.PAUSE_MS)
        assertNull("less often each time", onTrial())
        later(CardTrial.PAUSE_MS)
        assertNotNull(onTrial())
        later(CardTrial.DRAWN_WITHIN_MS)
        assertTrue(cardsAreDrawn(app))
        assertEquals(1, passed)
        trial.stop()
    }

    @Test
    fun withTheScreenOffNothingIsProved() {
        val screen = shadowOf(app.getSystemService(Context.POWER_SERVICE) as PowerManager)
        screen.turnScreenOn(false)
        val trial = trial()
        trial.start()
        later(CardTrial.FIRST_AFTER_MS + CardTrial.DRAWN_WITHIN_MS)
        assertNull(onTrial())
        assertFalse(cardsAreDrawn(app))
        screen.turnScreenOn(true)
        later(CardTrial.PAUSE_MS - CardTrial.DRAWN_WITHIN_MS)
        assertNotNull(onTrial())
        trial.stop()
        assertNull("it goes with the service", onTrial())
    }

    /** Whatever ended the app: it must not go on like that at every start. */
    @Test
    fun anAppThatDoesNotOutliveItsFirstCardGoesBackToPlain() {
        rememberThatCardsAreDrawn(app)
        trial().start()
        assertTrue(cardsAreDrawn(app))
        // The process ends here, without a word.
        trial().start()
        assertFalse(cardsAreDrawn(app))
    }

    @Test
    fun anAppThatRunsOnKeepsItsCards() {
        rememberThatCardsAreDrawn(app)
        trial().start()
        later(CardTrial.DRAWN_WITHIN_MS)
        trial().start()
        assertTrue(cardsAreDrawn(app))
        later(CardTrial.DRAWN_WITHIN_MS)
        val stopped = trial()
        stopped.start()
        stopped.stop()
        trial().start()
        assertTrue("a service that ends in good order is no sign of anything", cardsAreDrawn(app))
    }

    @Test
    fun anotherInstallationProvesItselfAnew() {
        rememberThatCardsAreDrawn(app)
        val before = app.applicationInfo.sourceDir
        app.applicationInfo.sourceDir = "/data/app/~~another==/base.apk"
        try {
            assertFalse(cardsAreDrawn(app))
        } finally {
            app.applicationInfo.sourceDir = before
        }
    }

    /** The question about a bolus from the watch has to be there and has to work, however it looks. */
    @Test
    fun thePlainQuestionAsksTheSame() {
        val request = InitiateBolusRequest(2500, 77, 0, 0, 0, 0, 0, 0)
        fun ask(): Notification {
            PhoneBolus.approval = BolusApproval(request, true, 0, 60, Instant.now())
            BolusNotifier(app) { true }.run { refresh(); stop() }
            return manager.activeNotifications.first { it.id == BOLUS_NOTIFICATION_ID }.notification
        }
        val plain = ask()
        assertEquals("Approve 2.50 units from your watch?", plain.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf("Reject", "Approve 2.50 units"), plain.actions.map { it.title })
        val sends = plain.actions.map { shadowOf(it.actionIntent).savedIntent }
        rememberThatCardsAreDrawn(app)
        val card = NotificationButtons(app, ask())
        for ((button, intent) in listOf("Reject", "Approve").zip(sends)) {
            assertEquals(button, card.intent(button).component, intent.component)
            assertEquals(button, card.intent(button).extras!!.keySet(), intent.extras!!.keySet())
            assertEquals(button, card.intent(button).action, intent.action)
        }
    }
}
