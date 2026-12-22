package com.jwoglom.controlx2.presentation.screens.sections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.pump.OvertakenNotice
import com.jwoglom.controlx2.presentation.pump.awaitRewritten
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.TempRatePreview
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.AmountCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.AskedLines
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.AskedTempRate
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.MeaningLine
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.NotFromHere
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpStepsCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.TempRateInput
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.TempRateMode
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.TempRateStrip
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.TimeCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.askedForWords
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.checkTempRate
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.followUp
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.questionWords
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.tempRateMeaning
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import timber.log.Timber
import java.time.Instant
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.controlx2.shared.pump.tempRateNow
import com.jwoglom.controlx2.shared.pump.tempRateCaveat

/** What stands in the way of setting a temp rate from here at all. */
private enum class TempRateObstacle { WRONG_PUMP, ACTIONS_OFF, NO_PUMP }

/**
 * A temp rate, over everything else. Opened from the Pump tab, from the notification, and by other apps, so it cannot
 * count on the Pump tab having checked anything.
 */
@Composable
fun TempRateWindow(
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    prefill: TempRateInputPrefill? = null,
    onPrefillConsumed: () -> Unit = {},
    closeWindow: () -> Unit,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val focus = LocalFocusManager.current

    val name by ds.setupDeviceName.observeAsState()
    val pumpConnected by ds.pumpConnected.observeAsState()
    val connected = pumpConnected == true
    val status by ds.basalStatus.observeAsState()
    val controlIq by ds.controlIQEnabled.observeAsState()
    val tempActive by ds.tempRateActive.observeAsState()
    val tempDetails by ds.tempRateDetails.observeAsState()
    val basal by ds.currentBasal.observeAsState()
    val basalLimit by ds.basalLimitSettingsResponse.observeAsState()

    val percentText by ds.tempRatePercentRawValue.observeAsState()
    val hoursText by ds.tempRateHoursRawValue.observeAsState()
    val minutesText by ds.tempRateMinutesRawValue.observeAsState()
    var unitsText by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(TempRateMode.PERCENT) }

    val change = rememberPumpChange(sendPumpCommands)
    // Outlives this screen, which closes as soon as the pump has said yes.
    val follow = LocalLifecycleOwner.current.lifecycleScope
    var asked by remember { mutableStateOf<AskedTempRate?>(null) }
    var set by remember { mutableStateOf(false) }

    fun wipe() {
        resetTempRateDataStoreState(ds)
        unitsText = null
    }

    // --- What the pump says. Never from the cache, and nothing can be sent before it has been heard. ---
    var starts by remember { mutableStateOf(0) }
    var heard by remember { mutableStateOf(false) }
    var pendingPrefill by remember(prefill) { mutableStateOf(prefill) }
    fun fillIn() {
        val asked = pendingPrefill ?: return
        wipe()
        mode = TempRateMode.PERCENT
        ds.tempRatePercentRawValue.value = asked.percentRawValue
        ds.tempRateHoursRawValue.value = asked.hoursRawValue
        ds.tempRateMinutesRawValue.value = asked.minutesRawValue
        pendingPrefill = null
        onPrefillConsumed()
    }
    LifecycleStateObserver(
        lifecycleOwner = LocalLifecycleOwner.current,
        onStop = {
            // Numbers from before the phone was put away must not wait here to be sent, and neither must the question
            // that holds them. One that is on its way to the pump stays as it is.
            wipe()
            if (!change.busy) {
                change.reset()
                asked = null
            }
            starts = 0
        },
    ) {
        wipe()
        fillIn()
        starts++
    }
    // Another app can ask again while this screen is already open.
    LaunchedEffect(prefill) { if (starts > 0) fillIn() }
    LaunchedEffect(connected, starts > 0) {
        heard = false
        if (!connected || starts == 0) return@LaunchedEffect
        val fields = listOf(ds.tempRateActive, ds.tempRateDetails)
        coroutineScope {
            var type = SendType.BUST_CACHE
            while (!heard) {
                val answered = async { awaitRewritten(fields, timeoutMs = 2500) }
                sendPumpCommands(type, tempRateCommands())
                heard = answered.await()
                type = SendType.STANDARD
            }
        }
        while (true) {
            delay(60_000)
            sendPumpCommands(SendType.STANDARD, tempRateCommands())
        }
    }

    intervalOf(20)
    val now = Instant.now()
    val running = tempRateNow(tempActive, tempDetails, now)
    val profileRate = basal?.profileBasalRate?.takeIf { it > 0 }
    val input = TempRateInput(mode, percentText, unitsText, hoursText, minutesText)
    val check = checkTempRate(input, profileRate)
    val caveat = tempRateCaveat(check.percent, profileRate, basalLimit?.basalLimit)

    fun ask() {
        if (!connected || !heard) return
        val request = check.request ?: return
        focus.clearFocus()
        asked = AskedTempRate(request, profileRate, Instant.now())
    }

    val obstacle = when (name?.let(::determinePumpModel)) {
        KnownDeviceModel.TSLIM_X2 -> TempRateObstacle.WRONG_PUMP
        KnownDeviceModel.MOBI -> if (Prefs(context).insulinDeliveryActions()) null else TempRateObstacle.ACTIONS_OFF
        else -> TempRateObstacle.NO_PUMP
    }

    BackHandler(onBack = closeWindow)

    Box(Modifier.fillMaxSize()) {
        CxPage(
            title = "Temp rate",
            onBack = closeWindow,
            closes = true,
            innerPadding = WindowInsets.navigationBars.asPaddingValues(),
            bottomBar = {
                if (obstacle != null) {
                    CxButton("Close", closeWindow, Modifier.fillMaxWidth())
                } else {
                    MeaningLine(tempRateMeaning(check, profileRate, now), zero = check.percent == 0)
                    CxButton(
                        when {
                            !connected -> "Waiting for the connection"
                            !heard -> "Asking the pump"
                            else -> "Set temp rate"
                        },
                        onClick = ::ask,
                        enabled = connected && heard && check.request != null,
                        busy = connected && !heard,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
        ) {
            if (obstacle != null) {
                obstacleItems(obstacle, running, connected, controlIq, askedFor = askedForWords(input), now = now)
            } else {
                noticeItems(running, connected, status, controlIq, now)
                item {
                    AmountCard(input, check, profileRate) {
                        mode = it.mode
                        unitsText = it.units
                        if (it.percent != percentText) ds.tempRatePercentRawValue.value = it.percent
                    }
                }
                if (caveat != null) item { CxBanner(caveat, tone = CxTone.WARNING) }
                item {
                    TimeCard(input, check, onDone = ::ask, onChange = {
                        ds.tempRateHoursRawValue.value = it.hours
                        ds.tempRateMinutesRawValue.value = it.minutes
                    })
                }
            }
        }
    }

    // The question names the profile's rate, whether a temp rate runs and whether insulin is stopped. If the pump changes
    // one of them while it is open, it is locked.
    val overtaken = rememberOvertaken(Triple(profileRate, tempActive, status == BasalStatus.PUMP_SUSPENDED), change, key = asked)
    asked?.let { a ->
        CxChangeDialog(
            change,
            title = if (a.request.percent == 0) "Set basal to zero?" else "Set this temp rate?",
            icon = Icons.Rounded.Timelapse,
            tone = if (a.request.percent == 0) CxTone.DANGER else CxTone.ACCENT,
            text = questionWords(a, controlIq),
            confirmText = if (a.request.percent == 0) "Set basal to zero" else "Set temp rate",
            confirmStyle = if (a.request.percent == 0) CxButtonStyle.DANGER else CxButtonStyle.PRIMARY,
            confirmEnabled = !overtaken,
            doneText = "Temp rate set",
            onConfirm = {
                val read = listOf(TempRateRequest(), HomeScreenMirrorRequest(), CurrentBasalStatusRequest())
                Timber.i("temp rate: sending ${a.request}")
                change.send(a.request, thenRead = read, onDone = { set = true })
                followUp(follow, change, read, sendPumpCommands)
            },
            onClose = {
                asked = null
                if (set) closeWindow() else wipe()
            },
        ) {
            if (overtaken) {
                OvertakenNotice("The basal rate or the temp rate")
                Spacer(Modifier.height(12.dp))
            }
            AskedLines(a)
            tempRateCaveat(a.request.percent, a.profileRate, basalLimit?.basalLimit)?.let {
                Spacer(Modifier.height(12.dp))
                CxBanner(it, tone = CxTone.WARNING)
            }
        }
    }
}

/** What to know before filling anything in. Usually nothing. */
private fun LazyListScope.noticeItems(running: TempRateNow?, connected: Boolean, status: BasalStatus?, controlIq: Boolean?, now: Instant) {
    if (!connected) item {
        CxBanner(
            "The pump is out of reach",
            text = "Nothing can be sent until it is back.",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BluetoothSearching,
        )
    }
    if (status == BasalStatus.PUMP_SUSPENDED) item {
        CxBanner(
            "Insulin is stopped",
            text = "A temp rate gives nothing until insulin is started again.",
            tone = CxTone.DANGER,
            icon = Icons.Rounded.PauseCircle,
        )
    }
    if (running != null) item { RunningCard(running, connected, "The pump may refuse a second one. Stop this one on the Pump tab first.", now) }
    if (controlIq == true) item {
        CxBanner(
            "Control-IQ is on",
            text = "Older pump software refuses a temp rate while it is on. Newer software takes it, and Control-IQ still raises and lowers the rate.",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.AutoMode,
        )
    }
}

@Composable
private fun RunningCard(running: TempRateNow, connected: Boolean, text: String?, now: Instant) = CxCard {
    TempRateStrip(running, now, live = connected, insulinStopped = false)
    if (text != null) {
        Spacer(Modifier.height(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = Cx.colors.textSecondary,
        )
    }
}

/** Instead of the form, when nothing that is filled in could ever be sent. */
private fun LazyListScope.obstacleItems(
    obstacle: TempRateObstacle,
    running: TempRateNow?,
    connected: Boolean,
    controlIq: Boolean?,
    askedFor: String?,
    now: Instant,
) {
    item {
        when (obstacle) {
            TempRateObstacle.WRONG_PUMP -> NotFromHere(
                Icons.Rounded.Timelapse,
                "Set it on the pump itself",
                "A t:slim X2 does not take a temp rate from a phone. Nothing has been sent.",
            )
            TempRateObstacle.ACTIONS_OFF -> NotFromHere(
                Icons.Rounded.Lock,
                "Insulin delivery actions are off",
                "While they are off, this app sets no temp rate. You can turn them on in Settings.",
            )
            TempRateObstacle.NO_PUMP -> NotFromHere(
                Icons.Rounded.BluetoothSearching,
                "No pump connected yet",
                "The app has to reach the pump once to know which one it is. Only a Tandem Mobi takes a temp rate from a phone.",
            )
        }
    }
    if (running != null) item { RunningCard(running, connected, null, now) }
    if (askedFor != null) item {
        CxBanner("Asked for: $askedFor", text = "This is what another app wanted to set.", tone = CxTone.NEUTRAL)
    }
    if (obstacle == TempRateObstacle.WRONG_PUMP) {
        item {
            PumpStepsCard(
                "On the pump",
                listOf("Tap Options, then Activity.", "Tap Temp Rate.", "Set the percentage and the duration, and confirm."),
            )
        }
        if (controlIq == true) item {
            CxBanner(
                "Control-IQ is on",
                text = "With older pump software it has to be off before the pump takes a temp rate.",
                tone = CxTone.NEUTRAL,
                icon = Icons.Rounded.AutoMode,
            )
        }
    }
}

private fun tempRateCommands(): List<Message> = listOf(
    TempRateRequest(),
    CurrentBasalStatusRequest(),
    HomeScreenMirrorRequest(),
    ControlIQInfoRequestBuilder.create(apiVersion()),
    BasalLimitSettingsRequest(),
)

fun resetTempRateDataStoreState(dataStore: DataStore) {
    Timber.d("tempRate resetTempRateDataStoreState")
    dataStore.tempRatePercentRawValue.value = null
    dataStore.tempRateHoursRawValue.value = null
    dataStore.tempRateMinutesRawValue.value = null
}

@Preview
@Composable
fun DefaultTempRateWindow() = TempRatePreview()

@Preview
@Composable
fun DefaultTempRateWindow_Filled() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    TempRateWindow(
        sendPumpCommands = { _, _ -> },
        prefill = TempRateInputPrefill(percentRawValue = "150", hoursRawValue = "1", minutesRawValue = "30"),
        closeWindow = {},
    )
}
