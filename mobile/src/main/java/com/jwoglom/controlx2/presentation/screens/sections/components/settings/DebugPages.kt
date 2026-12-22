package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxEmptyState
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxChoiceRow
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.historyLogCacheToJson
import com.jwoglom.controlx2.presentation.screens.sections.historyLogToJson
import com.jwoglom.controlx2.presentation.screens.sections.messageCacheToJson
import com.jwoglom.controlx2.presentation.screens.sections.messagePairToJson
import com.jwoglom.controlx2.presentation.screens.sections.shortHistoryLogPumpMessageTitle
import com.jwoglom.controlx2.presentation.screens.sections.shortPumpMessageDetail
import com.jwoglom.controlx2.presentation.screens.sections.shortPumpMessageTitle
import com.jwoglom.controlx2.presentation.screens.sections.verbosePumpMessage
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.pumpx2.pump.messages.Message
import kotlinx.coroutines.delay
import java.time.Instant

private fun Risk.icon() = when (this) {
    Risk.READ -> Icons.Rounded.Search
    Risk.CHANGE -> Icons.Rounded.Edit
    Risk.DELIVER -> Icons.Rounded.Warning
}

private fun Risk.tone() = when (this) {
    Risk.READ -> CxTone.NEUTRAL
    Risk.CHANGE -> CxTone.WARNING
    Risk.DELIVER -> CxTone.DANGER
}

/** The list of messages to send, with a search field. Messages that change the pump are set apart and marked. */
@Composable
fun MessagePickerPage(
    entries: List<MessageEntry>,
    onPick: (MessageEntry) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(entries, query) { searchEntries(entries, query) }
    CxPage(title = "Send a pump message", onBack = onBack) {
        item {
            CxTextField(
                label = "Search", value = query, onValueChange = { query = it },
                placeholder = "For example: temp, bolus, alarm",
                hint = "${shown.size} of ${entries.size} messages",
            )
        }
        item {
            CxBanner(
                "The pump's answer pops up in a box",
                text = "Messages that change the pump or its insulin show what is about to be sent and ask once more. The pump has to be connected.",
                tone = CxTone.ACCENT,
            )
        }
        if (shown.isEmpty()) item {
            CxEmptyState(Icons.Rounded.Search, "No message fits", text = "Try a shorter word, or part of the name.")
        }
        for (risk in Risk.values()) {
            val group = shown.filter { it.risk == risk }
            if (group.isEmpty()) continue
            item { CxSectionTitle("${risk.words} (${group.size})") }
            item {
                CxRowCard {
                    group.forEachIndexed { i, e ->
                        if (i > 0) CxDivider()
                        CxRow(
                            title = e.title, subtitle = e.name, icon = risk.icon(), tone = risk.tone(),
                            onClick = { onPick(e) },
                        )
                    }
                }
            }
        }
    }
}

/** How many rows a list shows before "Show more". Thousands of rows are of no use on a phone. */
private const val PAGE = 100

