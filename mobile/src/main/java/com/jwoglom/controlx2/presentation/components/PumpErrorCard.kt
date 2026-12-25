package com.jwoglom.controlx2.presentation.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.PumpCriticalErrorState
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.onSoft
import com.jwoglom.controlx2.pump.ErrorAction
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import timber.log.Timber
import java.time.Duration
import java.time.Instant

/** Errors that usually heal by themselves stay hidden until they have repeated often enough, for long enough. */
internal fun PumpCriticalErrorState.isWorthShowing(now: Instant = Instant.now()): Boolean = when (presentation.severity) {
    Severity.TRANSIENT -> occurrences >= presentation.occurrenceThreshold &&
        Duration.between(firstSeenAt, now).toMillis() >= presentation.timeThresholdMs
    Severity.ACTIONABLE, Severity.FATAL -> occurrences >= presentation.occurrenceThreshold
}

/** What went wrong with the pump link, and the buttons that can fix it. */
@Composable
internal fun PumpErrorCard(
    state: PumpCriticalErrorState,
    pumpModel: KnownDeviceModel?,
    sendMessage: ((String, ByteArray) -> Unit)?,
    modifier: Modifier = Modifier,
    /** Leads to the page for a new pairing code. Only the setup has one. */
    onNewCode: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var details by remember { mutableStateOf(false) }
    val severity = state.presentation.severity
    val tone = when (severity) {
        Severity.TRANSIENT -> CxTone.NEUTRAL
        Severity.ACTIONABLE -> CxTone.WARNING
        Severity.FATAL -> CxTone.DANGER
    }

    val cannotBegin = state.presentation.name == "PAIRING_CANNOT_BEGIN"
    // Pair Device on a t:slim X2 makes a new code. Trying again would send the old one again. A Mobi keeps its PIN.
    val newCode = onNewCode?.takeIf { cannotBegin && pumpModel != KnownDeviceModel.MOBI }
    val actions = when {
        newCode != null -> emptyList()
        cannotBegin && pumpModel != KnownDeviceModel.MOBI -> listOf(ErrorAction.Retry, ErrorAction.RepairPump)
        else -> state.presentation.actions
    }

    CxBanner(
        title = state.presentation.headline,
        text = when {
            !cannotBegin || newCode != null -> state.presentation.body
            pumpModel == KnownDeviceModel.MOBI -> null // it has no screen to open
            else -> "The pump refused the connection."
        },
        tone = tone,
        icon = if (severity == Severity.FATAL) Icons.Rounded.ErrorOutline else Icons.Rounded.BluetoothDisabled,
        modifier = modifier,
    ) {
        if (cannotBegin) {
            // The two pumps are paired in different ways.
            val steps = if (pumpModel == KnownDeviceModel.MOBI) listOf(
                "Place the Mobi on the wireless charging pad.",
                "Make sure it is turned on and charging.",
                "Pick it up, wait a moment, then double-tap the T button when prompted.",
            ) else if (newCode != null) listOf(
                "On your pump, open Options, Device Settings, Bluetooth Settings.",
                "Tap Pair Device and confirm OK to show a new pairing code. Leave it open.",
                "Tap Enter the new code below. The pump you picked stays.",
            ) else listOf(
                "Tap \"Try again\". The pump may only have been busy.",
                "If this comes back, the pump has forgotten this phone. Tap Pair the pump again and follow the steps.",
            )
            NumberedSteps(steps, tone)
        }

        val facts = listOfNotNull(
            // Anything newer than a minute is only noise next to a live error.
            "Last seen ${ReadingAge.words(state.lastSeenAt)}".takeIf { Duration.between(state.lastSeenAt, Instant.now()).toMillis() >= 60_000 },
            "Happened ${state.occurrences} times".takeIf { state.occurrences > 1 },
        )
        if (facts.isNotEmpty()) {
            Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = tone.onSoft())
        }

        if (newCode != null) {
            Spacer(Modifier.height(4.dp))
            CxButton("Enter the new code", onClick = newCode, modifier = Modifier.fillMaxWidth())
        }
        if (actions.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEachIndexed { i, action ->
                    CxButton(
                        actionLabel(action),
                        onClick = { runErrorAction(context, action, state, sendMessage) },
                        style = if (i == 0) CxButtonStyle.PRIMARY else CxButtonStyle.TONAL,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (severity == Severity.FATAL) {
            CxButton(
                if (details) "Hide details" else "Show details",
                onClick = { details = !details },
                style = CxButtonStyle.TEXT,
                modifier = Modifier.fillMaxWidth(),
            )
            if (details) {
                Text(errorDetails(state), style = MaterialTheme.typography.bodySmall, color = tone.onSoft())
            }
        }
    }
}

/** Steps to follow in order, one per line. */
@Composable
internal fun NumberedSteps(steps: List<String>, tone: CxTone, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        steps.forEachIndexed { i, step ->
            Row {
                Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, color = tone.onSoft(), modifier = Modifier.width(with(LocalDensity.current) { 20.sp.toDp() }))
                Text(step, style = MaterialTheme.typography.bodyMedium, color = tone.onSoft(), modifier = Modifier.weight(1f))
            }
        }
    }
}

