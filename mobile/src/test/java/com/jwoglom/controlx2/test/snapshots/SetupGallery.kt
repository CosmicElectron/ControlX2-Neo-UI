package com.jwoglom.controlx2.test.snapshots

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.PumpCriticalErrorState
import com.jwoglom.controlx2.presentation.components.LinkBlock
import com.jwoglom.controlx2.presentation.components.LinkBlockedBanner
import com.jwoglom.controlx2.presentation.components.NotificationsOffBanner
import com.jwoglom.controlx2.presentation.components.notificationsOffText
import com.jwoglom.controlx2.presentation.components.PumpErrorCard
import com.jwoglom.controlx2.presentation.screens.AppSetup
import com.jwoglom.controlx2.presentation.screens.FirstLaunch
import com.jwoglom.controlx2.presentation.screens.PumpSetup
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage.*
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.setup.PhoneState
import com.jwoglom.controlx2.pump.TandemApp
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.time.Instant

/** First launch, pairing and the app's choices, in every state a user can meet. */
class SetupGallery : GalleryTest() {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val x2 = "tslim X2 ***789" to "AA:BB:CC:00:11:22"

    private fun clean() {
        Prefs(context).prefs().edit().clear().commit()
        Prefs(context).setServiceEnabled(true)
        Prefs(context).setPumpFinderServiceEnabled(true)
        PumpState.resetState(context)
        dataStore.pumpSetupStage.value = WAITING_PUMP_FINDER_INIT
        dataStore.pumpFinderPumps.value = null
        dataStore.setupDeviceName.value = null
        dataStore.setupPairingCodeType.value = null
        dataStore.pumpReadyState.value = null
        dataStore.pumpStillBonded.value = null
        dataStore.pumpCriticalError.value = null
        dataStore.pumpConnected.value = true
        dataStore.globalMaxBolusSettingsResponse.value = null
    }

    private fun pairing(
        name: String,
        stage: PumpSetupStage,
        phone: PhoneState = PhoneState(),
        waited: Int = 0,
        act: ComposeContentTestRule.() -> Unit = {},
        change: () -> Unit = {},
    ) = shoot("setup-$name", act = act) {
        clean()
        dataStore.pumpSetupStage.value = stage
        dataStore.pumpFinderPumps.value = listOf(x2)
        dataStore.setupDeviceName.value = x2.first
        dataStore.setupPairingCodeType.value = PairingCodeType.SHORT_6CHAR
        change()
        return@shoot { PumpSetup(null, { _, _ -> }, phonePreview = phone, waitedPreview = waited) }
    }

    private fun app(name: String, act: ComposeContentTestRule.() -> Unit = {}, change: Prefs.() -> Unit = {}) =
        shoot("setup-app-$name", act = act) {
            clean()
            setUpPreviewState(dataStore)
            Prefs(context).change()
            val screen: @Composable () -> Unit = { AppSetup(sendMessage = { _, _ -> }) }
            return@shoot screen
        }

    private fun error(error: TandemError, linkClosed: Boolean = false) {
        dataStore.pumpCriticalError.value = PumpCriticalErrorState(
            presentation = PumpCriticalErrorClassifier.classify(error, linkClosed),
            firstSeenAt = Instant.now().minusSeconds(20), lastSeenAt = Instant.now(), occurrences = 1,
            errorStage = PUMPX2_PUMP_DISCOVERED,
        )
    }

    @Test fun welcome() = shoot("setup-welcome") { clean(); return@shoot { FirstLaunch(sendMessage = { _, _ -> }) } }