/** The pump's last answers, as the app has them, newest first. */
@Composable
fun MessageCachePage(
    sendMessage: (String, ByteArray) -> Unit,
    share: (text: String, label: String) -> Unit,
    onBack: () -> Unit,
    now: () -> Instant = { Instant.now() },
) {
    val ds = LocalDataStore.current
    val cache by ds.debugMessageCache.observeAsState()
    var more by rememberSaveable { mutableIntStateOf(1) }
    var open by remember { mutableStateOf<Pair<Message, Instant>?>(null) }
    var refreshes by remember { mutableIntStateOf(0) }
    LaunchedEffect(refreshes) { sendMessage(MessagePaths.TO_PUMP_DEBUG_MESSAGE_CACHE, "".toByteArray()) }

    val sorted = remember(cache) { cache?.sortedByDescending { it.second.epochSecond }.orEmpty() }
    CxPage(
        title = "Received messages", onBack = onBack,
        actions = {
            CxIconButton(Icons.Rounded.Refresh, "Refresh", { refreshes++ })
            CxIconButton(Icons.Rounded.Share, "Share all as JSON", { cache?.let { share(messageCacheToJson(it), "ControlX2 JSON debug data") } }, enabled = !cache.isNullOrEmpty())
        },
    ) {
        when {
            cache == null -> item { CxLoading("Asking the app for its messages") }
            sorted.isEmpty() -> item {
                CxEmptyState(Icons.Rounded.History, "No messages yet", text = "The app keeps the last answers it got from the pump. None have come in since it started.")
            }
            else -> {
                item {
                    Text(
                        "${sorted.size} messages, newest first. Tap one for everything in it.",
                        style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                item {
                    CxRowCard {
                        sorted.take(PAGE * more).forEachIndexed { i, m ->
                            if (i > 0) CxDivider()
                            CxRow(
                                title = humanName(m.first.javaClass.simpleName),
                                subtitle = ReadingAge.words(m.second, now()) + ", " + shortPumpMessageTitle(m.first) + "\n" + shortPumpMessageDetail(m.first).take(140),
                                onClick = { open = m },
                            )
                        }
                    }
                }
                if (sorted.size > PAGE * more) item {
                    CxButton("Show more", onClick = { more++ }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    open?.let { m ->
        CxDialog(
            onDismissRequest = { open = null },
            title = humanName(m.first.javaClass.simpleName),
            text = "${shortPumpMessageTitle(m.first)}, received ${m.second}",
            icon = Icons.Rounded.Build,
            content = {
                SelectionContainer {
                    Text(verbosePumpMessage(m.first), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            },
        ) {
            CxButton("Share as JSON", onClick = { share(messagePairToJson(m), "ControlX2 ${shortPumpMessageTitle(m.first)} debug data") }, modifier = Modifier.fillMaxWidth())
            CxButton("Close", onClick = { open = null }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The history logs the app has received, newest first, with a filter for one kind. */
@Composable
fun HistoryLogsPage(
    sendMessage: (String, ByteArray) -> Unit,
    share: (text: String, label: String) -> Unit,
    onBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val cache by ds.historyLogCache.observeAsState()
    val inPicture = LocalInspectionMode.current
    var waited by remember { mutableStateOf(inPicture) }
    var refreshes by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var more by rememberSaveable { mutableIntStateOf(1) }
    var open by remember { mutableStateOf<Map.Entry<Long, com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog>?>(null) }
    LaunchedEffect(refreshes) {
        sendMessage(MessagePaths.TO_PUMP_DEBUG_HISTORYLOG_CACHE, "".toByteArray())
        if (!inPicture) { delay(1500); waited = true }
    }

    val kinds = remember(cache) { cache?.values?.map { shortHistoryLogPumpMessageTitle(it) }?.toSet()?.sorted().orEmpty() }
    val shown = remember(cache, filter) {
        cache?.entries?.sortedByDescending { it.key }
            ?.filter { filter == null || shortHistoryLogPumpMessageTitle(it.value) == filter }.orEmpty()
    }
    CxPage(
        title = "Received history logs", onBack = onBack,
        actions = {
            CxIconButton(Icons.Rounded.Refresh, "Refresh", { refreshes++ })
            CxIconButton(Icons.Rounded.Share, "Share all as JSON", { cache?.let { share(historyLogCacheToJson(it), "ControlX2 History Log JSON data") } }, enabled = !cache.isNullOrEmpty())
        },
    ) {
        when {
            cache.isNullOrEmpty() && !waited -> item { CxLoading("Asking the app for its history logs") }
            cache.isNullOrEmpty() -> item {
                CxEmptyState(Icons.Rounded.History, "No history logs yet", text = "The app has not received any history entries from the pump since it started. Use \"Fetch history logs\" to ask for some.")
            }
            else -> {
                item {
                    CxRowCard {
                        CxRow(
                            title = "Show", value = filter ?: "All kinds", icon = Icons.Rounded.Tune,
                            subtitle = "${shown.size} of ${cache?.size ?: 0} entries",
                            onClick = { choosing = true },
                        )
                    }
                }
                item {
                    CxRowCard {
                        shown.take(PAGE * more).forEachIndexed { i, log ->
                            if (i > 0) CxDivider()
                            CxRow(
                                title = humanName(shortHistoryLogPumpMessageTitle(log.value)),
                                subtitle = "#${log.key}, ${log.value.pumpTimeSecInstant}\n${log.value}".take(220),
                                onClick = { open = log },
                            )
                        }
                    }
                }
                if (shown.size > PAGE * more) item {
                    CxButton("Show more", onClick = { more++ }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    if (choosing) CxDialog(
        onDismissRequest = { choosing = false },
        title = "Show which kind?",
        content = {
            Column {
                CxChoiceRow("All kinds", selected = filter == null, onClick = { filter = null; more = 1; choosing = false })
                kinds.forEach { k ->
                    CxChoiceRow(k, selected = filter == k, onClick = { filter = k; more = 1; choosing = false })
                }
            }
        },
    ) {
        CxButton("Cancel", onClick = { choosing = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }

    open?.let { log ->
        CxDialog(
            onDismissRequest = { open = null },
            title = humanName(shortHistoryLogPumpMessageTitle(log.value)),
            text = "${shortHistoryLogPumpMessageTitle(log.value)}, #${log.key}, ${log.value.pumpTimeSecInstant}",
            icon = Icons.Rounded.History,
            content = {
                SelectionContainer { Text("${log.value}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            },
        ) {
            CxButton("Share as JSON", onClick = { share(historyLogToJson(log), "ControlX2 History Log Event") }, modifier = Modifier.fillMaxWidth())
            CxButton("Close", onClick = { open = null }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The pump's pairing details, shown only after the person has been warned and asked for them. */
@Composable
fun PumpStatePage(
    text: String,
    copy: (String) -> Unit,
    onBack: () -> Unit,
) {
    CxPage(title = "Pump pairing details", onBack = onBack) {
        item {
            CxBanner(
                "Keep this to yourself",
                text = "These are the pump's address and the keys that let a phone pair with it. Do not share a picture or a copy of them, and do not paste them where others can read them.",
                tone = CxTone.DANGER,
            )
        }
        item {
            CxCard {
                SelectionContainer {
                    Text(text.ifBlank { "Nothing is stored: no pump has been paired." }, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CxButton("Copy", onClick = { copy(text) }, style = CxButtonStyle.TONAL, enabled = text.isNotBlank(), modifier = Modifier.weight(1f))
                CxButton("Hide", onClick = onBack, modifier = Modifier.weight(1f))
            }
        }
    }
}
