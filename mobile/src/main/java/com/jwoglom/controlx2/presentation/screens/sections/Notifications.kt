package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxRefreshBox
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.StayAtTop
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.AlertCard
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.AlertsFootnote
import com.jwoglom.controlx2.shared.alerts.AlertsMode
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.AlertsUnknown
import com.jwoglom.controlx2.shared.alerts.CLEAR_ON_PUMP
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.NoAlerts
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.alerts.alertsByKind
import com.jwoglom.controlx2.shared.alerts.alertsKnowledge
import com.jwoglom.controlx2.shared.alerts.alertsMode
import com.jwoglom.controlx2.shared.alerts.canClearFromPhone
import com.jwoglom.controlx2.shared.alerts.clearRequests
import com.jwoglom.controlx2.shared.alerts.mayCallItEmpty
import com.jwoglom.controlx2.shared.alerts.missingWords
import com.jwoglom.controlx2.shared.alerts.offlineEmptyWords
import com.jwoglom.controlx2.shared.alerts.requiredAnswers
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/**
 * The Alerts tab: what the pump reports now, most serious first. The frame draws the title.
 *
 * "No alerts" is said only while the pump has answered every question in this visit, and lately. A visit begins when the
 * page opens, comes back to the front, or the link comes back. Before that the page says it is asking, and when the pump
 * is out of reach it says so and keeps the last list, marked as old.
 */
