package com.jwoglom.controlx2.presentation.screens

import android.app.Activity
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.components.PumpErrorCard
import com.jwoglom.controlx2.presentation.components.ServiceDisabledMessage
import com.jwoglom.controlx2.presentation.components.isWorthShowing
import com.jwoglom.controlx2.presentation.components.openBluetoothSettings
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.screens.setup.AdvancedLink
import com.jwoglom.controlx2.presentation.screens.setup.AdvancedPairing
import com.jwoglom.controlx2.presentation.screens.setup.BackTo
import com.jwoglom.controlx2.presentation.screens.setup.CodeEntry
import com.jwoglom.controlx2.presentation.screens.setup.HelpBanner
import com.jwoglom.controlx2.presentation.screens.setup.PermissionsButtons
import com.jwoglom.controlx2.presentation.screens.setup.PhoneState
import com.jwoglom.controlx2.presentation.screens.setup.SetupPage
import com.jwoglom.controlx2.presentation.screens.setup.WaitingFor
import com.jwoglom.controlx2.presentation.screens.setup.WizardPage
import com.jwoglom.controlx2.presentation.screens.setup.afterSaving
import com.jwoglom.controlx2.presentation.screens.setup.backTo
import com.jwoglom.controlx2.presentation.screens.setup.bluetoothOffPage
import com.jwoglom.controlx2.presentation.screens.setup.cleanCode
import com.jwoglom.controlx2.presentation.screens.setup.clipboardText
import com.jwoglom.controlx2.presentation.screens.setup.codeFromClipboard
import com.jwoglom.controlx2.presentation.screens.setup.codeKindPage
import com.jwoglom.controlx2.presentation.screens.setup.codePage
import com.jwoglom.controlx2.presentation.screens.setup.codeProblem
import com.jwoglom.controlx2.presentation.screens.setup.connectPage
import com.jwoglom.controlx2.presentation.screens.setup.connectProgress
import com.jwoglom.controlx2.presentation.screens.setup.connectedPage
import com.jwoglom.controlx2.presentation.screens.setup.findPage
import com.jwoglom.controlx2.presentation.screens.setup.helpFor
import com.jwoglom.controlx2.presentation.screens.setup.isBondedInAndroid
import com.jwoglom.controlx2.presentation.screens.setup.mobiChargerPage
import com.jwoglom.controlx2.presentation.screens.setup.mobiTapPage
import com.jwoglom.controlx2.presentation.screens.setup.openAppSettings
import com.jwoglom.controlx2.presentation.screens.setup.openLocationSettings
import com.jwoglom.controlx2.presentation.screens.setup.permissionsPage
import com.jwoglom.controlx2.presentation.screens.setup.pickPage
import com.jwoglom.controlx2.presentation.screens.setup.realPumps
import com.jwoglom.controlx2.presentation.screens.setup.rememberPhoneState
import com.jwoglom.controlx2.presentation.screens.setup.savedCodeKind
import com.jwoglom.controlx2.presentation.screens.setup.setupPage
import com.jwoglom.controlx2.presentation.screens.setup.stillBondedPage
import com.jwoglom.controlx2.presentation.screens.setup.waitingFor
import com.jwoglom.controlx2.presentation.screens.setup.words
import com.jwoglom.controlx2.presentation.screens.setup.wrongCodePage
import com.jwoglom.controlx2.pump.ErrorAction
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.pump.pairing.PairingCodeEntry
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.shared.util.prettyPumpName
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.builders.PumpChallengeRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/** How long the pump service gets to do something with a code given to a pump that is connected already. */
private const val CODE_REACTION_MS = 12_000L

/** A restart takes about a second. When the page is still here after this, it has not happened. */
private const val RESTART_MS = 8_000L

