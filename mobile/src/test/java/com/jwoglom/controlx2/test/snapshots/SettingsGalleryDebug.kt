package com.jwoglom.controlx2.test.snapshots

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.sections.Debug
import com.jwoglom.controlx2.presentation.screens.sections.DebugScreen
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.HistoryLogDialog
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DateChangeHistoryLog
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.Instant

/** The Debug tools: the list, the message sender and its forms, the caches, and every question it asks first. */
class SettingsGalleryDebug : GalleryTest() {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun ComposeContentTestRule.tap(text: String) {
        onAllNodesWithText(text).onFirst().performClick()
    }

    private fun ComposeContentTestRule.scrollTo(text: String) {
        onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
    }

    private fun ComposeContentTestRule.field(label: String, text: String) {
        onAllNodes(hasSetTextAction() and hasText(label)).onFirst().performTextInput(text)
    }

    private fun ComposeContentTestRule.type(text: String) {
        onAllNodes(hasSetTextAction()).onFirst().performTextInput(text)
    }

    private fun clean() {
        Prefs(context).prefs().edit().clear().commit()
        context.filesDir.listFiles()?.filter { it.name.startsWith("debugLog-") }?.forEach { it.delete() }
    }

    private fun page(
        name: String,
        start: DebugScreen = DebugScreen.MAIN,
        act: ComposeContentTestRule.() -> Unit = {},
        change: () -> Unit = {},
    ) = shoot("debug-$name", act = act) {
        clean()
        setUpPreviewState(dataStore)
        Prefs(context).setServiceEnabled(true)
        change()
        return@shoot {
            Debug(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, startScreen = start)
        }
    }

    // The list of tools

    @Test fun top() = page("top")
    @Test fun middle() = page("middle", act = { scrollTo("Delete the debug logs") })
    @Test fun bottom() = page("bottom", act = { scrollTo("Feature flags") })
    @Test fun httpApi() = page("http-api", act = { scrollTo("HTTP debug API") }, change = {
        Prefs(context).setHttpDebugApiEnabled(true)
        Prefs(context).setHttpDebugApiUsername("viewer")
        Prefs(context).setHttpDebugApiPassword("made-up-password")
    })

