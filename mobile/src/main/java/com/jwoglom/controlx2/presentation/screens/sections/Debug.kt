package com.jwoglom.controlx2.presentation.screens.sections

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.navigation.NavHostController
import com.google.common.base.Splitter
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryReadTo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.components.HistoryLogSyncProgressBar
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.FormCatalog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.GenericMessageFlow
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.HISTORY_LOG_CHUNK_GAP_SECONDS
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.HistoryLogDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.HistoryLogsPage
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.LogRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.MessageCachePage
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.MessageEntry
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.MessageFormDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.MessagePickerPage
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.PumpStatePage
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.Risk
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.SettingsText
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.cannotSendWhy
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.deliveryOffWhy
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.humanName
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.messageEntries
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.sendXdripTest
import com.jwoglom.controlx2.presentation.screens.setup.afterSaving
import com.jwoglom.controlx2.presentation.screens.setup.sendAfterSaving
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.annotations.HistoryLogProps
import com.jwoglom.pumpx2.pump.messages.annotations.MessageProps
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.util.MessageHelpers
import com.jwoglom.pumpx2.shared.JavaHelpers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.time.Instant

/** Which page of the debug tools is open. The first is the list of tools. */
enum class DebugScreen { MAIN, PICKER, MESSAGES, HISTORY, PUMP_STATE }

/** Sends the requests of a long history range a few seconds apart, and carries on if the page is left. */
internal object HistoryLogRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun run(requests: List<LogRequest>, send: (SendType, List<Message>) -> Unit) {
        requests.forEachIndexed { i, r ->
            scope.launch {
                delay(i * HISTORY_LOG_CHUNK_GAP_SECONDS * 1000)
                Timber.i("HistoryLogRequest ${i + 1} from ${r.from} count=${r.count}")
                // HistoryLogRequest returns items backward from the start ID,
                // so we request from the END of the range.
                send(SendType.STANDARD, listOf(HistoryLogRequest(r.from, r.count)))
                if (requests.size > 1) CxNotices.show("Asked for history logs: request ${i + 1} of ${requests.size}")
            }
        }
    }
}

/** The debug files of the app: every `debugLog-*.txt`, not only one of them. */
internal fun debugLogFiles(context: Context): List<File> =
    context.filesDir.listFiles { f -> f.isFile && f.name.startsWith("debugLog-") && f.name.endsWith(".txt") }?.toList().orEmpty()

/**
 * The expert tools: send any request to the pump, look at what came back, fetch and read history, and the few things
 * that erase or stop. Everything that changes the pump shows what will be sent and asks first, and nothing is sent
 * while the pump is not connected.
 */