@Composable
fun Notifications(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    /** For pictures: act as if the pump has been silent for a while. */
    waitedLongPreview: Boolean = false,
) {
    val ds = LocalDataStore.current
    val bundle by ds.notificationBundle.observeAsState()
    val connected by ds.pumpConnected.observeAsState()
    val mobi = isMobi()
    val picture = LocalInspectionMode.current
    val isConnected = connected == true

    val refresh = rememberPumpRefresh(notificationsFields, sendPumpCommands) { notificationsCommands() }

    // Time does not pass in a picture, so a picture counts every answer as given in this visit.
    var openedAt by remember { mutableStateOf(if (picture) Instant.EPOCH else Instant.now()) }
    LifecycleStateObserver(onStop = {}) { if (!picture) openedAt = Instant.now() }
    var wasConnected by remember { mutableStateOf(isConnected) }
    LaunchedEffect(isConnected) {
        if (isConnected && !wasConnected && !picture) {
            openedAt = Instant.now()
            // On a reconnect the shared refresh is content with stored answers. This page is not.
            refresh.refresh()
        }
        wasConnected = isConnected
    }
    intervalOf(10) // answers grow old while nothing else happens
    val now = Instant.now()
    val knowledge = alertsKnowledge(bundle?.lastUpdatedTimes.orEmpty(), openedAt, now, requiredAnswers(toldApiVersion()))
    // In a picture the wait is not lived through: some answers in and some missing means it was long.
    var waited by remember { mutableStateOf(if (waitedLongPreview || (picture && knowledge.heardAnything)) Duration.ofSeconds(30) else Duration.ZERO) }
    LaunchedEffect(knowledge.complete, isConnected) {
        if (picture) return@LaunchedEffect
        waited = Duration.ZERO
        while (!knowledge.complete && isConnected) {
            delay(1000)
            waited = waited.plusSeconds(1)
        }
    }
    val mode = alertsMode(isConnected, knowledge, waited)

    val entries = remember(bundle) { alertEntries(bundle?.get().orEmpty()) }

    val change = rememberPumpChange(sendPumpCommands)
    var clearing by remember { mutableStateOf<Pair<AlertEntry, List<Message>>?>(null) }

    CxRefreshBox(
        refreshing = refresh.refreshing && isConnected,
        onRefresh = { refresh.refresh() },
        topInset = innerPadding.calculateTopPadding(),
    ) {
        val list = rememberLazyListState()
        StayAtTop(list)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = CxSpace.Screen,
                end = CxSpace.Screen,
                top = 4.dp,
                bottom = innerPadding.calculateBottomPadding() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(CxSpace.Cards),
            // The list starts under the title line, so what scrolls up is cut off there and never runs through the title.
            modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()),
        ) {
            val lastRead = knowledge.oldestAnswer?.let { ReadingAge.words(it, now) }

            when (mode) {
                AlertsMode.OFFLINE -> item("offline") {
                    CxBanner(
                        title = "The pump is out of reach",
                        text = when {
                            // Then the page under it says what is known.
                            entries.isEmpty() -> "Alerts cannot be read until it is back." + if (knowledge.everythingRead) " They were last read $lastRead." else ""
                            knowledge.everythingRead -> "What is below was last read $lastRead and may have changed."
                            else -> "Never read: ${missingWords(knowledge.neverRead)}. What is below was last read $lastRead and may have changed."
                        },
                        tone = CxTone.WARNING,
                    )
                }
                AlertsMode.SLOW -> item("slow") {
                    CxBanner(
                        title = "The pump has not answered everything",
                        text = "Still waiting for: ${missingWords(knowledge.missing)}. " +
                            (if (entries.isEmpty()) "So this page cannot say yet whether there are alerts." else "What is listed may be incomplete.") +
                            " Pull down to ask again.",
                        tone = CxTone.WARNING,
                    )
                }
                AlertsMode.ASKING -> if (entries.isEmpty()) item("asking") {
                    Box(Modifier.fillMaxWidth().fillParentMaxHeight(0.6f), contentAlignment = Alignment.Center) { CxLoading("Asking the pump") }
                } else item("asking") { CxLoading("Asking the pump", Modifier.padding(vertical = 4.dp)) }
                AlertsMode.LIVE -> {}
            }

            if (mayCallItEmpty(mode, entries)) {
                item("none") { NoAlerts(lastRead?.let { "Checked $it" }, Modifier.fillParentMaxHeight(0.75f)) }
            } else if (entries.isEmpty() && mode == AlertsMode.OFFLINE) {
                item("none-old") {
                    val (title, text) = offlineEmptyWords(knowledge)
                    AlertsUnknown(title, text, Modifier.fillParentMaxHeight(0.6f))
                }
            }

            if (entries.isEmpty() && mode == AlertsMode.SLOW) item("none-yet") {
                AlertsUnknown(
                    "Not known yet", "Look at the pump's own screen if it beeps or vibrates.",
                    Modifier.fillParentMaxHeight(0.6f), icon = Icons.Rounded.HourglassEmpty,
                )
            }

            alertsByKind(entries).forEach { (kind, group) ->
                item("title-${kind.name}") { CxSectionTitle(kind.heading, place = CxTitlePlace.OWN_ITEM) }
                items(group, key = { "${it.kind.name}-${it.title}" }) { entry ->
                    AlertCard(
                        entry,
                        old = mode == AlertsMode.OFFLINE,
                        onClear = if (canClearFromPhone(mobi, entry) && mode != AlertsMode.OFFLINE) {
                            {
                                // What the dialog shows is what is sent: worked out once, here.
                                clearRequests(entry)?.let { clearing = entry to it }
                            }
                        } else null,
                    )
                }
            }

            if (entries.isNotEmpty()) {
                item("footnote") {
                    AlertsFootnote(
                        listOfNotNull(
                            if (!mobi) CLEAR_ON_PUMP else null,
                            if (mode == AlertsMode.LIVE && lastRead != null) "Checked $lastRead" else null,
                        ).joinToString("\n"),
                    )
                }
            }
        }
    }

    clearing?.let { (entry, requests) ->
        // Only the alert that was asked about is cleared: if the pump no longer reports it, or the page was put away
        // meanwhile, what the question holds may be another one by now.
        val gone = entries.none { it.kind == entry.kind && it.title == entry.title }
        val overtaken = rememberOvertaken(Unit, change, key = clearing) || (gone && !change.busy)
        CxChangeDialog(
            change,
            title = "Clear ${entry.title.lowercaseFirstLetter()}?",
            text = "The pump is asked to clear it. It leaves this list only when the pump no longer reports it.",
            confirmText = "Clear on pump",
            doneText = "The pump accepted. Checking the list.",
            confirmEnabled = !overtaken,
            onConfirm = { change.send(requests, thenRead = notificationsCommands()) },
            onClose = { clearing = null },
            content = overtakenContent(overtaken, "The alert"),
        )
    }
}

/** "Occlusion" to "occlusion" for a sentence, but "CGM error" stays as it is. */
private fun String.lowercaseFirstLetter(): String =
    if (length > 1 && this[1].isUpperCase()) this else replaceFirstChar { it.lowercase() }

fun notificationsApiVersion(): ApiVersion = PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()

/**
 * What the Alerts page asks. As before, plus the reminders. A request this pump's software does not know is left out,
 * and asked again each time because the software version is known only once the pump has answered.
 */
fun notificationsCommands(): List<Message> {
    val api = notificationsApiVersion()
    return listOf(
        HomeScreenMirrorRequest(),
        *NotificationBundle.allRequests().toTypedArray(),
        ReminderStatusRequest(),
    ).filter { msg -> !msg.props().minApi.get().greaterThan(api) }
}

/** Written whenever the pump answers, so the page counts as loaded once the first answer arrived. */
val notificationsFields = listOf(
    dataStore.notificationBundle
)

@Preview(showBackground = true)
@Composable
internal fun NotificationsDefaultPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    Notifications(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> })
}

@Preview(showBackground = true)
@Composable
internal fun NotificationsDefaultPreview_WithNotifications() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    Notifications(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> })
}
