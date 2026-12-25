package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.LocalOwnerCheck
import com.jwoglom.controlx2.presentation.pump.OwnerCheck
import com.jwoglom.controlx2.presentation.pump.OwnerText
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.pump.PhoneOwnerCheck
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.setup.InsulinDeliveryOptions
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.DoseChange
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.testutil.FakeOwnerCheck
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/** The finger is the last thing before a bolus of this phone goes to the pump, and it is for that bolus only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusOwnerCheckTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Double>()
    private var time = Instant.parse("2027-03-01T10:00:00Z")

    private val port = object : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() {}
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) { sent += order.units }
        override fun cancel(bolusId: Int) {}
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting() = true
    }

    private val gate = BolusGate(connected = true, deliveryActions = true)
    private val session = BolusSession(MainScope(), port, now = { time }) {}
    private var isThere by mutableStateOf(true)
    private var orientation by mutableStateOf(Configuration.ORIENTATION_PORTRAIT)
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private class Life : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private lateinit var life: Life

    private val line = object : PhoneBolus.Line {
        override fun isConnected() = true
        override fun send(type: SendType, messages: List<Message>) {}
        override fun requestBolus(request: InitiateBolusRequest) {}
        override fun forgetRequest(bolusId: Int) {}
    }

    @After
    fun cleanUp() {
        PhoneBolus.disconnect(line)
        PhoneBolus.approval = null
        Prefs(context).prefs().edit().clear().commit()
    }

    private fun snapshot(iob: Long, glucose: Int = 130) = BolusCalcDataSnapshotResponse(false, glucose, iob, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true)

    /** Up to the question "Deliver this bolus?", with the pump's permission. */
    private fun question(check: OwnerCheck?, input: BolusInput = BolusInput(carbs = "45"), withHost: Boolean = false) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(input)
        answers()
        rule.runOnUiThread { life = Life().apply { registry.currentState = Lifecycle.State.RESUMED } }
        rule.setContent {
            if (isThere) CxPreview(dark = true) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides life,
                    LocalConfiguration provides Configuration(LocalConfiguration.current).also { it.orientation = orientation },
                ) {
                    BolusScreen(session, onClose = {}, openSettings = {}, gate = gate, ownerCheck = check)
                    if (withHost) BolusApprovalHost()
                }
            }
        }
        askOnce()
    }

    private fun answers() {
        session.onPumpMessage(snapshot(0))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }

    private fun askOnce() {
        rule.runOnIdle {
            session.deliver(session.plan(GlucoseUnit.MMOL, gate))
            session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        }
        rule.waitForIdle()
    }

    private fun yes() {
        rule.onNodeWithText("Deliver 5.06 units").performClick()
        rule.waitForIdle()
    }

    private fun FakeOwnerCheck.says(yes: Boolean) {
        rule.runOnIdle { answer(yes) }
        rule.waitForIdle()
    }

    private fun theQuestionStands() {
        assertTrue(session.flow.stage.toString(), (session.flow.stage as? BolusStage.Confirming)?.permission is BolusPermission.Granted)
        rule.onNodeWithText("Deliver this bolus?").assertIsDisplayed()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aYesSendsExactlyWhatStoodOnTheSheet() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        assertEquals(listOf("Deliver 5.06 u"), check.titles)
        assertTrue("nothing goes out while the sheet is open", sent.isEmpty())
        check.says(true)
        assertEquals(listOf(5.06), sent)
        assertEquals("once is enough", 1, check.titles.size)
        rule.onNodeWithText("Sending to the pump").assertIsDisplayed()
        rule.onNodeWithText("Approve", substring = true).assertDoesNotExist()
    }

    @Test
    fun aNoLeavesThePageAsItWas() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        check.says(false)
        theQuestionStands()
        yes()
        check.says(true)
        assertEquals("and it can be tried again", listOf(5.06), sent)
    }

    @Test
    fun withoutTheSwitchNobodyIsAsked() {
        question(null)
        yes()
        assertEquals(listOf(5.06), sent)
    }

    @Test
    fun tappingTwiceIsOneSheetAndOneBolus() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        yes()
        assertEquals(1, check.titles.size)
        check.says(true)
        assertEquals(listOf(5.06), sent)
        assertEquals(1, check.mostAtOnce)
    }

    @Test
    fun insulinGivenMeanwhileTakesTheSheetAway() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.runOnIdle { session.onPumpMessage(snapshot(2000)) }
        rule.waitForIdle()
        assertFalse(check.isOpen)
        assertEquals(1, check.takenAway)
        assertTrue(sent.isEmpty())
        assertEquals(BolusStage.Editing, session.flow.stage)
        assertEquals(DoseChange.Why.OTHER_INSULIN, session.flow.change?.why)
    }

    /** The sheet needs some tenths of a second to go. A finger on its way to it must not change the form that lies below, nor give the go for something new. */
    @Test
    fun aFingerMeantForTheSheetReachesNothingBelowIt() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { session.onPumpMessage(snapshot(0, glucose = 180)); Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(800)
        assertFalse(check.isOpen)
        assertEquals(BolusStage.Editing, session.flow.stage)
        val correct = rule.onNodeWithText("Correct down to target")
        correct.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("on its way to the sheet", 0, session.declined.size)
        rule.mainClock.advanceTimeBy(300)
        correct.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("a moment later it counts", 1, session.declined.size)
    }

    /** A typed dose stands when other insulin is given. The sheet goes, "Deliver" lies where the finger was meant to go, and the card says something new. */
    @Test
    fun aFingerMeantForTheSheetDoesNotAskForTheNextOne() {
        val check = FakeOwnerCheck()
        question(check, BolusInput(units = "1.5"))
        val deliver = rule.onNodeWithText("Deliver 1.50 units")
        rule.mainClock.advanceTimeBy(1000)
        deliver.performClick()
        rule.waitForIdle()
        assertTrue(check.isOpen)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { session.onPumpMessage(snapshot(2000)); Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(800)
        assertFalse(check.isOpen)
        assertTrue(session.flow.stage is BolusStage.Confirming)
        deliver.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("on its way to the sheet", 1, check.titles.size)
        rule.mainClock.advanceTimeBy(300)
        deliver.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("a moment later it counts", 2, check.titles.size)
        assertTrue(sent.isEmpty())
    }

    /** The pump tells of the same bolus twice: by its number, and a moment later by what is on board. The sheet is still on its way out then. */
    @Test
    fun insulinThatIsHeardOfTwiceDoesNotShortenTheTimeOfTheSheet() {
        val check = FakeOwnerCheck()
        question(check, BolusInput(units = "1.5"))
        val deliver = rule.onNodeWithText("Deliver 1.50 units")
        rule.mainClock.advanceTimeBy(1000)
        deliver.performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun hears(iob: Long) = rule.runOnUiThread { session.onPumpMessage(snapshot(iob)); Snapshot.sendApplyNotifications() }
        hears(2000)
        rule.mainClock.advanceTimeBy(200)
        assertFalse(check.isOpen)
        hears(4000)
        rule.mainClock.advanceTimeBy(600)
        deliver.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("on its way to the sheet", 1, check.titles.size)
        rule.mainClock.advanceTimeBy(500)
        deliver.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("a moment later it counts", 2, check.titles.size)
    }

    /** The question stands, and "Deliver" has moved to another place. */
    @Test
    fun aFingerMeantForTheSheetDoesNotAskForTheNextOneOnATurnedPhone() {
        val check = FakeOwnerCheck()
        question(check)
        rule.mainClock.advanceTimeBy(1000)
        yes()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { orientation = Configuration.ORIENTATION_LANDSCAPE; Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(800)
        assertFalse(check.isOpen)
        val deliver = rule.onNodeWithText("Deliver 5.06 units")
        deliver.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("on its way to the sheet", 1, check.titles.size)
        rule.mainClock.advanceTimeBy(300)
        deliver.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("a moment later it counts", 2, check.titles.size)
    }

    /** While the sheet is open the watch asks for a bolus of its own. That question lies below the sheet, and "Approve" gives insulin without a finger. */
    @Test
    fun aFingerMeantForTheSheetDoesNotApproveABolusOfTheWatch() {
        val check = FakeOwnerCheck()
        PhoneBolus.connect(context, line)
        question(check, withHost = true)
        yes()
        rule.runOnIdle { PhoneBolus.approval = BolusApproval(InitiateBolusRequest(6000, 78, 0, 0, 0, 0, 0, 0), true, 0, 60) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2000)
        assertTrue(check.isOpen)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { session.onPumpMessage(snapshot(0, glucose = 180)); Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(200)
        assertFalse(check.isOpen)
        val approve = rule.onNodeWithText("Approve 6.00 units")
        approve.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("on its way to the sheet", 0, answered.size)
        rule.mainClock.advanceTimeBy(1000)
        approve.performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals("a moment later it counts", 1, answered.size)
    }

    /** Both in the same moment: the page has not been drawn anew, and the sheet says yes. */
    @Test
    fun aYesToWhatHasJustChangedCountsForNothing() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.runOnIdle {
            session.onPumpMessage(snapshot(2000))
            if (check.isOpen) check.answer(true)
        }
        rule.waitForIdle()
        assertTrue(sent.isEmpty())
    }

    /** The user goes back and types on, and the old sheet says yes to the old dose. */
    @Test
    fun aYesDoesNotCountForTheNextQuestion() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.runOnIdle {
            session.flow.backToEditing()
            answers()
            session.deliver(session.plan(GlucoseUnit.MMOL, gate))
            session.onPumpMessage(BolusPermissionResponse(0, 78, 0))
            if (check.isOpen) check.answer(true)
        }
        rule.waitForIdle()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aCalculationThatHasBecomeTooOldIsNotSent() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        time = time.plusSeconds(61)
        check.says(true)
        assertTrue(sent.isEmpty())
        assertEquals("back to the form, as without a finger", BolusStage.Editing, session.flow.stage)
        rule.onNodeWithText("The question ran out. Nothing was sent.").assertIsDisplayed()
    }

    @Test
    fun aTurnedPhoneClosesTheSheet() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.runOnIdle { orientation = Configuration.ORIENTATION_LANDSCAPE }
        rule.waitForIdle()
        assertFalse(check.isOpen)
        theQuestionStands()
    }

    @Test
    fun anAppSentToTheBackClosesTheSheet() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.runOnUiThread { life.registry.currentState = Lifecycle.State.CREATED }
        rule.waitForIdle()
        assertFalse(check.isOpen)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aPageThatIsTakenAwayTakesTheSheetWithIt() {
        val check = FakeOwnerCheck()
        question(check)
        yes()
        rule.runOnIdle { isThere = false }
        rule.waitForIdle()
        assertFalse(check.isOpen)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aPhoneThatLostItsScreenLockSaysSoAndSendsNothing() {
        val check = FakeOwnerCheck(OwnerCheck.State.NO_SCREEN_LOCK, says = true)
        question(check)
        rule.onNodeWithText(OwnerText.NO_LOCK).assertDoesNotExist()
        yes()
        rule.onNodeWithText(OwnerText.NO_LOCK).assertIsDisplayed()
        assertTrue(sent.isEmpty())
        assertTrue(check.titles.isEmpty())
    }

    // --- The question without its page ----------------------------------------------------------------------------------------------

    private fun host(fromWatch: Boolean, check: OwnerCheck) {
        Prefs(context).setOwnerCheckBeforeBolus(true)
        PhoneBolus.connect(context, line)
        PhoneBolus.approval = BolusApproval(InitiateBolusRequest(2000, 5, 0, 0, 0, 0, 0, 0), fromWatch, 0, 60)
        rule.setContent { CxPreview(dark = true) { CompositionLocalProvider(LocalOwnerCheck provides check) { BolusApprovalHost() } } }
        rule.onNodeWithText("Approve 2.00 units").performClick()
        rule.waitForIdle()
    }

    private val answered: List<Intent> get() = shadowOf(context).broadcastIntents.filter { it.getStringExtra("action") == "INITIATE" }

    @Test
    fun aBolusOfTheWatchNeedsNoFinger() {
        val check = FakeOwnerCheck()
        host(fromWatch = true, check)
        assertTrue(check.titles.isEmpty())
        assertEquals(1, answered.size)
    }

    @Test
    fun aBolusOfThisPhoneNeedsItAlsoWithoutItsPage() {
        val check = FakeOwnerCheck()
        host(fromWatch = false, check)
        assertEquals(listOf("Deliver 2.00 u"), check.titles)
        assertTrue(answered.isEmpty())
        check.says(true)
        assertEquals(1, answered.size)
    }

    @Test
    fun theNotificationCannotAskForAFingerSoItDoesNotAsk() {
        PhoneBolus.connect(context, line)
        PhoneBolus.isInSight = false
        val own = BolusApproval(InitiateBolusRequest(2000, 5, 0, 0, 0, 0, 0, 0), false, 0, 60)
        val watch = BolusApproval(InitiateBolusRequest(2000, 6, 0, 0, 0, 0, 0, 0), true, 0, 60)
        assertTrue(PhoneBolus.asksInNotification(own))
        Prefs(context).setOwnerCheckBeforeBolus(true)
        assertFalse(PhoneBolus.asksInNotification(own))
        assertTrue(PhoneBolus.asksInNotification(watch))
    }

    // --- The switch -----------------------------------------------------------------------------------------------------------------

    private val switch get() = rule.onNode(hasText(OwnerText.TITLE) and isToggleable())
    private val isOn get() = Prefs(context).ownerCheckBeforeBolus()

    private fun options(check: OwnerCheck) {
        Prefs(context).setInsulinDeliveryActions(true)
        rule.setContent { CxPreview { CompositionLocalProvider(LocalOwnerCheck provides check) { InsulinDeliveryOptions { _, _ -> } } } }
        rule.waitForIdle()
    }

    @Test
    fun switchingItOffAsksForTheFingerToo() {
        assertFalse("it is off until somebody wants it", isOn)
        val check = FakeOwnerCheck()
        options(check)
        switch.performClick()
        rule.waitForIdle()
        assertTrue(isOn)
        assertTrue(check.titles.isEmpty())
        switch.performClick()
        rule.waitForIdle()
        check.says(false)
        assertTrue(isOn)
        switch.performClick()
        rule.waitForIdle()
        check.says(true)
        assertFalse(isOn)
    }

    @Test
    fun withoutAScreenLockItCannotBeSwitchedOn() {
        options(FakeOwnerCheck(OwnerCheck.State.NO_SCREEN_LOCK))
        rule.onNodeWithText(OwnerText.NO_LOCK, useUnmergedTree = true).assertExists()
        switch.assertIsNotEnabled()
    }

    @Test
    fun whoTookTheScreenLockAwayIsNotLockedOutOfTheSwitch() {
        Prefs(context).setOwnerCheckBeforeBolus(true)
        options(FakeOwnerCheck(OwnerCheck.State.NO_SCREEN_LOCK))
        switch.assertIsEnabled()
        switch.performClick()
        rule.waitForIdle()
        assertFalse(isOn)
    }

    @Test
    fun anOldAndroidDoesNotOfferIt() {
        options(FakeOwnerCheck(OwnerCheck.State.NOT_ON_THIS_PHONE))
        rule.onNodeWithText(OwnerText.TITLE).assertDoesNotExist()
    }

    @Test
    fun thePhoneIsAskedForItsScreenLock() {
        val check = PhoneOwnerCheck(context)
        assertEquals(OwnerCheck.State.NO_SCREEN_LOCK, check.state)
        assertFalse(runBlocking { check.isOwner("Deliver 1.00 u") })
        shadowOf(context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).setIsDeviceSecure(true)
        assertEquals(OwnerCheck.State.READY, check.state)
    }

    @Test
    @Config(sdk = [29])
    fun beforeAndroidElevenThereIsNoSuchSheet() {
        shadowOf(context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).setIsDeviceSecure(true)
        assertEquals(OwnerCheck.State.NOT_ON_THIS_PHONE, PhoneOwnerCheck(context).state)
    }
}
