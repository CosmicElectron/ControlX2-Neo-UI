package com.jwoglom.controlx2.presentation.screens.sections

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxRefreshBox
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.TempRatePreview
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpChangeRows
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpNowCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpQuestion
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpQuestionDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpSettingsRows
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.pumpNow
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpGlobalsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest

/**
 * The Pump tab: what the pump is doing, what can be changed from here, and the way to its settings.
 *
 * What a pump does not take from a phone is never drawn as a button. A t:slim X2 gets a list of where those things are
 * in its own menus instead.
 */
@Composable
fun Actions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    openTempRateWindow: () -> Unit,
    navigateToSection: (section: LandingSection) -> Unit,
) = PumpTab(innerPadding, sendPumpCommands, historyLogViewModel, openTempRateWindow, navigateToSection)

@Composable
internal fun PumpTab(
    innerPadding: PaddingValues,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel?,
    openTempRateWindow: () -> Unit,
    navigateToSection: (section: LandingSection) -> Unit,
    /** For previews: the question that is open from the start. */
    openQuestion: PumpQuestion? = null,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val pumpConnected by ds.pumpConnected.observeAsState()
    val connected = pumpConnected == true
    val name by ds.setupDeviceName.observeAsState()
    val model = name?.let(::determinePumpModel)
    val status by ds.basalStatus.observeAsState()
    val basal by ds.currentBasal.observeAsState()
    val shortRate by ds.basalRate.observeAsState()
    val insulin = pumpNow(status, basal, shortRate).insulin
    val stopped = status == BasalStatus.PUMP_SUSPENDED

    // The settings rows are asked for when the tab opens, on a pull, after a reconnect and then now and again, not with
    // every reading of the temp rate and the basal.
    val settingsAsked = remember { SettingsAsked() }
    val refresh = rememberPumpRefresh(pumpTabFields, sendPumpCommands) {
        pumpTabCommands(stopped, settings = settingsAsked.due(SystemClock.elapsedRealtime(), ds.pumpLastConnectionTimestamp.value))
    }
    // Naming the active profile takes three rounds: the list, then each profile's settings, then their segments. The tab
    // asks for the first one with the settings, and each answer that completes a round sets the next one going, so that
    // the name is there within seconds and not after several minutes. What was asked once is not asked again at once.
    val profileManager by ds.idpManager.observeAsState()
    val askedForProfiles = remember { mutableSetOf<String>() }
    LaunchedEffect(profileManager, connected) {
        val manager = profileManager
        if (!connected || manager == null) return@LaunchedEffect
        val next = manager.nextMessages().filter { it !is ProfileStatusRequest }
        if (next.isEmpty()) askedForProfiles.clear()
        val fresh = next.filter { askedForProfiles.add(it.javaClass.simpleName + it.cargo.joinToString()) }
        if (fresh.isNotEmpty()) sendPumpCommands(SendType.STANDARD, fresh)
    }
    val change = rememberPumpChange(sendPumpCommands)
    // Outlives this page, so the pump is still read back after a tab change.
    val follow = LocalLifecycleOwner.current.lifecycleScope
    var question by remember { mutableStateOf(openQuestion) }
    val mayChangeInsulin = Prefs(context).insulinDeliveryActions()
    val fromHere = model == KnownDeviceModel.MOBI && mayChangeInsulin

    CxRefreshBox(
        refreshing = refresh.refreshing && connected,
        onRefresh = {
            settingsAsked.force()
            refresh.refresh()
        },
        // The list starts under the title, so nothing slides through its letters.
        modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = CxSpace.Screen,
                end = CxSpace.Screen,
                top = 4.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(CxSpace.Cards),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                PumpNowCard(
                    historyLogViewModel,
                    onStart = if (fromHere && connected) ({ question = PumpQuestion.StartInsulin }) else null,
                )
            }
            when {
                // While insulin is stopped, how to start it again is the answer. Otherwise what works comes first.
                model == KnownDeviceModel.TSLIM_X2 -> if (stopped) item { OnThePumpCard(true) }
                fromHere -> item {
                    PumpChangeRows(insulin, connected, ask = { question = it }, openTempRate = openTempRateWindow)
                }
                model == KnownDeviceModel.MOBI -> item {
                    CxBanner(
                        title = "Insulin delivery actions are off",
                        text = "Stopping insulin, a temp rate, exercise and sleep can be done from here once they are turned on in Settings.",
                        tone = CxTone.NEUTRAL,
                        icon = Icons.Rounded.Lock,
                    )
                }
                // Which pump this is comes with the first connection. Until then nothing is promised.
                else -> {}
            }
            item { PumpSettingsRows(navigateToSection, historyLogViewModel = historyLogViewModel) }
            if (model == KnownDeviceModel.TSLIM_X2 && !stopped) item { OnThePumpCard(false, Modifier.padding(top = 14.dp)) }
        }
    }

    question?.let {
        PumpQuestionDialog(
            it, change, follow, sendPumpCommands,
            openCartridge = { navigateToSection(LandingSection.CARTRIDGE_ACTIONS) },
            onClose = { question = null },
        )
    }
}

