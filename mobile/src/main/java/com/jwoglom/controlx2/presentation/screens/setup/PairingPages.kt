package com.jwoglom.controlx2.presentation.screens.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.components.NumberedSteps
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType

/* What each page of the wizard shows. The pages know nothing of stages, preferences or messages. */

internal fun LazyListScope.permissionsPage(phone: PhoneState) {
    item("head") {
        when {
            !phone.pumpAllowed -> Headline("Android has to allow this", "Without these the app cannot reach the pump. Android asks you about each of them.")
            !phone.locationOn -> Headline("Location is off", "This version of Android finds no Bluetooth devices while the phone's location is switched off.")
            else -> Headline("Notifications are off", "The pump can be paired without notifications, but you would miss what the app has to tell you.")
        }
    }
    item("list") {
        CxRowCard {
            CxRow(
                "Nearby devices",
                subtitle = "To find the pump and talk to it over Bluetooth.",
                icon = Icons.Rounded.Bluetooth,
                trailing = { AllowedMark(phone.nearbyAllowed) },
            )
            if (phone.locationNeeded) {
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    "Location",
                    subtitle = "This version of Android asks for it with Bluetooth searches. The app never reads where you are.",
                    icon = Icons.Rounded.LocationOn,
                    trailing = { AllowedMark(phone.locationAllowed && phone.locationOn) },
                )
            }
            CxDivider(inset = CxRowTextInset)
            CxRow(
                "Notifications",
                subtitle = "To approve a bolus, and to see how the pump link is doing.",
                icon = Icons.Rounded.Notifications,
                trailing = { AllowedMark(phone.notificationsAllowed) },
            )
        }
    }
    if (!phone.pumpAllowed || !phone.notificationsAllowed) item("hint") {
        Text(
            "If nothing happens when you tap Allow, Android has stopped asking. Then allow it on the app's page in Android's settings, under Permissions.",
            style = MaterialTheme.typography.bodySmall,
            color = Cx.colors.textMuted,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun PermissionsButtons(
    phone: PhoneState,
    onAllow: () -> Unit,
    onSettings: () -> Unit,
    onLocation: () -> Unit,
    onWithoutNotifications: () -> Unit,
) {
    if (phone.pumpAllowed && !phone.locationOn) {
        CxButton("Turn on location", onClick = onLocation, modifier = Modifier.fillMaxWidth())
        return
    }
    CxButton("Allow", onClick = onAllow, modifier = Modifier.fillMaxWidth())
    CxButton("Open Android's settings", onClick = onSettings, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
    if (phone.pumpAllowed) {
        CxButton("Go on without notifications", onClick = onWithoutNotifications, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

internal fun LazyListScope.bluetoothOffPage() {
    item("picture") {
        Box(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 22.dp), contentAlignment = Alignment.Center) {
            CxIconTile(Icons.Rounded.BluetoothDisabled, tone = CxTone.WARNING, size = 72.dp)
        }
    }
    item("head") {
        Headline("Bluetooth is off", "The app talks to the pump over Bluetooth. It goes on by itself once Bluetooth is on.", centered = true)
    }
}

internal fun LazyListScope.findPage(mobi: Boolean, onMobi: (Boolean) -> Unit, starting: Boolean, known: Int, picture: Boolean) {
    if (picture) item("picture") { SearchingPicture() }
    item("head") {
        Headline(
            "Get your pump ready",
            when {
                known == 1 -> "One pump was found. The app keeps looking for more."
                known > 1 -> "$known pumps were found. The app keeps looking for more."
                starting -> "The app is starting its search. You can do this on the pump meanwhile:"
                else -> "The app is looking for pumps nearby. It goes on by itself as soon as it hears yours."
            },
            centered = true,
        )
    }
    item("which") {
        CxSegmented(
            options = listOf(false, true),
            selected = mobi,
            onSelect = onMobi,
            label = { if (it) "Mobi" else "t:slim X2" },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    item("steps") { StepsCard(findSteps(mobi)) }
}

internal fun LazyListScope.pickPage(pumps: List<Pair<String, String>>, chosenBefore: String?, onPick: (Pair<String, String>) -> Unit) {
    item("head") {
        Headline(
            if (pumps.size == 1) "Is this your pump?" else "Which one is your pump?",
            "The numbers are the last three of its serial number. The pump shows it under *OPTIONS*, *My Pump*, *Pump Info*.",
        )
    }
    items(pumps, key = { it.second }) { pump ->
        CxCard(onClick = { onPick(pump) }, contentPadding = PaddingValues(0.dp)) {
            CxRow(
                foundPumpName(pump.first),
                subtitle = pump.second,
                icon = CxIcons.Pump,
                tone = CxTone.ACCENT,
                modifier = Modifier.padding(vertical = 8.dp),
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (chosenBefore != null && pump.second.equals(chosenBefore, ignoreCase = true)) CxPill("Picked before")
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Cx.colors.textMuted, modifier = Modifier.padding(start = 6.dp).size(22.dp))
                    }
                },
            )
        }
    }
    item("more") {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(15.dp), color = Cx.colors.textMuted, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Looking for more pumps", style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
        }
    }
}

internal fun LazyListScope.codeKindPage(usedBefore: PairingCodeType?, onChoose: (PairingCodeType) -> Unit) {
    item("head") {
        Headline(
            "What does the code look like?",
            "The one on the pump's *Pairing Code* screen. If it is not there: *OPTIONS*, *Device Settings*, *Bluetooth Settings*, *Pair Device*. If it shows *Unpair Device*, tap that first.",
        )
    }
    item("short") {
        KindCard("6 digits", "Pump software 7.7 and newer", "123456", usedBefore == PairingCodeType.SHORT_6CHAR) { onChoose(PairingCodeType.SHORT_6CHAR) }
    }
    item("long") {
        KindCard("16 letters and numbers", "Older pump software", "aB3d-Ef5g\nH7jK-9mNp", usedBefore == PairingCodeType.LONG_16CHAR) { onChoose(PairingCodeType.LONG_16CHAR) }
    }
}

@Composable
private fun KindCard(title: String, text: String, example: String, usedBefore: Boolean, onClick: () -> Unit) {
    CxCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PumpCodePicture(example, Modifier.width(144.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
                if (usedBefore) CxPill("Picked before", Modifier.padding(top = 4.dp))
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Cx.colors.textMuted, modifier = Modifier.size(22.dp))
        }
    }
}

internal class CodeEntry(
    val kind: PairingCodeType,
    val mobi: Boolean,
    val code: String,
    val problem: String?,
    val savedFromBefore: Boolean,
    /** The pump was not asked although a code was given. */
    val noAnswer: Boolean,
    /** The code before this one is of no use any more. */
    val again: Boolean = false,
)

internal fun LazyListScope.codePage(
    entry: CodeEntry,
    onCode: (String) -> Unit,
    onPair: () -> Unit,
    onPaste: () -> Unit,
    onOtherKind: (() -> Unit)?,
    onRestartLink: () -> Unit,
) {
    item("head") {
        Headline(
            if (entry.mobi) "Enter the pump's PIN" else if (entry.again) "Enter the new code" else "Enter the pairing code",
            if (entry.mobi) "Six digits, printed on the pump next to the cartridge."
            else if (entry.again) "On the pump: *OPTIONS*, *Device Settings*, *Bluetooth Settings*, *Pair Device*. Leave the *Pairing Code* screen open. The code works for five minutes, and the cross cancels it."
            else "Leave the *Pairing Code* screen open on the pump. The code works for five minutes, and the cross cancels it.",
        )
    }
    item("code") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            PairingCodeBoxes(entry.kind, entry.code, onCode, onDone = onPair, isError = entry.problem != null)
            val note = entry.problem ?: when {
                entry.savedFromBefore -> "This code was saved earlier. Clear it if the pump shows another one."
                entry.kind == PairingCodeType.LONG_16CHAR -> "Capitals count. Type it exactly as the pump shows it."
                else -> null
            }
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (entry.problem != null) Cx.colors.danger else Cx.colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
    item("tools") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CxButton("Paste", onClick = onPaste, style = CxButtonStyle.TONAL, icon = Icons.Rounded.ContentPaste, modifier = Modifier.weight(1f))
            CxButton("Clear", onClick = { onCode("") }, style = CxButtonStyle.TONAL, enabled = entry.code.isNotEmpty(), modifier = Modifier.weight(1f))
        }
    }
    if (onOtherKind != null) {
        item("other") {
            CxButton(
                if (entry.kind == PairingCodeType.LONG_16CHAR) "My code has 6 digits" else "My code has 16 letters and numbers",
                onClick = onOtherKind,
                style = CxButtonStyle.TEXT,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (entry.noAnswer) {
        item("no-answer") {
            CxBanner(
                "The pump has not reacted",
                text = "The code is saved. Restart the link, and the app gives it to the pump by itself.",
                tone = CxTone.WARNING,
            ) {
                CxButton("Restart the link", onClick = onRestartLink, style = CxButtonStyle.TONAL, icon = Icons.Rounded.RestartAlt, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

internal fun LazyListScope.mobiChargerPage() {
    item("picture") { SearchingPicture() }
    item("head") { Headline("Put the Mobi on its charging pad", "Check that it is on and charging. The app goes on by itself when the pump says it is there.", centered = true) }
}

internal fun LazyListScope.mobiTapPage() {
    item("picture") { SearchingPicture() }
    item("head") { Headline("Pick it up and tap twice", "The pump was found. Take it off the pad, wait a second, then double-tap its T button.", centered = true) }
}

internal fun LazyListScope.connectPage(pumpName: String?, progress: List<Pair<String, Progress>>, dropped: Boolean, starting: Boolean, picture: Boolean, mobi: Boolean) {
    if (picture) item("picture") { LinkPicture(dropped) }
    item("head") {
        Headline(
            when {
                dropped -> "The connection dropped"
                starting -> "Getting ready to connect"
                pumpName != null -> "Connecting to $pumpName"
                else -> "Connecting to the pump"
            },
            if (dropped) "The app is trying again by itself. Keep the phone next to the pump."
            else if (mobi) "Keep the phone next to the pump."
            else "Keep the phone next to the pump and leave its *Pairing Code* screen open.",
            centered = true,
        )
    }
    item("progress") { ProgressCard(progress, note = "If Android asks whether to pair with the pump, tap Pair.") }
}

internal fun LazyListScope.wrongCodePage(mobi: Boolean) {
    item("head") {
        Headline(
            "The code was not accepted",
            if (mobi) "It was not the pump's PIN, or the connection broke while it was being checked."
            else "It had a typing mistake, it was older than five minutes, or the connection broke while the pump checked it.",
        )
    }
    item("steps") {
        StepsCard(
            if (mobi) listOf(
                "Tap *Try again*. The app restarts and looks for the pump.",
                "Pick the pump again and follow the steps.",
                "Enter the PIN printed next to the cartridge.",
            ) else listOf(
                "On the pump, close the old code with the cross. Then tap *Pair Device* for a new one, and leave it open.",
                "Tap *Try again*. The app restarts and looks for the pump.",
                "Pick the pump again and enter the new code.",
            ),
            title = "What to do now",
        )
    }
}

internal fun LazyListScope.stillBondedPage(pumpName: String?, stillThere: Boolean) {
    item("head") {
        Headline(
            "Android still has an old pairing",
            "This phone was paired with ${pumpName ?: "the pump"} before. Android has to forget that first, and only you can tell it to.",
        )
    }
    item("steps") {
        StepsCard(
            listOf(
                "Open the Bluetooth settings and find ${pumpName ?: "the pump"} in the list.",
                "Tap the gear next to it, then *Forget*.",
                "Come back here and tap *I removed it, try again*.",
            )
        )
    }
    if (stillThere) {
        item("still") {
            CxBanner("The pump is still in Android's list", text = "Remove it there first. Then try again.", tone = CxTone.WARNING)
        }
    }
    item("note") {
        Text(
            "If the code on the pump gets older than five minutes meanwhile, start over with a new one.",
            style = MaterialTheme.typography.bodySmall,
            color = Cx.colors.textMuted,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

internal fun LazyListScope.connectedPage(pumpName: String?, mobi: Boolean) {
    item("sign") {
        BigSign {
            Headline(
                if (pumpName != null) "Paired with $pumpName" else "Paired with the pump",
                if (mobi) "The app is connected and reads the pump from now on. A few choices are left."
                else "The app is connected and reads the pump from now on. If the pump shows *DEVICE PAIRED*, tap OK there. A few choices are left.",
                centered = true,
            )
        }
    }
}

/** Help that only comes after a wait, and only while the app is the one waiting. */
@Composable
internal fun HelpBanner(help: Help, waiting: WaitingFor, onBluetooth: () -> Unit, onAppSettings: () -> Unit, tandemApp: String? = null, onTandemApp: () -> Unit = {}) {
    CxBanner(
        title = help.title,
        tone = CxTone.WARNING,
        icon = Icons.Rounded.BluetoothSearching,
    ) {
        NumberedSteps(help.steps, CxTone.WARNING)
        Spacer(Modifier.height(8.dp))
        if (waiting == WaitingFor.SERVICE) {
            CxButton("Open the app's settings", onClick = onAppSettings, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
        } else {
            if (tandemApp != null) CxButton("Open $tandemApp's page", onClick = onTandemApp, style = CxButtonStyle.TONAL, modifier = Modifier.padding(bottom = 9.dp).fillMaxWidth())
            CxButton("Open Bluetooth settings", onClick = onBluetooth, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** For people who know what they do. Always last. */
@Composable
internal fun AdvancedLink(onClick: () -> Unit) =
    CxButton("Advanced pairing", onClick = onClick, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
