package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.Figure
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.LimitSpec
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.MaxBasalSpec
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.MaxBolusSpec
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.NoticeBanner
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SafetyLimitDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.maxBasalRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.maxBolusRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.missingNote
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.pageNotices
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.range
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.rememberConnected
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.unitsText
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse

internal fun safetyLimitReads(): List<Message> = listOf(GlobalMaxBolusSettingsRequest(), BasalLimitSettingsRequest())

private enum class Limit { BOLUS, BASAL }

/**
 * The two limits the pump keeps against too much insulin. Each one is shown in large figures with what it protects
 * against, and changed from its own dialog.
 */
@Composable
fun SafetyLimitsActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    navigateBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val connected = rememberConnected()

    val bolus by ds.globalMaxBolusSettingsResponse.observeAsState()
    val basal by ds.basalLimitSettingsResponse.observeAsState()

    val refresh = rememberPumpRefresh(listOf(ds.globalMaxBolusSettingsResponse, ds.basalLimitSettingsResponse), sendPumpCommands) { safetyLimitReads() }
    val change = rememberPumpChange(sendPumpCommands)
    var editing by remember { mutableStateOf<Limit?>(null) }

    val bolusNow = bolus?.maxBolus?.toLong()
    val basalNow = basal?.basalLimit
    val missing = missingNote(connected, refresh.refreshing)
    val deliveryActions = Prefs(context).insulinDeliveryActions()
    val offers = rememberPumpOffers()
    val mayChange = offers.changes && connected && deliveryActions

    CxPage(
        title = "Safety limits",
        onBack = navigateBack,
        innerPadding = innerPadding,
        refreshing = refresh.refreshing,
        onRefresh = refresh::refresh,
    ) {
        pageNotices(connected, deliveryActions, changesDose = true, hasValues = bolus != null || basal != null, canChange = offers.changes)
            .forEach { n -> item { NoticeBanner(n) } }

        item {
            LimitCard(MaxBolusSpec, CxIcons.Drop, bolusNow, bolus?.maxBolusDefault?.toLong(), missing, connected, mayChange, offers.changes) { editing = Limit.BOLUS }
        }
        item {
            LimitCard(MaxBasalSpec, CxIcons.Basal, basalNow, basal?.basalLimitDefault, missing, connected, mayChange, offers.changes) { editing = Limit.BASAL }
        }
        if (offers.saysWhereOnPump) item { OnThePumpLine(ChangeGroup.LIMITS) }
    }

    when (editing) {
        Limit.BOLUS -> bolusNow?.let {
            SafetyLimitDialog(MaxBolusSpec, it, { m -> maxBolusRequest(m) }, ::safetyLimitReads, change) { editing = null }
        }
        Limit.BASAL -> basalNow?.let {
            SafetyLimitDialog(MaxBasalSpec, it, { m -> maxBasalRequest(m) }, ::safetyLimitReads, change) { editing = null }
        }
        null -> {}
    }
}

@Composable
private fun LimitCard(
    spec: LimitSpec,
    icon: ImageVector,
    now: Long?,
    default: Long?,
    missing: String,
    connected: Boolean,
    mayChange: Boolean,
    /** False where the pump takes no change from a phone: nothing then says how a limit could be changed. */
    changeable: Boolean,
    onClick: () -> Unit,
) {
    val opens = now != null && mayChange
    CxCard(onClick = if (opens) onClick else null, contentPadding = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CxIconTile(icon, tone = if (connected) CxTone.ACCENT else CxTone.NEUTRAL, size = 40.dp)
                Text(
                    spec.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Cx.colors.textSecondary,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
                if (opens) Text("Change", style = MaterialTheme.typography.labelLarge, color = Cx.colors.accent)
            }
            Spacer(Modifier.height(14.dp))
            Figure(
                value = now?.let { unitsText(it) } ?: "--",
                unit = if (now != null) spec.unit else null,
                style = CxNumbers.Dose,
                color = if (now != null && connected) Cx.colors.text else Cx.colors.textMuted,
            )
            Spacer(Modifier.height(8.dp))
            Text(if (now != null) spec.protects else missing, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
        }
        if (changeable || default != null) CxDivider()
        if (changeable || default != null) Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (changeable) Text("From this app: ${spec.range()}", style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
            if (default != null) {
                Text("Pump default ${unitsText(default)} ${spec.unit}", style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
internal fun SafetyLimitsActionsPreview() {
    CxPreview {
        val ds = LocalDataStore.current
        setUpPreviewState(ds)
        ds.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(10_000, 10_000)
        ds.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(5_000, 3_000)
        SafetyLimitsActions(
            sendMessage = { _, _ -> },
            sendPumpCommands = { _, _ -> },
            navigateBack = {},
        )
    }
}
