package com.jwoglom.controlx2.presentation.ui.profiles

import android.text.format.DateFormat
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxButton
import com.jwoglom.controlx2.presentation.design.WxChangeQuestion
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.presentation.LifecycleStateObserver
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.profiles.ProfilesReader
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.makeActive
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import kotlinx.coroutines.delay

/**
 * The profiles: the one in use with its basal rates, the others by name. Another profile can be made the active one
 * only on a pump that takes it (a Mobi), after a question, and the page then shows what the pump has.
 */
@Composable
fun ProfilesScreen(sendPumpCommands: (SendType, List<Message>) -> Unit) {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preview = LocalInspectionMode.current
    val send by rememberUpdatedState(sendPumpCommands)
    val link = rememberPumpLink()
    val connected = link == PumpLink.CONNECTED
    val mobi = isMobi()
    val own = watchHoldsLink()
    val stored by ds.idpManager.observeAsState()

    val reader = remember(ds) {
        ProfilesReader(
            scope, ds.idpManager,
            send = { type, messages -> send(type, messages) },
            connected = { preview || (ds.pumpConnected.value == true && ds.phoneAnswers.value != false && (!own || WearPrefs(context).serviceEnabled())) },
        )
    }
    // On opening, on coming back to the front and after a reconnect. Two of these at once still read only once.
    LifecycleStateObserver(lifecycleOwner = LocalLifecycleOwner.current, onStop = reader::stop) { reader.readUnlessReading() }
    LaunchedEffect(connected) { if (connected) reader.readUnlessReading() }
    LaunchedEffect(stored) { reader.onStoreChanged() }
    LaunchedEffect(intervalOf(60)) { reader.tick() }

    val change = rememberPumpChange(sendPumpCommands)
    var asking by remember { mutableStateOf<PumpProfile?>(null) }
    // Whatever came of a switch, the pump is asked what it holds now.
    LaunchedEffect(change.state) {
        if (change.state == ChangeState.Done || change.state is ChangeState.Refused || change.state == ChangeState.Silence) {
            delay(300) // the pump needs a moment before it reports the new value
            reader.read(SendType.BUST_CACHE)
        }
    }

    val profiles = reader.profiles
    val target = asking
    val from = profiles?.let { activeAndOthers(it).first }
    if (target != null) {
        val q = switchQuestion(from, target)
        // The request names the place of the profile on the pump, and the question what is in both. While the profiles are
        // read again there is nothing to compare with, and the last complete set stands.
        val overtaken = rememberOvertaken(from to profiles?.firstOrNull { it.id == target.id }, key = target)
        WxChangeQuestion(
            change, title = q.title, text = q.text, confirmText = q.confirm, doneText = q.done,
            icon = Icons.Rounded.Person,
            onConfirm = { change.send(target.makeActive()) },
            onClose = { asking = null },
            overtaken = "A profile".takeIf { overtaken },
        )
        return
    }

    ProfilesContent(
        profiles = profiles,
        reading = reader.phase == ProfilesReader.Phase.READING,
        noAnswer = reader.phase == ProfilesReader.Phase.NO_ANSWER,
        connected = connected,
        mobi = mobi,
        is24h = DateFormat.is24HourFormat(context),
        onSwitch = { asking = it },
        onRead = { reader.read(SendType.BUST_CACHE) },
    )
}

/** The page, given everything: the part that is drawn in pictures. */
@Composable
internal fun ProfilesContent(
    profiles: List<PumpProfile>?,
    reading: Boolean,
    noAnswer: Boolean,
    connected: Boolean,
    mobi: Boolean,
    is24h: Boolean,
    onSwitch: (PumpProfile) -> Unit,
    onRead: () -> Unit,
) {
    val empty = profilesEmpty(profiles != null, reading, noAnswer, connected)
    if (empty != null) {
        val (title, text) = profilesEmptyWords(empty)
        when (empty) {
            ProfilesEmpty.READING -> WxLoading(title)
            else -> WxStill(bottomSpace = 8.dp) {
                WxEmpty(
                    if (empty == ProfilesEmpty.OUT_OF_REACH) Icons.Rounded.BluetoothDisabled else Icons.Rounded.HourglassEmpty,
                    title, text = text, tone = WxTone.WARNING,
                )
                if (empty == ProfilesEmpty.NO_ANSWER) WxButton("Try again", onRead, Modifier.padding(top = 6.dp))
            }
        }
        return
    }
    val all = profiles.orEmpty()
    val (active, others) = activeAndOthers(all)
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    WxList(title = "Profiles") {
        if (!connected) item {
            WxRow("Out of reach", side, Icons.Rounded.BluetoothDisabled, note = "This was so when last read.", tone = WxTone.WARNING)
        } else if (reading) item {
            WxRow("Checking the pump", side, Icons.Rounded.HourglassEmpty, dimmed = true)
        } else if (noAnswer) item {
            WxRow("No answer", side, Icons.Rounded.Refresh, note = "Showing what was read before. Tap to ask again.", tone = WxTone.WARNING, onClick = onRead)
        }
        if (active != null) {
            val line = profileLine(active, is24h)
            item { WxGroupTitle("In use") }
            item { WxRow(line.name, side, Icons.Rounded.Person, tone = WxTone.ACCENT, note = "${line.perDay} u a day") }
            line.segments.forEach { s ->
                item { WxRow(s.range, side, value = s.rate, unit = "u/h", dimmed = !connected) }
            }
        }
        if (others.isNotEmpty()) {
            item { WxGroupTitle(if (active == null) "Profiles" else "Others") }
            others.forEach { p ->
                val can = mayAskSwitch(mobi, connected, reading, p)
                item {
                    WxRow(
                        p.name, side, Icons.Rounded.Person, value = twoDecimals(p), unit = "u/day",
                        note = if (can) "Tap to switch" else null, quiet = can,
                        dimmed = !connected, clickLabel = if (can) "Switch to ${p.name}" else null,
                        onClick = if (can) ({ onSwitch(p) }) else null,
                    )
                }
            }
        }
        if (active == null && others.isEmpty()) item {
            WxEmpty(Icons.Rounded.Person, "No profiles", text = "The pump sent none.")
        }
        profilesFootnote(mobi)?.let { text ->
            item {
                Text(
                    text, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

private fun twoDecimals(p: PumpProfile) = profileLine(p, false).perDay