    @Test fun welcomeLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("setup-welcome-large") { clean(); return@shoot { FirstLaunch(sendMessage = { _, _ -> }) } }
    }

    @Test fun permissions() = pairing("permissions", WAITING_PUMP_FINDER_INIT, PhoneState(nearbyAllowed = false, notificationsAllowed = false))
    @Test fun permissionsNotificationsOnly() = pairing("permissions-notifications", WAITING_PUMP_FINDER_INIT, PhoneState(notificationsAllowed = false))
    private val android11 = PhoneState(nearbyAllowed = true, locationNeeded = true, locationAllowed = false, notificationsAllowed = true)
    @Test fun permissionsAndroid11() = pairing("permissions-android11", WAITING_PUMP_FINDER_INIT, android11)
    @Test fun locationOff() = pairing("location-off", PUMP_FINDER_SEARCHING_FOR_PUMPS, android11.copy(locationAllowed = true, locationOn = false))
    @Test fun homeBlocked() = shoot("setup-home-blocked") {
        clean()
        return@shoot {
            Column(Modifier.padding(16.dp).padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LinkBlockedBanner(LinkBlock.BLUETOOTH_OFF, PhoneState(bluetoothOn = false)) { _, _ -> }
                LinkBlockedBanner(LinkBlock.NOT_ALLOWED, PhoneState(nearbyAllowed = false)) { _, _ -> }
                PumpErrorCard(
                    PumpCriticalErrorState(PumpCriticalErrorClassifier.classify(TandemError.PAIRING_CANNOT_BEGIN), Instant.now(), Instant.now(), 1, null),
                    KnownDeviceModel.TSLIM_X2, { _, _ -> },
                )
            }
        }
    }
    private fun notificationsOff(name: String) = shoot("setup-home-$name") {
        clean()
        return@shoot {
            Column(Modifier.padding(16.dp).padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                NotificationsOffBanner(notificationsOffText(asksHere = true, autoApproveSeconds = 0))
                NotificationsOffBanner(notificationsOffText(asksHere = true, autoApproveSeconds = 60))
                NotificationsOffBanner(notificationsOffText(asksHere = false, autoApproveSeconds = 0))
            }
        }
    }
    @Test fun homeNotificationsOff() = notificationsOff("notifications-off")
    @Test fun homeNotificationsOffLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        notificationsOff("notifications-off-large")
    }
    private val withTandemApp = PhoneState(tandemApps = listOf(TandemApp(TandemApp.TSLIM, "t:connect", isForMobi = false)))
    @Test fun helpTandemAppFind() = pairing("help-tandem-app-find", PUMP_FINDER_SEARCHING_FOR_PUMPS, withTandemApp, waited = 90)
    @Test fun helpTandemAppConnect() = pairing("help-tandem-app-connect", PUMPX2_SEARCHING_FOR_PUMP, withTandemApp, waited = 90)
    @Test fun bluetoothOff() = pairing("bluetooth-off", PUMP_FINDER_SEARCHING_FOR_PUMPS, PhoneState(bluetoothOn = false))

    @Test fun find() = pairing("find", PUMP_FINDER_SEARCHING_FOR_PUMPS) { dataStore.pumpFinderPumps.value = null }
    @Test fun findMobi() = pairing("find-mobi", PUMP_FINDER_SEARCHING_FOR_PUMPS, act = { onNodeWithText("Mobi").performClick() }) {
        dataStore.pumpFinderPumps.value = null
    }
    @Test fun findHelp() = pairing("find-help", PUMP_FINDER_SEARCHING_FOR_PUMPS, waited = 60) { dataStore.pumpFinderPumps.value = null }
    @Test fun findStartingHelp() = pairing("find-service-help", WAITING_PUMP_FINDER_INIT, waited = 60) { dataStore.pumpFinderPumps.value = null }
    @Test fun findAgain() = pairing("find-again", PUMP_FINDER_SELECT_PUMP, act = { onNodeWithContentDescription("Back").performClick() })

    @Test fun pickOne() = pairing("pick-one", PUMP_FINDER_SELECT_PUMP)
    @Test fun pickMany() = pairing("pick-many", PUMP_FINDER_SELECT_PUMP) {
        Prefs(context).setPumpFinderPumpMac(x2.second)
        dataStore.pumpFinderPumps.value = listOf(x2, "Tandem Mobi 456" to "AA:BB:CC:00:11:33", "NO NAME" to "AA:BB:CC:00:11:44")
    }

    @Test fun kind() = pairing("kind", PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE) { dataStore.setupPairingCodeType.value = null }
    @Test fun kindAfterRestart() = pairing("kind-after-restart", PUMPX2_WAITING_FOR_PAIRING_CODE) { dataStore.setupPairingCodeType.value = null }

    @Test fun codeEmpty() = pairing("code-empty", PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE)
    @Test fun codePart() = pairing("code-part", PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, act = {
        onNodeWithContentDescription("Pairing code, 6 digits").performTextInput("12a34")
    })
    @Test fun codeProblem() = pairing("code-problem", PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, act = {
        onNodeWithContentDescription("Pairing code, 6 digits").performTextInput("1234")
        onNodeWithText("Pair").performClick()
    })
    @Test fun codeLong() = pairing("code-long", PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, act = {
        onNodeWithContentDescription("Pairing code, 16 letters and numbers").performTextInput("aB3d-Ef5g-H7")
    }) { dataStore.setupPairingCodeType.value = PairingCodeType.LONG_16CHAR }
    @Test fun codeLongLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        pairing("code-long-large", PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, act = {
            onNodeWithContentDescription("Pairing code, 16 letters and numbers").performTextInput("aB3d-Ef5g-H7")
        }) { dataStore.setupPairingCodeType.value = PairingCodeType.LONG_16CHAR }
    }
    @Test fun codeMobi() = pairing("code-mobi", PUMP_FINDER_MOBI_ENTER_PAIRING_CODE) { dataStore.setupDeviceName.value = "Tandem Mobi 456" }
    @Test fun codeNoAnswer() = pairing("code-no-answer", PUMPX2_WAITING_FOR_PAIRING_CODE, act = {
        onNodeWithContentDescription("Pairing code, 6 digits").performTextInput("123456")
        onNodeWithText("Pair").performClick()
        mainClock.advanceTimeBy(13_000)
    })

    @Test fun mobiCharger() = pairing("mobi-charger", PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD) { dataStore.setupDeviceName.value = "Tandem Mobi 456" }
    @Test fun mobiTap() = pairing("mobi-tap", PUMP_FINDER_MOBI_PICK_UP_AND_TAP) { dataStore.setupDeviceName.value = "Tandem Mobi 456" }

    @Test fun connectLooking() = pairing("connect-looking", PUMPX2_SEARCHING_FOR_PUMP)
    @Test fun connectBluetooth() = pairing("connect-bluetooth", PUMPX2_INITIAL_PUMP_CONNECTION)
    @Test fun connectChecking() = pairing("connect-checking", PUMPX2_SENDING_PAIRING_CODE)
    @Test fun connectDropped() = pairing("connect-dropped", PUMPX2_PUMP_DISCONNECTED)
    @Test fun connectHelp() = pairing("connect-help", PUMPX2_SEARCHING_FOR_PUMP, waited = 40)
    @Test fun connectOtherApp() = pairing("connect-other-app", PUMPX2_PUMP_DISCOVERED) { error(TandemError.SHARING_CONNECTION_WITH_TCONNECT_APP) }
    @Test fun connectNotReady() = pairing("connect-not-ready", PUMPX2_SEARCHING_FOR_PUMP) { error(TandemError.PAIRING_CANNOT_BEGIN) }
    @Test fun connectNotReadyMobi() = pairing("connect-not-ready-mobi", PUMPX2_SEARCHING_FOR_PUMP) {
        dataStore.setupDeviceName.value = "Tandem Mobi 456"
        error(TandemError.PAIRING_CANNOT_BEGIN)
    }
    @Test fun connectNewCode() = pairing("connect-new-code", PUMPX2_SEARCHING_FOR_PUMP, act = { onNodeWithText("Enter the new code").performClick() }) { error(TandemError.PAIRING_CANNOT_BEGIN) }
    @Test fun connectQuestionMissed() = pairing("connect-question-missed", PUMPX2_INITIAL_PUMP_CONNECTION) {
        TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET.withExtra("retryAttempt=1, bondState=NONE")
        error(TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET, linkClosed = true)
    }
    @Test fun connectQuestionMissedLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        pairing("connect-question-missed-large", PUMPX2_INITIAL_PUMP_CONNECTION) {
            TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET.withExtra("retryAttempt=1, bondState=NONE")
            error(TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET, linkClosed = true)
        }
    }
    @Test fun stillBonded() = pairing("still-bonded", PUMPX2_SEARCHING_FOR_PUMP) { dataStore.pumpStillBonded.value = "${x2.first}=${x2.second}" }

    @Test fun wrongCode() = pairing("wrong-code", PUMPX2_INVALID_PAIRING_CODE)
    @Test fun connected() = pairing("connected", PUMPX2_PUMP_CONNECTED)
    @Test fun startOver() = pairing("start-over-dialog", PUMPX2_SEARCHING_FOR_PUMP, act = { onNodeWithText("Start over").performClick() })
    @Test fun advanced() = pairing("advanced", PUMP_FINDER_SELECT_PUMP, act = { onNodeWithText("Advanced pairing").performScrollTo().performClick() })
    @Test fun findLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        pairing("find-large", PUMP_FINDER_SEARCHING_FOR_PUMPS) { dataStore.pumpFinderPumps.value = null }
    }

    private fun ComposeContentTestRule.scrollTo(text: String) = onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))

    @Test fun appFresh() = app("fresh")
    @Test fun appUnitMissing() = app("unit-missing", act = { onNodeWithText("Done").performClick() })
    @Test fun appDelivery() = app("delivery-on") { setGlucoseUnit(GlucoseUnit.MMOL); setInsulinDeliveryActions(true) }
    @Test fun appDeliveryScrolled() = app("delivery-on-end", act = { scrollTo("Look for updates") }) {
        setGlucoseUnit(GlucoseUnit.MMOL); setInsulinDeliveryActions(true)
        setBolusConfirmationInsulinThreshold(2.0); setWearBolusAutoApproveTimeoutSeconds(60)
    }
    @Test fun appDeliveryDialog() = app("delivery-dialog", act = { onNodeWithText("Insulin delivery actions").performClick() })
    @Test fun appAskFrom() = app("ask-from-dialog", act = {
        scrollTo("Ask about watch boluses")
        onNodeWithText("Ask about watch boluses").performClick()
        onNodeWithContentDescription("Ask from, units").performTextReplacement("3.5")
    }) { setInsulinDeliveryActions(true); setBolusConfirmationInsulinThreshold(2.0) }
    @Test fun appAskFromProblem() = app("ask-from-problem", act = {
        scrollTo("Ask about watch boluses")
        onNodeWithText("Ask about watch boluses").performClick()
        onNodeWithContentDescription("Ask from, units").performTextReplacement("100")
    }) { setInsulinDeliveryActions(true); setBolusConfirmationInsulinThreshold(2.0) }
    @Test fun appWatchWait() = app("watch-wait-dialog", act = {
        scrollTo("Auto-approve watch boluses")
        onNodeWithText("Auto-approve watch boluses").performClick()
    }) { setInsulinDeliveryActions(true); setWearBolusAutoApproveTimeoutSeconds(60) }
    @Test fun appUpdates() = app("updates-dialog", act = {
        scrollTo("Look for updates")
        onNodeWithText("Look for updates").performClick()
    })
    @Test fun appLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        app("large") { setGlucoseUnit(GlucoseUnit.MMOL); setInsulinDeliveryActions(true) }
    }
}
