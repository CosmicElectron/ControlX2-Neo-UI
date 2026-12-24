package com.jwoglom.controlx2.presentation.screens.sections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.Aftermath
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ChangesPossible
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.NewProfilePage
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfilePage
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfilesListPage
import com.jwoglom.controlx2.shared.profiles.ProfilesReader.Phase
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.SegmentEditorPage
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.is24h
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.readAtText
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import kotlinx.coroutines.delay
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.profiles.ProfilesReader

/** Where the user is inside the profiles. */
private sealed interface Place {
    data object All : Place
    data class Profile(val id: Int) : Place

    /** [index] null is a new segment. */
    data class Segment(val profileId: Int, val index: Int?) : Place
    data object NewProfile : Place
}

/** A change the pump said yes to, which has to be there when the profile is read back. */
private data class Expected(val profileId: Int, val segment: SegmentValues, val doneText: String)

/**
 * The insulin profiles: a list, one profile, and the forms that change it.
 *
 * Every opening and every pull reads all profiles from the pump. That reading is also what sends them on to the user's
 * own server (MainActivity does it once the last answer is in), so it must not be cut short.
 */
@Composable
fun ProfileActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    navigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val scope = rememberCoroutineScope()
    val preview = LocalInspectionMode.current
    val send by rememberUpdatedState(sendPumpCommands)

    val unit = ds.glucoseUnitPreference.observeAsState().value ?: GlucoseUnit.MGDL
    val connected by ds.pumpConnected.observeAsState()
    val stored by ds.idpManager.observeAsState()
    val mobi = isMobi()

    val reader = remember(ds) {
        ProfilesReader(
            scope, ds.idpManager,
            send = { type, messages -> send(type, messages) },
            connected = { ds.pumpConnected.value == true && (preview || Prefs(context).serviceEnabled()) },
        )
    }
    var changesSent by remember { mutableIntStateOf(0) }
    val change = rememberPumpChange { type, messages ->
        changesSent++
        send(type, messages)
    }

    // On opening, on coming back to the front and after a reconnect. Two of these at once still read only once.
    LifecycleStateObserver(onStop = reader::stop) { reader.readUnlessReading() }
    LaunchedEffect(connected) { if (connected == true) reader.readUnlessReading() }
    LaunchedEffect(stored) { reader.onStoreChanged() }
    LaunchedEffect(intervalOf(60)) { reader.tick() }

    // Whatever came of a change, the pump is asked what it holds now.
    var changesReadBack by remember { mutableIntStateOf(0) }
    val readingBack = changesSent > changesReadBack
    LaunchedEffect(changesSent, change.busy) {
        if (readingBack && !change.busy) {
            delay(300) // the pump needs a moment before it reports the new value
            reader.read(SendType.BUST_CACHE)
            changesReadBack = changesSent
        }
    }
    var expected by remember { mutableStateOf<Expected?>(null) }
    var missing by remember { mutableStateOf<Expected?>(null) }
    LaunchedEffect(reader.readAt) {
        fun isThere(e: Expected) = reader.profiles?.firstOrNull { it.id == e.profileId }?.segments?.contains(e.segment) == true
        // A later reading can show what the first one did not. Then the red notice goes, and the change counts as made.
        missing?.takeIf(::isThere)?.let {
            missing = null
            CxNotices.show(it.doneText)
        }
        val e = expected ?: return@LaunchedEffect
        expected = null
        if (isThere(e)) CxNotices.show(e.doneText) else missing = e
    }

    val possible = when {
        !Prefs(context).insulinDeliveryActions() -> ChangesPossible.DELIVERY_ACTIONS_OFF
        connected != true -> ChangesPossible.NOT_CONNECTED
        // Only on top of what the pump holds right now.
        reader.phase != Phase.IDLE || readingBack || reader.readAt == null -> ChangesPossible.READING
        else -> ChangesPossible.YES
    }

    var place by remember { mutableStateOf<Place>(Place.All) }
    fun up() {
        when (val p = place) {
            Place.All -> navigateBack()
            is Place.Segment -> place = Place.Profile(p.profileId)
            is Place.Profile, Place.NewProfile -> place = Place.All
        }
    }
    BackHandler(enabled = place != Place.All, onBack = { up() })

    val here = place
    val openId = when (here) {
        is Place.Profile -> here.id
        is Place.Segment -> here.profileId
        else -> null
    }
    val profile = reader.profiles?.firstOrNull { it.id == openId }
    val refreshing = reader.phase == Phase.READING && reader.profiles != null

    when {
        here == Place.NewProfile -> NewProfilePage(unit, possible, change, innerPadding, onClose = { up() })

        here is Place.Segment && profile != null -> SegmentEditorPage(
            profile, here.index, unit, possible, change, innerPadding,
            onAccepted = { segment ->
                expected = Expected(profile.id, segment, if (here.index == null) "Segment added" else "Segment changed")
                missing = null
                place = Place.Profile(profile.id)
            },
            onClose = { up() },
        )

        here is Place.Profile && profile != null -> ProfilePage(
            profile, unit, refreshing, possible, mobi, change,
            aftermath = when (profile.id) {
                expected?.profileId -> Aftermath.CHECKING
                missing?.profileId -> Aftermath.MISSING
                else -> Aftermath.NONE
            },
            unansweredSince = if (reader.phase == Phase.NO_ANSWER) readAtText(reader.readAt, is24h()) ?: "earlier" else null,
            innerPadding = innerPadding,
            onRefresh = { reader.read(SendType.BUST_CACHE) },
            onEdit = { if (mobi) place = Place.Segment(profile.id, it) },
            onAdd = { if (mobi) place = Place.Segment(profile.id, null) },
            onBack = { up() },
        )

        // Also when the profile that was open is gone from the pump.
        else -> ProfilesListPage(
            reader, refreshing, possible, mobi, unit, innerPadding,
            onRefresh = { reader.read(SendType.BUST_CACHE) },
            onOpen = { place = Place.Profile(it.id) },
            onNew = { if (mobi) place = Place.NewProfile },
            onBack = navigateBack,
        )
    }
}

@Preview
@Composable
internal fun ProfileActionsDefaultPreview() = CxPreview {
    val ds = LocalDataStore.current
    setUpPreviewState(ds)
    ds.idpManager.value = listOf(
        ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0),
        IDPSettingsResponse(0, "Weekday", 2, 300, 25_000, true),
        IDPSegmentResponse(0, 0, 0, 800, 10_000, 110, 50, 15),
        IDPSegmentResponse(0, 1, 360, 1_050, 8_500, 110, 45, 15),
    ).fold(IDPManager()) { manager, message -> idpManagerAfter(manager, message) }
    ProfileActions(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, navigateBack = {})
}