/** Forgets the pump and its code on this phone, then restarts the app, which looks for pumps again. */
private fun startOver(context: Context, sendMessage: (String, ByteArray) -> Unit) {
    Prefs(context).setPumpSetupComplete(false)
    Prefs(context).setPumpFinderPumpMac("")
    Prefs(context).setPumpFinderPairingCodeType("")
    Prefs(context).setPumpFinderServiceEnabled(true)
    PumpState.setPairingCode(context, "")
    PumpState.setJpakeDerivedSecret(context, "")
    PumpState.setJpakeServerNonce(context, "")
    PumpState.setSavedBluetoothMAC(context, "")
    afterSaving.launch {
        delay(500)
        sendMessage(MessagePaths.TO_SERVER_APP_RELOAD, "".toByteArray())
    }
}

/**
 * Pairs the pump. The services move [PumpSetupStage] on with their messages. This page shows what a stage means to the
 * user (see `setup/PairingSteps.kt`), and the user's answers go back the same way as ever.
 *
 * @param phonePreview for pictures: what Android allows
 * @param waitedPreview for pictures: how long the app has been waiting
 */
@Composable
fun PumpSetup(
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
) = PumpSetup(navController, sendMessage, phonePreview = null)

@Composable
internal fun PumpSetup(
    navController: NavHostController?,
    sendMessage: (String, ByteArray) -> Unit,
    phonePreview: PhoneState?,
    waitedPreview: Int = 0,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current

    val stage = ds.pumpSetupStage.observeAsState().value ?: PumpSetupStage.WAITING_PUMP_FINDER_INIT
    val foundPumps by ds.pumpFinderPumps.observeAsState()
    val deviceName by ds.setupDeviceName.observeAsState()
    val readyState by ds.pumpReadyState.observeAsState()
    val chosenKind by ds.setupPairingCodeType.observeAsState()
    val stillBonded by ds.pumpStillBonded.observeAsState()
    val error by ds.pumpCriticalError.observeAsState()
    intervalOf(5) // an error can become worth showing with time alone

    val phone = phonePreview ?: rememberPhoneState()
    val pumps = remember(foundPumps) { realPumps(foundPumps) }
    val mobi = deviceName?.let(::determinePumpModel) == KnownDeviceModel.MOBI
    val pumpName = deviceName?.takeIf { it.isNotBlank() && it != "null" }?.let(::prettyPumpName)

    var goOnWithoutNotifications by rememberSaveable { mutableStateOf(false) }
    var askKindAgain by rememberSaveable { mutableStateOf(false) }
    var lookedBack by rememberSaveable { mutableStateOf(false) }
    var showMobiSteps by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var typesNewCode by rememberSaveable { mutableStateOf(false) }
    var askingStartOver by remember { mutableStateOf(false) }

    // After a restart only the preference still knows which kind of code the pump shows.
    val kind = if (stage == PumpSetupStage.PUMP_FINDER_MOBI_ENTER_PAIRING_CODE) PairingCodeType.SHORT_6CHAR
    else chosenKind ?: remember(stage) { savedCodeKind(Prefs(context).pumpFinderPairingCodeType()) }

    val page = setupPage(
        stage = stage,
        phone = phone,
        wentOnWithoutNotifications = goOnWithoutNotifications,
        pumpsFound = pumps.isNotEmpty(),
        kind = kind.takeUnless { askKindAgain },
        stillBonded = stillBonded != null,
        looksForAnyPump = Prefs(context).pumpFinderServiceEnabled(),
        typesNewCode = typesNewCode,
    )

    var code by remember { mutableStateOf(PumpState.getPairingCode(context).orEmpty()) }
    var codeIsOld by remember { mutableStateOf(code.isNotEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var codeGiven by remember { mutableStateOf(false) }
    var noAnswer by remember { mutableStateOf(false) }
    var stillThere by remember { mutableStateOf(false) }

    // Pumps that were found before this page listened, or before the search was announced, count as well.
    LaunchedEffect(stage, pumps.isNotEmpty(), lookedBack) {
        if (stage == PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS && pumps.isNotEmpty() && !lookedBack) {
            ds.pumpSetupStage.value = stage.nextStage(PumpSetupStage.PUMP_FINDER_SELECT_PUMP)
        }
    }
    val listening = stage == PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS && pumps.isEmpty() && page == SetupPage.FIND
    LaunchedEffect(listening) {
        if (listening && !lookedBack) {
            delay(4_000)
            sendMessage(MessagePaths.TO_SERVER_CHECK_PUMP_FINDER_FOUND_PUMPS, "".toByteArray())
        }
    }

    LaunchedEffect(stage) {
        if (stage == PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE) {
            code = ""
            codeIsOld = false
            PumpState.setPairingCode(context, "")
        }
        problem = null
        codeGiven = false
        noAnswer = false
    }
    LaunchedEffect(codeGiven) {
        if (codeGiven) {
            delay(CODE_REACTION_MS)
            codeGiven = false
            noAnswer = true
        }
    }

    MobiFollowsThePump(stage, readyState?.let { Triple(it.shouldPlaceOnChargingPad(), it.shouldPickUpAndTap(), it.shouldEnterPinCode()) }) { next, pin ->
        if (pin) {
            Prefs(context).setPumpFinderPairingCodeType(PairingCodeType.SHORT_6CHAR.label)
            ds.setupPairingCodeType.value = PairingCodeType.SHORT_6CHAR
        }
        ds.pumpSetupStage.value = ds.pumpSetupStage.value?.nextStage(next)
    }

    val waiting = waitingFor(page, stage)
    var waited by remember { mutableStateOf(waitedPreview) }
    LaunchedEffect(waiting) {
        waited = waitedPreview
        while (waiting != null) {
            delay(1000)
            waited += 1
        }
    }

    // Which button has asked for a restart. It shows that until the app is gone.
    var restarting by remember { mutableStateOf<String?>(null) }
    var restartFailed by remember { mutableStateOf(false) }
    LaunchedEffect(restarting) {
        if (restarting != null) {
            restartFailed = false
            delay(RESTART_MS)
            restarting = null
            restartFailed = true
        }
    }
    fun restart(why: String, path: String) {
        restarting = why
        sendMessage(path, "".toByteArray())
    }

    /** The code before is of no use any more. It is forgotten at once, so that the service cannot send it meanwhile. */
    fun enterNewCode() {
        PairingCodeEntry.forget(context)
        code = ""
        codeIsOld = false
        problem = null
        ds.pumpCriticalError.value = null
        typesNewCode = true
    }

    fun chooseKind(choice: PairingCodeType) {
        if (choice != kind) {
            code = ""
            codeIsOld = false
        }
        askKindAgain = false
        Prefs(context).setPumpFinderPairingCodeType(choice.label)
        ds.setupPairingCodeType.value = choice
        ds.pumpSetupStage.value = ds.pumpSetupStage.value?.nextStage(PumpSetupStage.PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE)
    }

    fun pair() {
        val type = kind ?: return
        problem = codeProblem(code, type)
        if (problem != null || codeGiven) return
        try {
            val checked = PumpChallengeRequestBuilder.processPairingCode(code, type)
            if (typesNewCode && stage != PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE) {
                // The pump is not waiting for it on an open line. The restarted app begins as for a first pairing, with this
                // code and the pump picked before.
                PairingCodeEntry.save(context, checked)
                Prefs(context).setUnbondOnNextCommInitMac(Prefs(context).pumpFinderPumpMac())
                restart("new-code", MessagePaths.TO_SERVER_FORCE_RELOAD)
                return
            }
            if (stage == PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE) {
                noAnswer = false
                codeGiven = true
                typesNewCode = false
            } else {
                ds.pumpSetupStage.value = stage.nextStage(PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP)
            }
            sendMessage(MessagePaths.TO_SERVER_SET_PAIRING_CODE, checked.toByteArray())
        } catch (e: PumpChallengeRequestBuilder.InvalidPairingCodeFormat) {
            Timber.w(e, "pairing code not accepted by pumpX2")
            problem = "This is not a pairing code. It has ${type.words}."
        }
    }

    val back = backTo(page, stage)
    fun goBack() {
        when (back) {
            BackTo.Welcome -> {
                if (navController?.popBackStack() == false) navController.navigate(Screen.FirstLaunch.route)
                Prefs(context).setPumpSetupComplete(false)
            }
            is BackTo.Stage -> {
                lookedBack = back.stage == PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS
                ds.pumpSetupStage.value = back.stage
            }
            // The phone's own back gesture puts the app away. It must not break into the pairing.
            BackTo.Nowhere -> (context as? Activity)?.moveTaskToBack(true)
        }
    }

    if (advanced) {
        AdvancedPairing(onClose = { advanced = false })
        return
    }
    // Not `::goBack`: Kotlin takes two references to a local function for equal whatever they have captured, so the first one
    // would be kept, and with it where "back" led on the first page.
    BackHandler { goBack() }

    val shownError = error?.takeIf { page !in setOf(SetupPage.PERMISSIONS, SetupPage.BLUETOOTH_OFF, SetupPage.CONNECTED) && it.isWorthShowing() }
        // While the new code is typed the app goes on trying, and may well be refused. "Pair" deals with both of these.
        ?.takeUnless { typesNewCode && it.presentation.name in setOf("PAIRING_CANNOT_BEGIN", "PAIRING_PROMPT_NOT_ACCEPTED_YET") }
    // pumpX2 has given up and waits for the user: nothing on the page may look as if it was still going on.
    val stopped = shownError?.presentation?.let { it.name == "PAIRING_PROMPT_NOT_ACCEPTED_YET" && ErrorAction.Retry in it.actions } == true
    val shownHelp = waiting?.takeIf {
        waited >= it.helpAfterSeconds && (shownError == null || shownError.presentation.severity == Severity.TRANSIENT)
    }

    // With something to read at the top, the picture would only push the rest off the screen.
    val crowded = shownError != null || shownHelp != null

    @Composable
    fun StartOverButton(text: String = "Start over") = CxButton(
        if (restarting == "start-over") "Starting over" else text,
        onClick = { askingStartOver = true },
        style = CxButtonStyle.TEXT,
        enabled = restarting == null,
        busy = restarting == "start-over",
        modifier = Modifier.fillMaxWidth(),
    )

    val bottomBar: (@Composable () -> Unit)? = when (page) {
        SetupPage.PERMISSIONS -> ({
            PermissionsButtons(
                phone,
                onAllow = {
                    // Asks for notifications first, then for the rest. With notifications settled only the rest is asked.
                    val payload = if (phone.notificationsAllowed) "skip_notif_permission" else ""
                    sendMessage(MessagePaths.TO_SERVER_START_PUMP_FINDER, payload.toByteArray())
                },
                onSettings = { openAppSettings(context) },
                onLocation = { openLocationSettings(context) },
                onWithoutNotifications = {
                    goOnWithoutNotifications = true
                    sendMessage(MessagePaths.TO_SERVER_START_PUMP_FINDER, "skip_notif_permission".toByteArray())
                },
            )
        })
        SetupPage.BLUETOOTH_OFF -> ({
            CxButton(
                "Turn on Bluetooth",
                onClick = { sendMessage(MessagePaths.TO_SERVER_START_PUMP_FINDER, "skip_notif_permission".toByteArray()) },
                modifier = Modifier.fillMaxWidth(),
            )
            CxButton("Open Bluetooth settings", onClick = { openBluetoothSettings(context) }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        })
        SetupPage.FIND -> when {
            pumps.isNotEmpty() -> ({
                CxButton(
                    if (pumps.size == 1) "Show the pump that was found" else "Show the ${pumps.size} pumps that were found",
                    onClick = {
                        lookedBack = false
                        ds.pumpSetupStage.value = stage.nextStage(PumpSetupStage.PUMP_FINDER_SELECT_PUMP)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            })
            shownHelp != null -> ({ StartOverButton() })
            else -> null
        }
        SetupPage.PICK -> null
        SetupPage.CODE_KIND -> if (back == BackTo.Nowhere) ({ StartOverButton() }) else null
        SetupPage.CODE -> ({
            CxButton(
                if (restarting == "new-code") "Restarting the app" else if (codeGiven) "Asking the pump" else "Pair",
                onClick = { pair() },
                enabled = !codeGiven && restarting == null,
                busy = codeGiven || restarting == "new-code",
                modifier = Modifier.fillMaxWidth(),
            )
            if (back == BackTo.Nowhere) StartOverButton()
        })
        SetupPage.MOBI_CHARGER, SetupPage.MOBI_TAP -> ({ StartOverButton() })
        SetupPage.CONNECT -> ({
            // Only once something is in the way. A card with the same button of its own does not need a second one.
            if (crowded && !mobi && error?.presentation?.name != "PAIRING_CANNOT_BEGIN") {
                CxButton("Enter a new code", onClick = { enterNewCode() }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
            }
            StartOverButton()
        })
        SetupPage.WRONG_CODE -> ({
            CxButton(
                if (restarting == "try-again") "Restarting the app" else "Try again",
                onClick = { restart("try-again", MessagePaths.TO_SERVER_RESTART_PUMP_FINDER) },
                enabled = restarting == null,
                busy = restarting == "try-again",
                modifier = Modifier.fillMaxWidth(),
            )
            StartOverButton()
        })
        SetupPage.STILL_BONDED -> ({
            CxButton("Open Bluetooth settings", onClick = { openBluetoothSettings(context) }, modifier = Modifier.fillMaxWidth())
            CxButton(
                if (restarting == "bond") "Restarting the app" else "I removed it, try again",
                onClick = {
                    stillThere = isBondedInAndroid(context, stillBonded?.substringAfterLast("="))
                    if (!stillThere) restart("bond", MessagePaths.TO_SERVER_FORCE_RELOAD)
                },
                style = CxButtonStyle.TONAL,
                enabled = restarting == null,
                busy = restarting == "bond",
                modifier = Modifier.fillMaxWidth(),
            )
            StartOverButton()
        })
        SetupPage.CONNECTED -> ({
            CxButton(
                "Continue",
                onClick = {
                    navController?.navigate(Screen.AppSetup.route)
                    Prefs(context).setPumpSetupComplete(true)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            StartOverButton("Use another pump")
        })
    }

    key(page) {
        WizardPage(page.step, onBack = if (back == BackTo.Nowhere) null else ({ goBack() }), bottomBar = bottomBar) {
            // The banner is empty while the service is on. Without this the empty item would still take up a gap.
            if (!Prefs(context).serviceEnabled()) item("service") { ServiceDisabledMessage(sendMessage = sendMessage) }
            if (restartFailed) item("restart-failed") {
                CxBanner("The app has not restarted", text = "Close ControlX2 and open it again. Nothing is lost.", tone = CxTone.WARNING, icon = Icons.Rounded.RestartAlt)
            }
            // An error comes before everything else, except on pages that already say what to do about it.
            val errorItem = shownError?.let { e ->
                @Composable { PumpErrorCard(e, deviceName?.let(::determinePumpModel), sendMessage, onNewCode = { enterNewCode() }) }
            }
            if (errorItem != null && page != SetupPage.WRONG_CODE && page != SetupPage.CODE) item("error") { errorItem() }

            when (page) {
                SetupPage.PERMISSIONS -> permissionsPage(phone)
                SetupPage.BLUETOOTH_OFF -> bluetoothOffPage()
                SetupPage.FIND -> {
                    if (shownHelp != null) item("help") { Help(shownHelp, showMobiSteps, phone) }
                    findPage(showMobiSteps, { showMobiSteps = it }, starting = stage == PumpSetupStage.WAITING_PUMP_FINDER_INIT, known = pumps.size, picture = !crowded)
                }
                SetupPage.PICK -> pickPage(pumps, Prefs(context).pumpFinderPumpMac()) { pump ->
                    Prefs(context).setPumpFinderPumpMac(pump.second)
                    val next = when (determinePumpModel(pump.first)) {
                        KnownDeviceModel.MOBI -> PumpSetupStage.PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD
                        else -> PumpSetupStage.PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE
                    }
                    ds.pumpSetupStage.value = ds.pumpSetupStage.value?.nextStage(next)
                    ds.setupDeviceName.value = pump.first
                }
                SetupPage.CODE_KIND -> codeKindPage(kind) { chooseKind(it) }
                SetupPage.CODE -> kind?.let { type ->
                    codePage(
                        CodeEntry(
                            kind = type,
                            mobi = mobi,
                            code = cleanCode(code, type),
                            problem = problem,
                            savedFromBefore = codeIsOld,
                            noAnswer = noAnswer,
                            again = typesNewCode,
                        ),
                        onCode = {
                            code = it
                            problem = null
                            if (it.isEmpty() && codeIsOld) PumpState.setPairingCode(context, "")
                            codeIsOld = false
                        },
                        onPair = { pair() },
                        onPaste = {
                            val pasted = codeFromClipboard(clipboardText(context), type)
                            if (pasted != null) {
                                code = pasted
                                codeIsOld = false
                                problem = null
                            } else problem = "What you copied is not a code of ${type.words}."
                        },
                        onOtherKind = when {
                            stage == PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE || typesNewCode -> ({ askKindAgain = true })
                            stage == PumpSetupStage.PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE -> ({ goBack() })
                            else -> null
                        },
                        onRestartLink = { restart("link", MessagePaths.TO_SERVER_FORCE_RELOAD) },
                    )
                }
                SetupPage.MOBI_CHARGER -> mobiChargerPage()
                SetupPage.MOBI_TAP -> mobiTapPage()
                SetupPage.CONNECT -> {
                    if (shownHelp != null && !stopped) item("help") { Help(shownHelp, mobi, phone) }
                    if (!stopped) connectPage(
                        pumpName,
                        connectProgress(stage),
                        dropped = stage == PumpSetupStage.PUMPX2_PUMP_DISCONNECTED,
                        starting = waiting == WaitingFor.SERVICE,
                        picture = !crowded,
                        mobi = mobi,
                    )
                }
                SetupPage.STILL_BONDED -> stillBondedPage(stillBonded?.substringBeforeLast("=")?.let(::prettyPumpName), stillThere)
                SetupPage.WRONG_CODE -> wrongCodePage(mobi)
                SetupPage.CONNECTED -> connectedPage(pumpName, mobi)
            }

            if (errorItem != null && (page == SetupPage.WRONG_CODE || page == SetupPage.CODE)) item("error") { errorItem() }
            if (page != SetupPage.CONNECTED && page != SetupPage.CODE) item("advanced") { AdvancedLink { advanced = true } }
        }
    }

    if (askingStartOver) CxDialog(
        onDismissRequest = { askingStartOver = false },
        title = "Start over?",
        text = "This phone forgets the pump and its code. The app then restarts and looks for pumps again. On the pump nothing changes.",
        icon = Icons.Rounded.RestartAlt,
    ) {
        CxButton(
            "Start over",
            onClick = {
                askingStartOver = false
                restarting = "start-over"
                startOver(context, sendMessage)
            },
            style = CxButtonStyle.DANGER,
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Go on with this pump", onClick = { askingStartOver = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Help(waiting: WaitingFor, mobi: Boolean, phone: PhoneState) {
    val context = LocalContext.current
    val app = phone.inTheWay(mobi)
    HelpBanner(
        helpFor(waiting, mobi, app?.called), waiting, onBluetooth = { openBluetoothSettings(context) }, onAppSettings = { openAppSettings(context) },
        tandemApp = app?.name, onTandemApp = { app?.openPage(context) },
    )
}

/** A Mobi says itself whether it lies on the pad, was picked up, or was tapped. The pages follow it. */
@Composable
private fun MobiFollowsThePump(
    stage: PumpSetupStage,
    /** on the pad is needed, pick up and tap is needed, the PIN is needed */
    needs: Triple<Boolean, Boolean, Boolean>?,
    onNext: (stage: PumpSetupStage, pin: Boolean) -> Unit,
) {
    if (stage != PumpSetupStage.PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD && stage != PumpSetupStage.PUMP_FINDER_MOBI_PICK_UP_AND_TAP) return
    LaunchedEffect(stage, needs) {
        val (pad, tap, pin) = needs ?: return@LaunchedEffect
        when {
            pin -> onNext(PumpSetupStage.PUMP_FINDER_MOBI_ENTER_PAIRING_CODE, true)
            tap && stage == PumpSetupStage.PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD -> onNext(PumpSetupStage.PUMP_FINDER_MOBI_PICK_UP_AND_TAP, false)
            pad && stage == PumpSetupStage.PUMP_FINDER_MOBI_PICK_UP_AND_TAP -> onNext(PumpSetupStage.PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD, false)
        }
    }
}

enum class PumpSetupStage(val step: Int, val description: String) {
    PERMISSIONS_NOT_GRANTED(0, "Permissions not granted"),
    WAITING_PUMP_FINDER_INIT(1, "Waiting for PumpFinder init"),
    PUMP_FINDER_SEARCHING_FOR_PUMPS(1, "Searching for Tandem pumps"),
    PUMP_FINDER_SELECT_PUMP(2, "Select a pump to connect to"),

    PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE(3, "t:slim X2: choose pairing code type"),
    PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE(4, "t:slim X2: enter pairing code"),

    PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD(3, "Mobi: place pump on charging pad"),
    PUMP_FINDER_MOBI_PICK_UP_AND_TAP(4, "Mobi: pick up and double-tap"),
    PUMP_FINDER_MOBI_ENTER_PAIRING_CODE(5, "Mobi: enter pairing PIN"),
    WAITING_PUMP_FINDER_CLEANUP(5, "Establishing connection: Waiting for PumpFinder to clean up"),
    WAITING_PUMPX2_INIT(5, "Establishing connection: Waiting for PumpX2 init"),
    PUMPX2_SEARCHING_FOR_PUMP(5, "Establishing connection: Searching for pump"),
    PUMPX2_PUMP_DISCONNECTED(5, "Pump disconnected, reconnecting"),
    PUMPX2_PUMP_DISCOVERED(5, "Establishing connection: Pump discovered, connecting"),
    PUMPX2_PUMP_MODEL_METADATA(5, "Establishing connection: Initial pump metadata received"),
    PUMPX2_INITIAL_PUMP_CONNECTION(6, "Establishing connection: Initial connection established"),
    PUMPX2_WAITING_FOR_PAIRING_CODE(6, "Establishing connection: Waiting to send pairing code"),
    PUMPX2_SENDING_PAIRING_CODE(6, "Establishing connection: Sending pairing code"),
    PUMPX2_INVALID_PAIRING_CODE(4, "Invalid pairing code"),
    PUMPX2_PUMP_CONNECTED(7, "Pairing code accepted"),
    ;

    /**
     * @param isPaired the pump has taken the code before. The saved keys are then checked at every reconnect, and a link that
     * drops in that moment is a link that dropped. Only a new code can be what the pump did not like about it.
     */
    fun nextStage(stage: PumpSetupStage, isPaired: Boolean = false): PumpSetupStage {
        Timber.d("PumpSetupStage.nextStage(%s) from %s", stage, this)
        if (stage == PUMPX2_INVALID_PAIRING_CODE) {
            return stage
        }

        if (this == PUMPX2_SENDING_PAIRING_CODE && stage == PUMPX2_PUMP_DISCONNECTED && !isPaired) {
            return PUMPX2_INVALID_PAIRING_CODE
        }

        if (this == PUMPX2_INVALID_PAIRING_CODE && stage.ordinal < PUMPX2_INVALID_PAIRING_CODE.ordinal) {
            return this
        }

        if (stage == PUMPX2_PUMP_DISCONNECTED) {
            return stage
        }

        if (ordinal < stage.ordinal) {
            return stage
        }

        return this
    }
}

@Preview
@Composable
internal fun PumpSetupDefaultPreview() = CxPreview {
    LocalDataStore.current.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS
    LocalDataStore.current.pumpCriticalError.value = null
    PumpSetup(sendMessage = { _, _ -> })
}
