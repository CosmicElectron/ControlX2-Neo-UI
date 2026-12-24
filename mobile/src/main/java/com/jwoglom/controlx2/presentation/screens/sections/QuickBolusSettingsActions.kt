package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxChoiceRow
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.Figure
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.HeroCard
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.NoticeBanner
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.QuickBolusDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.QuickBolusCarbSteps
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.QuickBolusNow
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.QuickBolusUnitSteps
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.choiceTitle
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.StateWord
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.amount
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.missingNote
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.pageNotices
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.quickBolusNow
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.rememberConnected
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.unit
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpGlobalsRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse

internal fun pumpGlobalsReads(): List<Message> = listOf(PumpGlobalsRequest())

/**
 * Quick bolus: whether the pump's button can give a bolus, and in what step. The page shows what the pump reports;
 * one dialog changes the switch and the step together.
 */
@Composable
fun QuickBolusSettingsActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    navigateBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val connected = rememberConnected()
    val globals by ds.pumpGlobalsResponse.observeAsState()
    val refresh = rememberPumpRefresh(listOf(ds.pumpGlobalsResponse), sendPumpCommands) { pumpGlobalsReads() }
    val change = rememberPumpChange(sendPumpCommands)
    val offers = rememberPumpOffers()
    var editing by remember { mutableStateOf<QuickBolusIncrement?>(null) }

    val now = globals?.let(::quickBolusNow)

    @Composable
    fun ChoiceRow(step: QuickBolusIncrement, now: QuickBolusNow?) {
        val current = when (now) {
            QuickBolusNow.Off -> step == QuickBolusIncrement.DISABLED
            is QuickBolusNow.On -> now.increment == step
            else -> false
        }
        CxChoiceRow(
            title = step.choiceTitle(),
            selected = current,
            // the choice the pump already has needs no dialog
            onClick = { if (!current) editing = step },
            enabled = now != null && connected,
        )
    }

    @Composable
    fun StepCard(steps: List<QuickBolusIncrement>, now: QuickBolusNow?) {
        CxRowCard {
            steps.forEachIndexed { i, step ->
                if (i > 0) CxDivider()
                ChoiceRow(step, now)
            }
        }
    }

    CxPage(
        title = "Quick bolus",
        onBack = navigateBack,
        innerPadding = innerPadding,
        refreshing = refresh.refreshing,
        onRefresh = refresh::refresh,
    ) {
        // Quick bolus does not need delivery actions to be changed, so only the link is said.
        pageNotices(connected, deliveryActions = true, changesDose = false, hasValues = now != null, canChange = offers.changes)
            .forEach { n -> item { NoticeBanner(n) } }

        item {
            HeroCard(
                icon = Icons.Rounded.TouchApp,
                label = "Quick bolus",
                tone = if (now is QuickBolusNow.Off || now == null || !connected) CxTone.NEUTRAL else CxTone.ACCENT,
                sentence = when (now) {
                    null -> missingNote(connected, refresh.refreshing)
                    QuickBolusNow.Off -> "The button on the pump cannot give a bolus."
                    is QuickBolusNow.On -> "The button on the pump gives a bolus in steps of this size, one step for each press."
                    QuickBolusNow.OnUnknownStep -> "The pump has quick bolus on, with a step this app does not know." + if (offers.changes) " Choose one below to replace it." else ""
                },
                value = {
                    when (now) {
                        null -> StateWord("--", CxTone.NEUTRAL)
                        QuickBolusNow.Off -> StateWord("Off", CxTone.NEUTRAL)
                        QuickBolusNow.OnUnknownStep -> StateWord("On, step not known", CxTone.WARNING)
                        is QuickBolusNow.On -> Figure(
                            now.increment.amount(),
                            if (now.increment.unit() == "g") "g of carbs per press" else "u per press",
                            color = if (connected) Cx.colors.text else Cx.colors.textMuted,
                        )
                    }
                },
            )
        }
        if (offers.changes) {
            item {
                CxRowCard {
                    ChoiceRow(QuickBolusIncrement.DISABLED, now)
                }
            }
            item { CxSectionTitle("Insulin per press", place = CxTitlePlace.OWN_ITEM) }
            item { StepCard(QuickBolusUnitSteps, now) }
            item { CxSectionTitle("Carbs per press", place = CxTitlePlace.OWN_ITEM) }
            item { StepCard(QuickBolusCarbSteps, now) }
        }
        if (offers.saysWhereOnPump) item { OnThePumpLine(ChangeGroup.QUICK_BOLUS) }
    }

    editing?.let { QuickBolusDialog(it, now, change, ::pumpGlobalsReads) { editing = null } }
}

@Preview(showBackground = true)
@Composable
internal fun QuickBolusSettingsActionsPreview() {
    CxPreview {
        val ds = LocalDataStore.current
        setUpPreviewState(ds)
        ds.pumpGlobalsResponse.value = PumpGlobalsResponse(1, 500, 2000, 0, 0, 3, 2, 2, 3, 3, 2, 2)
        QuickBolusSettingsActions(
            sendMessage = { _, _ -> },
            sendPumpCommands = { _, _ -> },
            navigateBack = {},
        )
    }
}