private fun errorDetails(state: PumpCriticalErrorState): String = with(state.presentation) {
    listOfNotNull(
        "name: $name",
        "message: $rawMessage".takeIf { rawMessage.isNotBlank() },
        "extra: $extra".takeIf { extra.isNotBlank() },
        errorCodeId?.let { "errorCodeId: $it" },
        requestCodeId?.let { "requestCodeId: $it" },
        initiatingMessageClass?.let { "initiatingMessage: $it" },
    ).joinToString("\n")
}

private fun actionLabel(action: ErrorAction): String = when (action) {
    is ErrorAction.Retry -> "Try again"
    is ErrorAction.RepairPump -> "Pair the pump again"
    is ErrorAction.OpenBluetoothSettings -> "Open Bluetooth settings"
    is ErrorAction.OpenTconnectAppInfo -> "Open the Tandem app's info"
    is ErrorAction.EnableConnectionSharing -> "Turn on connection sharing"
    is ErrorAction.CopyDiagnostics -> "Copy details"
}

internal fun openBluetoothSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Bluetooth settings unavailable", Toast.LENGTH_SHORT).show()
    }
}

private fun runErrorAction(
    context: Context,
    action: ErrorAction,
    state: PumpCriticalErrorState,
    sendMessage: ((String, ByteArray) -> Unit)?,
) {
    when (action) {
        is ErrorAction.Retry -> {
            // Triggers CommService to drop and reconnect the pump session.
            sendMessage?.invoke(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
                ?: Toast.makeText(context, "Not possible here", Toast.LENGTH_SHORT).show()
        }
        is ErrorAction.RepairPump -> {
            // The same as "Pair again" in Settings.
            try {
                Prefs(context).setPumpSetupComplete(false)
                Prefs(context).setPumpFinderPumpMac("")
                Prefs(context).setPumpFinderPairingCodeType("")
                Prefs(context).setPumpFinderServiceEnabled(true)
                Prefs(context).setCurrentPumpSid(-1)
                PumpState.resetState(context)
                sendMessage?.invoke(MessagePaths.TO_SERVER_APP_RELOAD, "".toByteArray())
                Toast.makeText(context, "Resetting pump pairing…", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Timber.e(e, "Re-pair action failed")
            }
        }
        is ErrorAction.OpenBluetoothSettings -> openBluetoothSettings(context)
        is ErrorAction.OpenTconnectAppInfo -> {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.parse("package:com.tandemdiabetes.tconnect"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(context, "Tandem app not installed", Toast.LENGTH_SHORT).show()
            }
        }
        is ErrorAction.EnableConnectionSharing -> {
            // The pref toggles the pumpx2 sharing mode; CommService reads it on next connect.
            try {
                Prefs(context).setConnectionSharingEnabled(true)
                Toast.makeText(context, "Connection sharing enabled. Reconnecting…", Toast.LENGTH_SHORT).show()
                sendMessage?.invoke(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
            } catch (e: Exception) {
                Timber.e(e, "Failed to enable connection sharing")
            }
        }
        is ErrorAction.CopyDiagnostics -> {
            val text = buildString {
                appendLine("name: ${state.presentation.name}")
                appendLine("severity: ${state.presentation.severity}")
                appendLine("rawMessage: ${state.presentation.rawMessage}")
                if (state.presentation.extra.isNotBlank()) appendLine("extra: ${state.presentation.extra}")
                state.presentation.errorCodeId?.let { appendLine("errorCodeId: $it") }
                state.presentation.requestCodeId?.let { appendLine("requestCodeId: $it") }
                state.presentation.initiatingMessageClass?.let { appendLine("initiatingMessage: $it") }
                appendLine("occurrences: ${state.occurrences}")
                appendLine("firstSeenAt: ${state.firstSeenAt}")
                appendLine("lastSeenAt: ${state.lastSeenAt}")
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ControlX2 diagnostics", text))
            Toast.makeText(context, "Details copied", Toast.LENGTH_SHORT).show()
        }
    }
}