/**
 * What this page asks the pump. Worked out each time, because the pump's version is not known when the app starts.
 *
 * The rows of the settings below the card show a figure only once the pump has given it on this visit, so [settings]
 * asks for the profile status, the quick bolus and sound settings, the two limits and Control-IQ. If the profiles are not
 * all read, the rest of them is asked for too, so that the active one can be named.
 */
internal fun pumpTabCommands(insulinStopped: Boolean, settings: Boolean = true): List<Message> = listOfNotNull(
    HomeScreenMirrorRequest(),
    ControlIQInfoRequestBuilder.create(apiVersion()),
    TempRateRequest(),
    CurrentBasalStatusRequest(),
    // Brings the history up to date, which knows since when.
    HistoryLogStatusRequest().takeIf { insulinStopped },
) + if (settings) {
    listOf(ProfileStatusRequest(), PumpGlobalsRequest(), GlobalMaxBolusSettingsRequest(), BasalLimitSettingsRequest())
} else {
    emptyList()
} + dataStore.idpManager.value?.nextMessages().orEmpty().filter { it !is ProfileStatusRequest } // what a lost answer left out

/** When the settings were last asked for, and so whether they are due again. */
internal class SettingsAsked(private val everyMs: Long = 5 * 60_000L) {
    private var at: Long? = null
    private var connection: Any? = null
    private var forced = false

    fun force() {
        forced = true
    }

    /** True when the settings go with this reading. [connection] changes with every new connection of the pump. */
    fun due(now: Long, connection: Any?): Boolean {
        val last = at
        val due = forced || last == null || now - last >= everyMs || connection != this.connection
        if (due) {
            at = now
            this.connection = connection
            forced = false
        }
        return due
    }
}

private val pumpTabFields = listOf(
    dataStore.basalStatus,
    dataStore.controlIQMode,
    dataStore.tempRateActive,
    dataStore.tempRateDetails,
    dataStore.basalRate,
)

// --- Previews ---------------------------------------------------------------------------------------------------------

@Composable
private fun PumpTabPreview(mobi: Boolean = false, stopped: Boolean = false, question: PumpQuestion? = null) = CxPreview {
    val ds = LocalDataStore.current
    setUpPreviewState(ds)
    if (mobi) ds.setupDeviceName.value = "Tandem Mobi 789"
    if (stopped) ds.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    PumpTab(PaddingValues(), { _, _ -> }, null, {}, {}, openQuestion = question)
}

@Preview
@Composable
internal fun ActionsDefaultPreviewInsulinActive() = PumpTabPreview()

@Preview
@Composable
internal fun ActionsDefaultPreviewInsulinActive_StopMenuOpen() = PumpTabPreview(mobi = true, question = PumpQuestion.StopInsulin)

@Preview
@Composable
internal fun ActionsDefaultPreviewInsulinSuspended() = PumpTabPreview(stopped = true)

@Preview
@Composable
internal fun ActionsDefaultPreviewInsulinSuspended_ResumeMenuOpen() = PumpTabPreview(mobi = true, stopped = true, question = PumpQuestion.StartInsulin)

@Preview
@Composable
internal fun ActionsDefaultPreview_StartTempRate() = TempRatePreview()
