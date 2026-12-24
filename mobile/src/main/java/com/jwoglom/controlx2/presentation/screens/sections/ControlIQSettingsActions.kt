package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.rememberDailyInsulin
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CiqChangeDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CiqEdit
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CiqNow
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.FigureCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.HeroCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.NoticeBanner
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SettingCheckCards
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SleepScheduleDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SleepSlot
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.StateWord
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.ciqNotOffered
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.missingNote
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.pageNotices
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.rememberConnected
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.sleepSlotOf
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.tdiFromPump
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.WeightUnit
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.weightUnitOf
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.settings.SetWhere
import com.jwoglom.controlx2.shared.settings.SettingCheck
import com.jwoglom.controlx2.shared.settings.dailyInsulinCheck
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import kotlinx.coroutines.delay

/** What this page asks the pump for, and asks again after a change. Worked out when needed: the pump's software version may not be known yet. */
internal fun controlIQReads(): List<Message> = listOf(
    ControlIQInfoRequestBuilder.create(apiVersion()),
    ControlIQSleepScheduleRequest(),
)

/**
 * Control-IQ: whether it is on, the weight and total daily insulin it works from, and the sleep schedules.
 * Always shows what the pump reports, never what was typed.
 */
@Composable
fun ControlIQSettingsActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    /** Checks of other numbers on this page, shown under the one of daily insulin. */
    moreChecks: List<SettingCheck> = emptyList(),
    navigateBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val connected = rememberConnected()

    val enabled by ds.controlIQEnabled.observeAsState()
    val weight by ds.controlIQWeight.observeAsState()
    val weightUnit by ds.controlIQWeightUnit.observeAsState()
    val tdi by ds.controlIQTotalDailyInsulin.observeAsState()
    val sleep by ds.controlIQSleepScheduleResponse.observeAsState()

    val refresh = rememberPumpRefresh(listOf(ds.controlIQEnabled), sendPumpCommands) { controlIQReads() }
    val change = rememberPumpChange(sendPumpCommands)

    // A pump that never answers the sleep schedule question must not leave the page waiting for it for ever.
    var waitedForSleep by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(8_000)
        waitedForSleep = true
    }

    var editing by remember { mutableStateOf<CiqEdit?>(null) }
    var editingSleep by remember { mutableStateOf<Int?>(null) }

    val now: CiqNow? = if (enabled != null && weight != null && tdi != null) {
        CiqNow(enabled == true, weight!!, weightUnitOf(weightUnit), tdiFromPump(tdi!!))
    } else null
    val notOffered = now?.let { ciqNotOffered(it.unit) }
    val deliveryActions = Prefs(context).insulinDeliveryActions()
    val offers = rememberPumpOffers()
    val mayChange = offers.changes && connected && deliveryActions
    val canChange = now != null && notOffered == null && mayChange
    val mayChangeSleep = mayChange
    val reading = refresh.refreshing
    val slots: List<SleepSlot>? = sleep?.let { listOf(it.schedule0, it.schedule1, it.schedule2, it.schedule3).map(::sleepSlotOf) }

    val where = when {
        canChange -> SetWhere.HERE
        offers.saysWhereOnPump -> SetWhere.ON_PUMP
        else -> null
    }
    // Out of reach the set number is one of before, and nothing is said against it.
    val daily = dailyInsulinCheck(tdi?.takeIf { connected }?.let(::tdiFromPump), rememberDailyInsulin(historyLogViewModel), where)
    val checks = listOfNotNull(daily) + moreChecks

    CxPage(
        title = "Control-IQ",
        onBack = navigateBack,
        innerPadding = innerPadding,
        refreshing = reading,
        onRefresh = refresh::refresh,
    ) {
        pageNotices(connected, deliveryActions, changesDose = true, hasValues = now != null, canChange = offers.changes)
            .forEach { n -> item { NoticeBanner(n) } }

        item {
            HeroCard(
                icon = Icons.Rounded.AutoMode,
                label = "Status",
                tone = if (enabled == true && connected) CxTone.OK else CxTone.NEUTRAL,
                sentence = when {
                    enabled == true -> "Adjusts your basal insulin by itself, from your sensor readings, to keep glucose in range."
                    enabled == false -> "Off. The pump gives the basal rates of your profile and does not adjust them."
                    else -> missingNote(connected, reading)
                },
                value = {
                    StateWord(
                        when (enabled) { true -> "On"; false -> "Off"; null -> "--" },
                        if (enabled == true && connected) CxTone.OK else CxTone.NEUTRAL,
                    )
                },
                extra = if (!offers.changes) null else ({
                    CxDivider()
                    CxSwitchRow(
                        title = "Use Control-IQ",
                        subtitle = notOffered,
                        checked = enabled == true,
                        onCheckedChange = { editing = CiqEdit.Switch(it) },
                        enabled = canChange,
                    )
                }),
            )
        }

        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
                FigureCard(
                    "Weight",
                    value = weight?.toString() ?: "--",
                    unit = if (weight != null) weightUnitOf(weightUnit)?.short else null,
                    note = when {
                        weight == null -> missingNote(connected, reading)
                        weightUnitOf(weightUnit) == WeightUnit.KG -> "Kept in kilograms"
                        weightUnitOf(weightUnit) == WeightUnit.LB -> "Kept in pounds"
                        else -> "The pump did not say the unit"
                    },
                    known = weight != null && connected,
                    onClick = if (canChange) ({ editing = CiqEdit.Weight }) else null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                FigureCard(
                    "Total daily insulin",
                    value = tdi?.let { tdiFromPump(it).toString() } ?: "--",
                    unit = if (tdi != null) "u" else null,
                    note = if (tdi == null) missingNote(connected, reading) else "Basal and bolus",
                    known = tdi != null && connected,
                    onClick = if (canChange) ({ editing = CiqEdit.Tdi }) else null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }

        if (checks.isNotEmpty()) item { SettingCheckCards(checks) }

        item { CxSectionTitle("Sleep schedules", place = CxTitlePlace.OWN_ITEM) }
        item {
            when {
                slots != null -> CxRowCard {
                    slots.forEachIndexed { i, slot ->
                        if (i > 0) CxDivider(inset = CxRowTextInset)
                        CxRow(
                            title = "Schedule ${i + 1}",
                            subtitle = if (slot.daysMask == 0 && !slot.enabled) slot.times else "${slot.days}, ${slot.times}",
                            icon = Icons.Rounded.Bedtime,
                            tone = if (slot.enabled && connected) CxTone.SLEEP else CxTone.NEUTRAL,
                            onClick = if (mayChangeSleep) ({ editingSleep = i }) else null,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CxPill(if (slot.enabled) "On" else "Off", tone = if (slot.enabled && connected) CxTone.SLEEP else CxTone.NEUTRAL, dimmed = !connected)
                                    if (mayChangeSleep) {
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Cx.colors.textMuted, modifier = Modifier.padding(start = 4.dp).size(22.dp))
                                    }
                                }
                            },
                        )
                    }
                }
                !waitedForSleep && connected -> CxCard { CxLoading("Reading the sleep schedules") }
                else -> CxCard {
                    Text(
                        if (connected) "The pump did not report any sleep schedules." else "Not read yet. The pump is out of reach.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Cx.colors.textMuted,
                    )
                }
            }
        }
        if (offers.saysWhereOnPump) item { OnThePumpLine(ChangeGroup.CONTROL_IQ, also = ChangeGroup.SLEEP_SCHEDULE) }
    }

    val edit = editing
    if (edit != null && now != null) {
        CiqChangeDialog(edit, now, change, ::controlIQReads) { editing = null }
    }
    val sleepIndex = editingSleep
    if (sleepIndex != null && slots != null) {
        SleepScheduleDialog(sleepIndex, slots[sleepIndex], change, ::controlIQReads) { editingSleep = null }
    }
}

@Preview(showBackground = true)
@Composable
internal fun ControlIQSettingsActionsPreview() {
    CxPreview {
        val ds = LocalDataStore.current
        setUpPreviewState(ds)
        ds.controlIQEnabled.value = true
        ds.controlIQWeight.value = 165
        ds.controlIQWeightUnit.value = "lbs"
        ds.controlIQTotalDailyInsulin.value = 45
        ds.controlIQSleepScheduleResponse.value = ControlIQSleepScheduleResponse(
            ControlIQSleepScheduleResponse.SleepSchedule(1, 127, 22 * 60, 6 * 60),
            ControlIQSleepScheduleResponse.SleepSchedule(0, 0, 0, 0),
            ControlIQSleepScheduleResponse.SleepSchedule(0, 0, 0, 0),
            ControlIQSleepScheduleResponse.SleepSchedule(0, 0, 0, 0),
        )
        ControlIQSettingsActions(
            sendMessage = { _, _ -> },
            sendPumpCommands = { _, _ -> },
            navigateBack = {},
        )
    }
}
