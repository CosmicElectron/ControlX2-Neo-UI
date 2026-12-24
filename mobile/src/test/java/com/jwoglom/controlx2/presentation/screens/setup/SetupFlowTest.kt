package com.jwoglom.controlx2.presentation.screens.setup

import android.content.Context
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.PumpCriticalErrorState
import com.jwoglom.controlx2.presentation.screens.AppSetup
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.FirstLaunch
import com.jwoglom.controlx2.presentation.screens.PumpSetup
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage.*
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.TimeUnit

/** What is written and sent when the user goes through the setup: the same as before the redesign, in the same order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class SetupFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = Prefs(context)
    private val sent = mutableListOf<Pair<String, String>>()
    private val pump = "tslim X2 ***789" to "AA:BB:CC:00:11:22"

    @Before
    fun clean() {
        prefs.prefs().edit().clear().commit()
        prefs.setServiceEnabled(true)
        prefs.setPumpFinderServiceEnabled(true)
        PumpState.resetState(context)
        dataStore.pumpSetupStage.value = WAITING_PUMP_FINDER_INIT
        dataStore.pumpFinderPumps.value = null
        dataStore.setupDeviceName.value = null
        dataStore.setupPairingCodeType.value = null
        dataStore.pumpReadyState.value = null
        dataStore.pumpStillBonded.value = null
        dataStore.pumpCriticalError.value = null
    }

    private lateinit var window: OnBackPressedDispatcherOwner

    private fun pumpSetup(stage: PumpSetupStage, phone: PhoneState = PhoneState()) {
        dataStore.pumpSetupStage.value = stage
        rule.setContent {
            window = LocalOnBackPressedDispatcherOwner.current!!
            CompositionLocalProvider(LocalInspectionMode provides true) {
                CxPreview { PumpSetup(null, { path, data -> sent += path to String(data) }, phonePreview = phone) }
            }
        }
    }

    private fun appSetup() = rule.setContent {
        CompositionLocalProvider(LocalInspectionMode provides true) {
            CxPreview { AppSetup(sendMessage = { path, data -> sent += path to String(data) }) }
        }
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick()
    private fun scrollTo(text: String) = rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
    private fun code(text: String) = rule.onNodeWithContentDescription("Pairing code", substring = true).performTextInput(text)
    private fun later(ms: Long = 1000) {
        rule.waitForIdle()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
        rule.waitForIdle()
    }

    @Test
    fun agreeingWritesTheSamePreferencesAndStartsTheSearch() {
        prefs.prefs().edit().clear().commit()
        rule.setContent { CxPreview { FirstLaunch(sendMessage = { path, data -> sent += path to String(data) }) } }
        assertFalse(prefs.tosAccepted())
        tap("I understand, continue")
        assertTrue(prefs.tosAccepted() && prefs.serviceEnabled() && prefs.pumpFinderServiceEnabled())
        assertEquals(listOf(MessagePaths.TO_SERVER_START_PUMP_FINDER to ""), sent)
    }

    @Test
    fun aPumpIsPickedItsKindChosenAndItsCodeSent() {
        dataStore.pumpFinderPumps.value = listOf(pump)
        pumpSetup(PUMP_FINDER_SELECT_PUMP)

        tap("t:slim X2 ··789")
        assertEquals(pump.second, prefs.pumpFinderPumpMac())
        assertEquals(pump.first, dataStore.setupDeviceName.value)
        assertEquals(PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE, dataStore.pumpSetupStage.value)

        tap("6 digits")
        assertEquals("SHORT_6CHAR", prefs.pumpFinderPairingCodeType())
        assertEquals(PairingCodeType.SHORT_6CHAR, dataStore.setupPairingCodeType.value)
        assertEquals(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, dataStore.pumpSetupStage.value)

        code("12345")
        tap("Pair")
        rule.onNodeWithText("One digit is missing. The code has 6 digits.").assertExists()
        assertTrue("nothing may be sent for half a code", sent.isEmpty())
        assertEquals(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, dataStore.pumpSetupStage.value)

        code("6")
        tap("Pair")
        assertEquals(WAITING_PUMP_FINDER_CLEANUP, dataStore.pumpSetupStage.value)
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "123456"), sent)
    }

    @Test
    fun theLongCodeKeepsItsCapitals() {
        dataStore.setupPairingCodeType.value = PairingCodeType.LONG_16CHAR
        pumpSetup(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE)
        code("aB3d-Ef5g-H7jK-9mNp")
        tap("Pair")
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "aB3dEf5gH7jK9mNp"), sent)
    }

    @Test
    fun goingBackKeepsThePumpsThatWereFound() {
        dataStore.pumpFinderPumps.value = listOf(pump)
        pumpSetup(PUMP_FINDER_SELECT_PUMP)
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(PUMP_FINDER_SEARCHING_FOR_PUMPS, dataStore.pumpSetupStage.value)
        tap("Show the pump that was found")
        assertEquals(PUMP_FINDER_SELECT_PUMP, dataStore.pumpSetupStage.value)
        rule.onNodeWithText("t:slim X2 ··789").assertExists()
    }

    /** The phone's own gesture goes another way than the arrow. It led from every page to the first one, also out of a running pairing. */
    @Test
    fun theBackGestureTurnsOnePage() {
        fun back() {
            rule.waitForIdle()
            rule.runOnUiThread { window.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
        prefs.setPumpSetupComplete(true)
        dataStore.pumpFinderPumps.value = listOf(pump)
        pumpSetup(PUMP_FINDER_SEARCHING_FOR_PUMPS)
        tap("t:slim X2 ··789")
        tap("6 digits")
        back()
        assertEquals(PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE, dataStore.pumpSetupStage.value)
        back()
        assertEquals(PUMP_FINDER_SELECT_PUMP, dataStore.pumpSetupStage.value)

        rule.runOnUiThread { dataStore.pumpSetupStage.value = PUMPX2_SENDING_PAIRING_CODE }
        rule.waitForIdle()
        back()
        assertEquals(PUMPX2_SENDING_PAIRING_CODE, dataStore.pumpSetupStage.value)
        assertTrue("the first page was not reached on any of these ways", prefs.pumpSetupComplete())
    }

    @Test
    fun aPumpFoundTooEarlyIsShownAllTheSame() {
        dataStore.pumpFinderPumps.value = listOf(pump)
        pumpSetup(PUMP_FINDER_SEARCHING_FOR_PUMPS)
        rule.waitForIdle()
        assertEquals(PUMP_FINDER_SELECT_PUMP, dataStore.pumpSetupStage.value)
    }

    @Test
    fun anEmptySearchAsksOnceWhatWasFound() {
        pumpSetup(PUMP_FINDER_SEARCHING_FOR_PUMPS)
        rule.mainClock.advanceTimeBy(30_000)
        assertEquals(listOf(MessagePaths.TO_SERVER_CHECK_PUMP_FINDER_FOUND_PUMPS to ""), sent)
        // An empty answer arrives as one empty entry and moves the stage. The page keeps searching.
        rule.runOnUiThread {
            dataStore.pumpFinderPumps.value = listOf("" to "")
            dataStore.pumpSetupStage.value = PUMP_FINDER_SELECT_PUMP
        }
        rule.onNodeWithText("Get your pump ready").assertExists()
    }

    @Test
    fun afterARestartTheKindOfCodeIsKnownAgain() {
        prefs.setPumpFinderPairingCodeType("LONG_16CHAR")
        pumpSetup(PUMPX2_WAITING_FOR_PAIRING_CODE)
        rule.onNodeWithContentDescription("Pairing code, 16 letters and numbers").assertExists()
        code("aB3dEf5gH7jK9mNp")
        tap("Pair")
        // The pump is connected already, so the stage waits for its answer.
        assertEquals(PUMPX2_WAITING_FOR_PAIRING_CODE, dataStore.pumpSetupStage.value)
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "aB3dEf5gH7jK9mNp"), sent)
        rule.mainClock.advanceTimeBy(13_000)
        tap("Restart the link")
        assertEquals(MessagePaths.TO_SERVER_FORCE_RELOAD to "", sent.last())
    }

    @Test
    fun aRefusedCodeIsForgottenAndTheSearchStartedAgain() {
        PumpState.setPairingCode(context, "123456")
        pumpSetup(PUMPX2_INVALID_PAIRING_CODE)
        rule.waitForIdle()
        assertEquals("", PumpState.getPairingCode(context))
        tap("Try again")
        assertEquals(listOf(MessagePaths.TO_SERVER_RESTART_PUMP_FINDER to ""), sent)
        rule.onNodeWithText("Restarting the app").assertExists()
    }

    @Test
    fun startingOverAsksFirstThenForgetsThePump() {
        prefs.setPumpFinderPumpMac(pump.second)
        prefs.setPumpFinderPairingCodeType("SHORT_6CHAR")
        prefs.setPumpFinderServiceEnabled(false)
        PumpState.setPairingCode(context, "123456")
        PumpState.setJpakeDerivedSecret(context, "aa")
        dataStore.setupDeviceName.value = pump.first
        pumpSetup(PUMPX2_SEARCHING_FOR_PUMP)

        tap("Start over")
        assertEquals("nothing is forgotten before the yes", pump.second, prefs.pumpFinderPumpMac())
        rule.onAllNodesWithText("Start over")[1].performClick()
        later()
        assertEquals("", prefs.pumpFinderPumpMac())
        assertEquals("", prefs.pumpFinderPairingCodeType())
        assertTrue(prefs.pumpFinderServiceEnabled())
        assertFalse(prefs.pumpSetupComplete())
        assertEquals("", PumpState.getPairingCode(context))
        assertEquals("", PumpState.getJpakeDerivedSecret(context))
        assertEquals(listOf(MessagePaths.TO_SERVER_APP_RELOAD to ""), sent)
    }

    private fun error(error: TandemError, linkClosed: Boolean = false) = PumpCriticalErrorState(
        PumpCriticalErrorClassifier.classify(error, linkClosed), Instant.now(), Instant.now(), 1, PUMPX2_PUMP_DISCOVERED,
    )

    private fun aPumpWhoseCodeIsUsedUp() {
        prefs.setPumpFinderPumpMac(pump.second)
        prefs.setPumpFinderPairingCodeType("SHORT_6CHAR")
        prefs.setPumpFinderServiceEnabled(false)
        PumpState.setPairingCode(context, "123456")
        PumpState.setJpakeDerivedSecret(context, "aa")
        PumpState.setJpakeServerNonce(context, "bb")
        dataStore.setupDeviceName.value = pump.first
        dataStore.pumpCriticalError.value = error(TandemError.PAIRING_CANNOT_BEGIN)
    }

    @Test
    fun aNewCodeIsTypedForTheSamePumpAndTheOldOneIsNeverSentAgain() {
        aPumpWhoseCodeIsUsedUp()
        pumpSetup(PUMPX2_PUMP_DISCONNECTED)
        rule.onNodeWithText("Try again").assertDoesNotExist()
        tap("Enter the new code")
        assertEquals("the service must not find the old code while the new one is typed", "", PumpState.getPairingCode(context))
        assertEquals("", PumpState.getJpakeDerivedSecret(context))
        assertEquals("", PumpState.getJpakeServerNonce(context))

        code("654")
        // The service goes on trying meanwhile. None of that may take the page away.
        listOf(PUMPX2_PUMP_DISCOVERED, PUMPX2_INITIAL_PUMP_CONNECTION, PUMPX2_PUMP_DISCONNECTED).forEach { stage ->
            rule.runOnUiThread {
                dataStore.pumpSetupStage.value = stage
                dataStore.pumpCriticalError.value = error(TandemError.PAIRING_CANNOT_BEGIN)
            }
            rule.onNodeWithContentDescription("Pairing code, 6 digits").assertExists()
            rule.onNodeWithText("Pump isn't ready to pair").assertDoesNotExist()
        }
        code("321")
        assertTrue(sent.isEmpty())
        tap("Pair")
        assertEquals("654321", PumpState.getPairingCode(context))
        assertEquals("the pump stays", pump.second, prefs.pumpFinderPumpMac())
        assertEquals("as with a first pairing, the phone's half of the old one goes", pump.second, prefs.unbondOnNextCommInitMac())
        assertFalse("the restarted service goes straight to this pump", prefs.pumpFinderServiceEnabled())
        assertEquals(listOf(MessagePaths.TO_SERVER_FORCE_RELOAD to ""), sent)
        rule.onNodeWithText("Restarting the app").assertExists()
    }

    @Test
    fun aPumpThatWaitsForTheCodeGetsItWithoutARestart() {
        aPumpWhoseCodeIsUsedUp()
        pumpSetup(PUMPX2_SEARCHING_FOR_PUMP)
        tap("Enter the new code")
        rule.runOnUiThread { dataStore.pumpSetupStage.value = PUMPX2_WAITING_FOR_PAIRING_CODE }
        code("654321")
        tap("Pair")
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "654321"), sent)
        rule.runOnUiThread { dataStore.pumpSetupStage.value = PUMPX2_SENDING_PAIRING_CODE }
        rule.onNodeWithText("The pump checks the code").assertExists()
    }

    @Test
    fun aMobiKeepsItsPinSoRetryIsRight() {
        aPumpWhoseCodeIsUsedUp()
        dataStore.setupDeviceName.value = "Tandem Mobi 456"
        pumpSetup(PUMPX2_PUMP_DISCONNECTED)
        rule.onNodeWithText("Enter the new code").assertDoesNotExist()
        // It has no screen, so nothing may tell the user to open or keep one.
        rule.onNodeWithText("Pairing Code", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Pair Device", substring = true).assertDoesNotExist()
        tap("Try again")
        assertEquals("123456", PumpState.getPairingCode(context))
        assertEquals(listOf(MessagePaths.TO_SERVER_FORCE_RELOAD to ""), sent)
    }

    @Test
    fun aMissedQuestionOfAndroidCanBeAskedForAgain() {
        PumpState.setPairingCode(context, "123456")
        dataStore.setupDeviceName.value = pump.first
        TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET.withExtra("retryAttempt=1, bondState=NONE")
        dataStore.pumpCriticalError.value = error(TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET, linkClosed = true)
        pumpSetup(PUMPX2_INITIAL_PUMP_CONNECTION)
        rule.onNodeWithText("Android's question was missed").assertExists()
        // The app has stopped, so nothing may look as if it was still on its way.
        rule.onNodeWithText("Connect over Bluetooth").assertDoesNotExist()
        rule.onNodeWithText("Enter a new code").assertExists()
        tap("Try again")
        assertEquals(listOf(MessagePaths.TO_SERVER_FORCE_RELOAD to ""), sent)
        assertEquals("the code is still good", "123456", PumpState.getPairingCode(context))
    }

    @Test
    fun theWaysOutOfAPairingLookAlikeAndAreEasyToHit() {
        pumpSetup(PUMPX2_SEARCHING_FOR_PUMP)
        fun bounds(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().size
        assertEquals(bounds("Start over"), bounds("Advanced pairing"))
        assertTrue(bounds("Advanced pairing").height >= with(rule.density) { 48.dp.roundToPx() })
    }

    @Test
    fun permissionsAreAskedTheWayTheyAlwaysWere() {
        pumpSetup(WAITING_PUMP_FINDER_INIT, PhoneState(notificationsAllowed = false))
        tap("Allow")
        tap("Go on without notifications")
        assertEquals(
            listOf(
                MessagePaths.TO_SERVER_START_PUMP_FINDER to "",
                MessagePaths.TO_SERVER_START_PUMP_FINDER to "skip_notif_permission",
            ),
            sent,
        )
        rule.onNodeWithText("Get your pump ready").assertExists()
    }

    @Test
    fun thePairedPageHasNoWayBackIntoAnError() {
        dataStore.setupDeviceName.value = pump.first
        pumpSetup(PUMPX2_PUMP_CONNECTED)
        rule.onNodeWithText("Paired with t:slim X2 ··789").assertExists()
        rule.onNodeWithContentDescription("Back").assertDoesNotExist()
        assertFalse(prefs.pumpSetupComplete())
        tap("Continue")
        assertTrue(prefs.pumpSetupComplete())
    }

    @Test
    fun anOldPairingInAndroidIsExplained() {
        dataStore.pumpStillBonded.value = "${pump.first}=${pump.second}"
        pumpSetup(PUMPX2_SEARCHING_FOR_PUMP)
        rule.onNodeWithText("Android still has an old pairing").assertExists()
        tap("I removed it, try again")
        assertEquals(listOf(MessagePaths.TO_SERVER_FORCE_RELOAD to ""), sent)
    }

    @Test
    fun theSetupIsOnlyDoneWithAGlucoseUnit() {
        appSetup()
        tap("Done")
        assertFalse(prefs.appSetupComplete())
        assertTrue(sent.isEmpty())

        tap("mmol/L")
        assertEquals(GlucoseUnit.MMOL, prefs.glucoseUnit())
        assertEquals(GlucoseUnit.MMOL, dataStore.glucoseUnitPreference.value)
        tap("Done")
        assertTrue(prefs.appSetupComplete())
        assertEquals(
            listOf(
                MessagePaths.TO_CLIENT_GLUCOSE_UNIT to "MMOL",
                MessagePaths.TO_SERVER_REFRESH_HISTORY_LOG_SYNC to "",
                MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS to "",
            ),
            sent,
        )
    }

    @Test
    fun leavingTheAppsChoicesDoesNotUndoTheSetup() {
        prefs.setAppSetupComplete(true)
        appSetup()
        rule.onNodeWithContentDescription("Back").performClick()
        assertTrue(prefs.appSetupComplete())
    }

    @Test
    fun insulinDeliveryNeedsAYesAndEndsWithARestart() {
        appSetup()
        assertFalse(prefs.insulinDeliveryActions())
        tap("Insulin delivery actions")
        rule.onNodeWithText("The pump will beep when a bolus command is sent.").assertExists()
        assertFalse("the switch alone changes nothing", prefs.insulinDeliveryActions())
        tap("Keep it off")
        assertFalse(prefs.insulinDeliveryActions())

        tap("Insulin delivery actions")
        tap("Allow insulin delivery")
        assertTrue(prefs.insulinDeliveryActions())
        later()
        assertEquals(listOf(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS to ""), sent)

        tap("Insulin delivery actions")
        assertFalse(prefs.insulinDeliveryActions())
        later()
        assertEquals(MessagePaths.TO_SERVER_APP_RELOAD to "", sent.last())
    }

    @Test
    fun onlyAReadableAmountIsSaved() {
        prefs.setInsulinDeliveryActions(true)
        prefs.setBolusConfirmationInsulinThreshold(2.0)
        appSetup()
        rule.onNodeWithText("Ask again before a bolus").assertDoesNotExist()
        scrollTo("Ask about watch boluses")
        tap("Ask about watch boluses")
        val field = rule.onNodeWithContentDescription("Ask from, units")
        field.performTextReplacement("100")
        tap("Save")
        assertEquals(2.0, prefs.bolusConfirmationInsulinThreshold(), 0.0)
        field.performTextReplacement("3.5")
        tap("Save")
        assertEquals(3.5, prefs.bolusConfirmationInsulinThreshold(), 0.0)
        tap("Ask about watch boluses")
        tap("Every bolus")
        tap("Save")
        assertEquals(0.0, prefs.bolusConfirmationInsulinThreshold(), 0.0)
    }

    @Test
    fun aPairingIsOnlyBroughtInWhenItIsWhole() {
        assertEquals("This is not a pairing copied from ControlX2.", pairingProblem("hello"))
        assertTrue(pairingProblem("""{"pairingCode":"123456"}""")!!.contains("jpakeDerivedSecret"))
        PumpState.setPairingCode(context, "123456")
        PumpState.setJpakeDerivedSecret(context, "aa")
        PumpState.setJpakeServerNonce(context, "bb")
        PumpState.setSavedBluetoothMAC(context, pump.second)
        assertNull(pairingProblem(PumpState.exportState(context)))
    }
}