    @Test fun largeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("large-font")
    }

    // The message sender

    @Test fun picker() = page("picker", DebugScreen.PICKER)
    @Test fun pickerSearch() = page("picker-search", DebugScreen.PICKER, act = { type("temp") })
    @Test fun pickerNoMatch() = page("picker-nothing", DebugScreen.PICKER, act = { type("zzzz") })

    private fun form(name: String, title: String, query: String, more: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {}) =
        page(name, DebugScreen.PICKER, act = { type(query); tap(title); more() }, change = change)

    @Test fun formTemp() = form("form-temp", "Set a temporary basal rate", "temp")
    @Test fun formTempProblems() = form("form-temp-problems", "Set a temporary basal rate", "temp", more = { tap("Review and send") })
    @Test fun formTempOffline() = form("form-temp-offline", "Set a temporary basal rate", "temp", change = { dataStore.pumpConnected.value = false })
    @Test fun formBolus() = form("form-bolus", "Give a bolus", "give")
    @Test fun formBg() = form("form-bg", "Enter a glucose value on the pump", "glucose")
    @Test fun formSegment() = form("form-segment", "Change a profile segment", "segment")
    @Test fun formDismiss() = form("form-dismiss", "Dismiss an alert on the pump", "dismiss")
    @Test fun formRead() = form("form-read", "Read a profile segment", "segment")
    @Test fun formGeneric() = form("form-generic", "Set site change reminder", "site change")
    @Test fun formShelf() = form("form-shelf", "Activate shelf mode", "shelf")

    @Test fun formTempConfirm() = form(
        "form-temp-confirm", "Set a temporary basal rate", "temp",
        more = {
            field("Length (min)", "30")
            field("Rate (%)", "80")
            tap("Review and send")
        },
    )

    @Test fun formBolusConfirm() = form(
        "form-bolus-confirm", "Give a bolus", "give",
        more = {
            field("Bolus id", "1000")
            field("Insulin (milli-units)", "250")
            tap("Review and send")
        },
    )

    // The caches

    private fun sampleMessages() = listOf(
        TimeSinceResetResponse(500_000_000L, 4_000_000L) to Instant.now().minusSeconds(20),
        CurrentBatteryV2Response(82, 80, 0, 0, 0, 0, 0) to Instant.now().minusSeconds(95),
        InsulinStatusResponse(143, 0, 20) to Instant.now().minusSeconds(310),
        HistoryLogStatusResponse(5000, 1200, 6200) to Instant.now().minusSeconds(3600 * 3),
    )

    @Test fun messages() = page("messages", DebugScreen.MESSAGES, change = { dataStore.debugMessageCache.value = sampleMessages() })
    @Test fun messageDetail() = page("message-detail", DebugScreen.MESSAGES, act = { tap("Current battery V2") }, change = { dataStore.debugMessageCache.value = sampleMessages() })
    @Test fun messagesEmpty() = page("messages-empty", DebugScreen.MESSAGES, change = { dataStore.debugMessageCache.value = emptyList() })
    @Test fun messagesLoading() = page("messages-loading", DebugScreen.MESSAGES)

    private fun sampleLogs() = mutableMapOf(
        6201L to DateChangeHistoryLog(500_000_100L, 6201L, 17000L, 17001L, 500_000_100L),
        6200L to BasalRateChangeHistoryLog(500_000_000L, 6200L, 0.85f, 0.85f, 3.0f, 1, 1),
        6199L to BasalRateChangeHistoryLog(499_999_000L, 6199L, 0.80f, 0.80f, 3.0f, 1, 1),
    )

    @Test fun logs() = page("logs", DebugScreen.HISTORY, change = { dataStore.historyLogCache.value = sampleLogs() })
    @Test fun logsFilter() = page("logs-filter", DebugScreen.HISTORY, act = { tap("All kinds") }, change = { dataStore.historyLogCache.value = sampleLogs() })
    @Test fun logsEmpty() = page("logs-empty", DebugScreen.HISTORY, change = { dataStore.historyLogCache.value = mutableMapOf() })

    // What it asks first

    @Test fun askPumpState() = page("ask-pump-state", act = { scrollTo("Pump pairing details"); tap("Pump pairing details") })
    @Test fun pumpState() = page("pump-state", DebugScreen.PUMP_STATE)
    @Test fun askClearLogs() = page("ask-clear-logs", act = { scrollTo("Delete the debug logs"); tap("Delete the debug logs") }, change = {
        File(context.filesDir, "debugLog-MUA.txt").writeText("a\nb")
        File(context.filesDir, "debugLog-service.txt").writeText("a\nb")
    })
    @Test fun askClearNone() = page("ask-clear-none", act = { scrollTo("Delete the debug logs"); tap("Delete the debug logs") })
    @Test fun askEmptyDb() = page("ask-empty-db", act = { scrollTo("Empty the history database"); tap("Empty the history database") })
    @Test fun askStop() = page("ask-stop", act = { scrollTo("Stop talking to the pump"); tap("Stop talking to the pump") })
    @Test fun askXdrip() = page("ask-xdrip", act = { scrollTo("Send a made-up reading to xDrip+"); tap("Send a made-up reading to xDrip+") })

    // History fetch

    private fun fetch(name: String, status: HistoryLogStatusResponse?, act: ComposeContentTestRule.() -> Unit = {}, connected: Boolean = true) =
        shoot("debug-$name", act = act) {
            clean()
            setUpPreviewState(dataStore)
            return@shoot @Composable {
                HistoryLogDialog(status, if (connected) null else "The pump is not connected, so nothing can be sent.", onRequests = {}, onClose = {})
            }
        }

    private val status = HistoryLogStatusResponse(5000, 1200, 6200)

    @Test fun fetchWithStatus() = fetch("fetch", status)
    @Test fun fetchWithoutStatus() = fetch("fetch-no-status", null, act = { tap("Fetch these logs") })
    @Test fun fetchLong() = fetch("fetch-long", status, act = { tap("Fetch everything from there to the newest") })
    @Test fun fetchOffline() = fetch("fetch-offline", status, connected = false)
}