@Composable
fun Debug(
    innerPadding: PaddingValues = PaddingValues(),
    @Suppress("UNUSED_PARAMETER") navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    navigateToFeatureFlags: () -> Unit = {},
    navigateBack: () -> Unit = {},
    startScreen: DebugScreen = DebugScreen.MAIN,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val cannotSend = cannotSendWhy(rememberPumpLink() == PumpLink.CONNECTED)

    var screen by rememberSaveable { mutableStateOf(startScreen) }
    BackHandler(enabled = screen != DebugScreen.MAIN) { screen = DebugScreen.MAIN }

    var form by remember { mutableStateOf<MessageEntry?>(null) }
    var historyDialog by remember { mutableStateOf(false) }
    var historyStatus by remember { mutableStateOf<HistoryLogStatusResponse?>(null) }
    var askingHistory by remember { mutableStateOf(false) }
    var askStop by remember { mutableStateOf(false) }
    var askClearLogs by remember { mutableStateOf(false) }
    var askEmptyDb by remember { mutableStateOf(false) }
    var askPumpState by remember { mutableStateOf(false) }
    var askXdrip by remember { mutableStateOf(false) }
    var xdripResult by remember { mutableStateOf<String?>(null) }
    var pumpState by remember { mutableStateOf("") }

    fun share(text: String, label: String, mime: String = "text/json") {
        ShareCompat.IntentBuilder(context).setType(mime).setText(text).setChooserTitle(label).startChooser()
    }

    fun send(message: Message) {
        sendPumpCommands(SendType.DEBUG_PROMPT, listOf(message))
        CxNotices.show("Sent ${humanName(message.javaClass.simpleName).lowercase()}. The pump's answer appears in a box.")
    }

    fun fetchHistory() {
        scope.launch {
            askingHistory = true
            ds.historyLogStatus.value = null
            sendPumpCommands(SendType.STANDARD, listOf(HistoryLogStatusRequest()))
            for (i in 1..50) {
                if (ds.historyLogStatus.value != null) break
                delay(100)
            }
            historyStatus = ds.historyLogStatus.value
            askingHistory = false
            historyDialog = true
        }
    }

    when (screen) {
        DebugScreen.PICKER -> {
            val entries = remember { messageEntries(MessageHelpers.getAllPumpRequestMessages().toList()) }
            MessagePickerPage(
                entries = entries,
                onPick = { e ->
                    if (e.name == "HistoryLogRequest") { historyStatus = null; historyDialog = true } else form = e
                },
                onBack = { screen = DebugScreen.MAIN },
            )
        }
        DebugScreen.MESSAGES -> MessageCachePage(sendMessage, ::share, onBack = { screen = DebugScreen.MAIN })
        DebugScreen.HISTORY -> HistoryLogsPage(sendMessage, ::share, onBack = { screen = DebugScreen.MAIN })
        DebugScreen.PUMP_STATE -> PumpStatePage(
            text = pumpState,
            copy = {
                clipboard.setText(AnnotatedString(it))
                CxNotices.show("Copied. Clear the clipboard when you are done.", CxTone.WARNING)
            },
            onBack = { screen = DebugScreen.MAIN; pumpState = "" },
        )
        DebugScreen.MAIN -> DebugMain(
            innerPadding = innerPadding,
            historyLogViewModel = historyLogViewModel,
            askingHistory = askingHistory,
            onBack = navigateBack,
            onPicker = { screen = DebugScreen.PICKER },
            onMessages = { screen = DebugScreen.MESSAGES },
            onFetchHistory = { fetchHistory() },
            onHistory = { screen = DebugScreen.HISTORY },
            onPumpState = { askPumpState = true },
            onClearLogs = { askClearLogs = true },
            onStop = { askStop = true },
            onEmptyDb = { askEmptyDb = true },
            onXdrip = { askXdrip = true },
            onFlags = navigateToFeatureFlags,
        )
    }

    // The form of the chosen message
    form?.let { e ->
        val close = { form = null }
        val spec = FormCatalog.specFor(e.path)
        val cls = remember(e.path) {
            runCatching { Class.forName(MessageHelpers.REQUEST_PACKAGE + "." + e.path) }.getOrNull()
                ?.takeIf { Message::class.java.isAssignableFrom(it) }?.asSubclass(Message::class.java)
        }
        val why = cannotSend ?: deliveryOffWhy(cls, Prefs(context).insulinDeliveryActions())
        when {
            spec != null -> MessageFormDialog(spec, why, ::send, close)
            cls != null && FormCatalog.isBolusIdMessage(e.path) -> {
                val s = FormCatalog.bolusIdSpec(cls, e.risk)
                if (s != null) MessageFormDialog(s, why, ::send, close) else GenericMessageFlow(cls, e.risk, why, ::send, close)
            }
            cls != null -> GenericMessageFlow(cls, e.risk, why, ::send, close)
            else -> CxDialog(close, "Not a message", text = "${e.name} could not be found in the pump library.") {
                CxButton("Close", close, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (historyDialog) HistoryLogDialog(
        status = historyStatus,
        cannotSend = cannotSend,
        onRequests = { HistoryLogRunner.run(it, sendPumpCommands) },
        onClose = { historyDialog = false },
    )

    if (askPumpState) CxDialog(
        onDismissRequest = { askPumpState = false },
        title = SettingsText.PUMP_STATE_TITLE, text = SettingsText.PUMP_STATE_TEXT,
        icon = Icons.Rounded.Key, tone = CxTone.DANGER,
    ) {
        CxButton(
            SettingsText.PUMP_STATE_CONFIRM,
            onClick = {
                pumpState = runCatching { PumpState.exportState(context) }.getOrDefault("")
                askPumpState = false
                screen = DebugScreen.PUMP_STATE
            },
            style = CxButtonStyle.DANGER, modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Keep them hidden", onClick = { askPumpState = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }

    if (askClearLogs) {
        val files = remember { debugLogFiles(context) }
        CxDialog(
            onDismissRequest = { askClearLogs = false },
            title = "Delete the debug logs?", text = SettingsText.clearLogsText(files.size),
            icon = Icons.Rounded.DeleteForever, tone = CxTone.DANGER,
        ) {
            CxButton(
                "Delete the logs",
                onClick = { files.forEach { it.delete() }; askClearLogs = false; CxNotices.show("Debug logs deleted") },
                style = CxButtonStyle.DANGER, enabled = files.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
            )
            CxButton("Keep them", onClick = { askClearLogs = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
    }

    if (askEmptyDb) CxDialog(
        onDismissRequest = { askEmptyDb = false },
        title = SettingsText.EMPTY_DB_TITLE, text = SettingsText.EMPTY_DB_TEXT,
        icon = Icons.Rounded.DeleteForever, tone = CxTone.DANGER,
    ) {
        CxButton(
            "Empty the database",
            onClick = {
                askEmptyDb = false
                afterSaving.launch {
                    val isEmpty = try {
                        HistoryLogDatabase.getDatabase(context).historyLogDao().deleteAll()
                        HistoryReadTo(context).forget()
                        true
                    } catch (e: Exception) {
                        Timber.e(e, "The history database cannot be emptied")
                        false
                    }
                    CxNotices.show(if (isEmpty) "History database emptied" else "The database could not be emptied")
                }
            },
            style = CxButtonStyle.DANGER, modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Keep it", onClick = { askEmptyDb = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }

    if (askStop) CxDialog(
        onDismissRequest = { askStop = false },
        title = SettingsText.LINK_OFF_TITLE, text = SettingsText.LINK_OFF_TEXT,
        icon = Icons.Rounded.PowerSettingsNew, tone = CxTone.WARNING,
    ) {
        CxButton(
            SettingsText.LINK_OFF_CONFIRM,
            onClick = {
                askStop = false
                Prefs(context).setServiceEnabled(false)
                sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_FORCE_RELOAD)
            },
            style = CxButtonStyle.DANGER, modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Keep talking to the pump", onClick = { askStop = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }

    if (askXdrip) CxDialog(
        onDismissRequest = { askXdrip = false },
        title = SettingsText.XDRIP_TEST_TITLE, text = SettingsText.XDRIP_TEST_TEXT,
        icon = Icons.Rounded.Science, tone = CxTone.DANGER,
    ) {
        CxButton(
            SettingsText.XDRIP_TEST_CONFIRM,
            onClick = { askXdrip = false; xdripResult = sendXdripTest(context) },
            style = CxButtonStyle.DANGER, modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Do not send it", onClick = { askXdrip = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }

    xdripResult?.let { words ->
        CxDialog(onDismissRequest = { xdripResult = null }, title = "The test reading", text = words, icon = Icons.Rounded.Science) {
            CxButton("Close", onClick = { xdripResult = null }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The list of tools. */
@Composable
private fun DebugMain(
    innerPadding: PaddingValues,
    historyLogViewModel: HistoryLogViewModel?,
    askingHistory: Boolean,
    onBack: () -> Unit,
    onPicker: () -> Unit,
    onMessages: () -> Unit,
    onFetchHistory: () -> Unit,
    onHistory: () -> Unit,
    onPumpState: () -> Unit,
    onClearLogs: () -> Unit,
    onStop: () -> Unit,
    onEmptyDb: () -> Unit,
    onXdrip: () -> Unit,
    onFlags: () -> Unit,
) {
    val context = LocalContext.current
    val danger = Cx.colors.danger
    var toasts by remember { mutableStateOf(Prefs(context).qualifyingEventToastsEnabled()) }
    var httpApi by remember { mutableStateOf(Prefs(context).httpDebugApiEnabled()) }
    val serviceOn = remember { Prefs(context).serviceEnabled() }

    CxPage(title = "Debug tools", onBack = onBack, innerPadding = innerPadding) {
        item { CxBanner("For experts", text = SettingsText.DEBUG_BANNER, tone = CxTone.WARNING) }

        item {
            CxSectionTitle("Pump messages", place = CxTitlePlace.FIRST)
            CxRowCard {
                CxRow(
                    title = "Send a pump message", subtitle = "Pick any request of the pump protocol and send it. The answer pops up in a box.",
                    icon = Icons.Rounded.Build, onClick = onPicker,
                )
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    title = "Received messages", subtitle = "The last answers from the pump, newest first",
                    icon = Icons.Rounded.Inbox, onClick = onMessages,
                )
            }
        }

        item {
            CxSectionTitle("History logs", place = CxTitlePlace.FIRST)
            CxRowCard {
                if (historyLogViewModel != null) {
                    HistoryLogSyncProgressBar(historyLogViewModel, hideWhenComplete = true, modifier = Modifier.padding(horizontal = 12.dp))
                }
                CxRow(
                    title = "Fetch history logs", subtitle = if (askingHistory) "Asking the pump which logs it holds" else "Ask the pump for a range of its history, by id",
                    icon = Icons.Rounded.Download, enabled = !askingHistory, onClick = onFetchHistory,
                )
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    title = "Received history logs", subtitle = "The history entries the app has received, newest first",
                    icon = Icons.Rounded.History, onClick = onHistory,
                )
            }
        }

        item {
            CxSectionTitle("Logs and data", place = CxTitlePlace.FIRST)
            CxRowCard {
                CxRow(
                    title = "Pump pairing details", subtitle = "The pump's address and pairing keys. Hidden until you ask.",
                    icon = Icons.Rounded.Key, onClick = onPumpState,
                )
                CxDivider(inset = CxRowTextInset)
                CxSwitchRow(
                    title = "Pop-ups for pump events", subtitle = "A short pop-up each time the pump sends a qualifying event.",
                    checked = toasts, icon = Icons.Rounded.Notifications,
                    onCheckedChange = {
                        toasts = it
                        Prefs(context).setQualifyingEventToastsEnabled(it)
                    },
                )
                CxDivider(inset = CxRowTextInset)
                CxSwitchRow(
                    title = "HTTP debug API", subtitle = "Serves debug data on port 18282 of this phone. Applies after the app restarts.",
                    checked = httpApi, icon = Icons.Rounded.Wifi,
                    onCheckedChange = {
                        httpApi = it
                        Prefs(context).setHttpDebugApiEnabled(it)
                        CxNotices.show(
                            when {
                                !it -> "Off after the app restarts"
                                Prefs(context).httpDebugApiPassword().isEmpty() -> "Set a password below. Without one the API does not start."
                                else -> "On after the app restarts"
                            },
                            CxTone.WARNING,
                        )
                    },
                )
                if (httpApi) {
                    CxDivider(inset = CxRowTextInset)
                    HttpApiLogin()
                }
            }
        }

        item {
            CxSectionTitle("Dangerous", place = CxTitlePlace.FIRST)
            CxRowCard {
                if (serviceOn) {
                    CxRow(
                        title = "Stop talking to the pump", subtitle = "Stops the background service. Nothing updates until you turn it on again in Settings.",
                        icon = Icons.Rounded.PowerSettingsNew, tone = CxTone.DANGER, titleColor = danger, onClick = onStop,
                    )
                    CxDivider(inset = CxRowTextInset)
                }
                CxRow(
                    title = "Delete the debug logs", subtitle = "Removes the app's log files from this phone",
                    icon = Icons.Rounded.DeleteForever, tone = CxTone.DANGER, titleColor = danger, onClick = onClearLogs,
                )
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    title = "Empty the history database", subtitle = "Removes every history log this phone has saved",
                    icon = Icons.Rounded.Storage, tone = CxTone.DANGER, titleColor = danger, onClick = onEmptyDb,
                )
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    title = "Send a made-up reading to xDrip+", subtitle = "xDrip+ cannot tell it from a real one",
                    icon = Icons.Rounded.CloudUpload, tone = CxTone.DANGER, titleColor = danger, onClick = onXdrip,
                )
            }
        }

        item {
            CxSectionTitle("Experimental", place = CxTitlePlace.FIRST)
            CxRowCard {
                CxRow(
                    title = "Feature flags", subtitle = "Switch on features that are not finished",
                    icon = Icons.Rounded.Tune, onClick = onFlags,
                )
            }
        }
    }
}

internal fun httpPasswordHint(password: String): String =
    if (password.isEmpty()) "Set a password. Without one the API does not start."
    else "Anyone who can reach this phone on port 18282 and knows these can use the API. Restart the app after a change."

/** The name and password of the HTTP debug API. They are kept as they are typed, as before. */
@Composable
private fun HttpApiLogin() {
    val context = LocalContext.current
    var username by rememberSaveable { mutableStateOf(Prefs(context).httpDebugApiUsername()) }
    var password by rememberSaveable { mutableStateOf(Prefs(context).httpDebugApiPassword()) }
    var shown by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CxTextField(
            label = "User name", value = username,
            onValueChange = { username = it; Prefs(context).setHttpDebugApiUsername(it) },
        )
        CxTextField(
            label = "Password", value = password,
            onValueChange = { password = it; Prefs(context).setHttpDebugApiPassword(it) },
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            hint = httpPasswordHint(password),
            isError = password.isEmpty(),
            trailingIcon = {
                CxIconButton(
                    if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    if (shown) "Hide the password" else "Show the password",
                    { shown = !shown },
                )
            },
        )
    }
}

fun messageCacheToJson(cache: List<Pair<Message, Instant>>): String {
    val arr = JSONArray()
    cache.forEach {
        arr.put(JSONObject(messagePairToJson(it)))
    }
    return arr.toString()
}

fun messagePairToJson(it: Pair<Message, Instant>): String {
    val obj = JSONObject()
    obj.put("message", it.first.javaClass.name)
    obj.put("props", messagePropsToJson(it.first.props()))
    obj.put("fields", JSONObject(JavaHelpers.autoToStringJson(it.first, setOf())))
    obj.put("time", it.second)
    obj.put("timeEpoch", it.second.epochSecond)
    return obj.toString()
}

fun messagePropsToJson(props: MessageProps): JSONObject? {
    val raw = props.toString().removePrefix("@com.jwoglom.pumpx2.pump.messages.annotations.MessageProps(").removeSuffix(")")
    val spl = Splitter.on(", ")
            .withKeyValueSeparator('=')
            .split(raw) as Map<*, *>?
    return spl?.let { JSONObject(it) }
}

fun shortPumpMessageTitle(message: Any): String {
    return message.javaClass.name.replace(
        "com.jwoglom.pumpx2.pump.messages.response.",
        ""
    )
}

fun shortHistoryLogPumpMessageTitle(message: HistoryLog): String {
    val title = message.javaClass.name.replace(
        "com.jwoglom.pumpx2.pump.messages.response.historyLog.",
        ""
    )
    if (title == "UnknownHistoryLog") {
        return "${title}_${message.typeId()}"
    }
    return title
}

fun shortPumpMessageDetail(message: Message): String {
    return message.toString().removePrefix("${message.javaClass.simpleName}[").removeSuffix("]")
}

fun verbosePumpMessage(message: Message): String {
    return message.verboseToString().replace("com.jwoglom.pumpx2.pump.messages.", "")
}

fun historyLogCacheToJson(cache: Map<Long, HistoryLog>): String {
    val arr = JSONArray()
    cache.entries.sortedBy {
        it.key
    }.forEach {
        arr.put(JSONObject(historyLogToJson(it)))
    }
    return arr.toString()
}

fun historyLogMessagePropsToJson(props: HistoryLogProps?): JSONObject? {
    if (props == null) {
        return JSONObject()
    }
    val raw = props.toString().removePrefix("@com.jwoglom.pumpx2.pump.messages.annotations.HistoryLogProps(").removeSuffix(")")
    val spl = Splitter.on(", ")
        .withKeyValueSeparator('=')
        .split(raw) as Map<*, *>?
    return spl?.let { JSONObject(it) }
}

fun historyLogToJson(it: Map.Entry<Long, HistoryLog>): String {
    val obj = JSONObject()
    obj.put("historyLog", it.value.javaClass.name)
    obj.put("props", historyLogMessagePropsToJson(it.value.props()))
    obj.put("fields", JSONObject(JavaHelpers.autoToStringJson(it.value, setOf())))
    obj.put("sequenceNum", it.key)
    obj.put("pumpTimeSec", it.value.pumpTimeSec)
    obj.put("pumpTime", it.value.pumpTimeSecInstant)
    return obj.toString()
}


@Preview(showBackground = true)
@Composable
internal fun DebugDefaultPreview() = com.jwoglom.controlx2.presentation.screens.CxPreview {
    com.jwoglom.controlx2.presentation.screens.setUpPreviewState(LocalDataStore.current)
    Debug(
        sendMessage = { _, _ -> },
        sendPumpCommands = { _, _ -> },
    )
}
