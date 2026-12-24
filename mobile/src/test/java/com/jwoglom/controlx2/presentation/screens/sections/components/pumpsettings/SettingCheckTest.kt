package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import com.jwoglom.controlx2.presentation.pump.MOMENT_WITHOUT_PUMP_SECONDS
import com.jwoglom.controlx2.presentation.pump.SettingChecks
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpSettingsRows
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.controlx2.shared.settings.SettingCheck
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQCycleHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The notice on the home page, the mark on the row and the card on the page, from one place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2000dp-420dpi")
class SettingCheckTest {
    @get:Rule
    val rule = createComposeRule()
    private val prefs = Prefs(ApplicationProvider.getApplicationContext<Context>())

    private val title = "Total daily insulin looks off"
    private val known = DailyInsulin(DailyUse(51.2, 14), 50)

    @Before
    fun fresh() {
        prefs.prefs().edit().clear().commit()
        setUpPreviewState(dataStore)
        dataStore.controlIQWeight.value = 72
        dataStore.controlIQWeightUnit.value = "kg"
        dataStore.controlIQTotalDailyInsulin.value = null
        SettingChecks.told = null
    }

    @After
    fun back() {
        SettingChecks.more = emptyList()
        SettingChecks.told = null
        dataStore.controlIQWeight.value = null
        dataStore.controlIQTotalDailyInsulin.value = null
        dataStore.controlIQEnabled.value = true
        prefs.prefs().edit().clear().commit()
    }

    private fun show(insulin: DailyInsulin? = known, content: @Composable () -> Unit) {
        rule.setContent { CxPreview { CompositionLocalProvider(LocalDailyInsulin provides insulin) { content() } } }
        rule.waitForIdle()
    }

    private fun pumpSays(units: Int) {
        rule.runOnUiThread { dataStore.controlIQTotalDailyInsulin.value = units }
        rule.waitForIdle()
    }

    private fun isNoticed(yes: Boolean) = rule.onNodeWithText(title).run { if (yes) assertExists() else assertDoesNotExist() }

    @Test
    fun theHomePageSaysItOnceAndLeadsToThePage() {
        var opened = 0
        show { SettingCheckNotice(null) { opened++ } }
        isNoticed(false)
        pumpSays(40)
        isNoticed(true)
        rule.onNodeWithText("Set to 40 u, you use about 51 u.").assertExists().performClick()
        assertEquals(1, opened)
        rule.onNodeWithContentDescription("Leave it").performClick()
        isNoticed(false)
        pumpSays(39)
        isNoticed(false)
        pumpSays(35)
        isNoticed(true)
        pumpSays(50)
        isNoticed(false)
    }

    @Test
    fun whatWasPutAwayIsStillPutAwayAfterARestart() {
        show { SettingCheckNotice(null) {} }
        pumpSays(40)
        rule.onNodeWithContentDescription("Leave it").performClick()
        val kept = Prefs(ApplicationProvider.getApplicationContext()).settingCheckPutAway("daily-insulin")!!
        assertEquals(40.0, kept.set, 0.0)
        assertEquals(51.2, kept.real, 0.0)
    }

    /** What the store still holds can be from a pump that was paired before. */
    @Test
    fun anOldNumberIsNotTakenForOneOfNow() {
        dataStore.controlIQTotalDailyInsulin.value = 40
        show { SettingCheckNotice(null) {} }
        isNoticed(false)
        pumpSays(40)
        isNoticed(true)
        rule.runOnUiThread { dataStore.pumpConnected.value = false }
        rule.waitForIdle()
        isNoticed(true) // most drops of the link last some seconds
        rule.mainClock.advanceTimeBy(MOMENT_WITHOUT_PUMP_SECONDS * 1000L + 500)
        isNoticed(false)
    }

    @Test
    fun aNumberThatNothingUsesIsNoNews() {
        dataStore.controlIQEnabled.value = false
        show { SettingCheckNotice(null) {} }
        pumpSays(40)
        isNoticed(false)
    }

    @Test
    fun withTooFewDaysNothingIsSaid() {
        show(DailyInsulin(null, 50)) {
            SettingCheckNotice(null) {}
            ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, navigateBack = {})
        }
        pumpSays(40)
        isNoticed(false)
        rule.onNode(hasText("you use", substring = true, ignoreCase = true)).assertDoesNotExist()
        rule.onNode(hasText("own estimate", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theRowIsMarkedWhileItIsOff() {
        show { PumpSettingsRows({}) }
        val mark = hasContentDescription(title)
        rule.onNode(mark, useUnmergedTree = true).assertDoesNotExist()
        pumpSays(40)
        rule.onNode(mark, useUnmergedTree = true).assertExists()
        pumpSays(50)
        rule.onNode(mark, useUnmergedTree = true).assertDoesNotExist()
    }

    private fun page(more: List<SettingCheck> = emptyList(), history: HistoryLogViewModel? = null): @Composable () -> Unit = {
        ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, navigateBack = {}, historyLogViewModel = history, moreChecks = more)
    }

    @Test
    fun thePageSaysBothNumbersAndWhereItIsPutRight() {
        show(content = page())
        pumpSays(50)
        rule.onNodeWithText("You use about 51 u a day").assertExists()
        pumpSays(40)
        rule.onNodeWithText("Set to 40 u, you use about 51 u").assertExists()
        rule.onNodeWithText("Over 14 days. Control-IQ starts from the set number after a restart. Ask your diabetes team.").assertExists()
        rule.onNode(hasText("Change these on the pump: Options, My Pump, Control-IQ.", substring = true)).assertExists()
        rule.runOnUiThread { dataStore.pumpConnected.value = false }
        rule.waitForIdle()
        rule.onNodeWithText("You use about 51 u a day").assertExists()
    }

    /** One more check, about something this app does not know. */
    private val other = SettingCheck(
        "other", "Control-IQ's other number", 80.0, 60.0, "kg", "It is 60 kg", "Set to 80 kg, it is 60 kg", "1 Mar", isOff = true, todo = "Put it right on the pump.",
    )

    @Test
    fun anotherCheckNeedsOnlyThatOnePlace() {
        SettingChecks.more = listOf(other)
        show {
            Column {
                SettingCheckNotice(null) {}
                PumpSettingsRows({})
            }
        }
        rule.onNodeWithText("Control-IQ's other number looks off").assertExists()
        rule.onNode(hasContentDescription("Control-IQ's other number looks off"), useUnmergedTree = true).assertExists()
        pumpSays(40)
        rule.onNodeWithText("Control-IQ's settings look off").assertExists()
        rule.onNodeWithText("Set to 40 u, you use about 51 u.\nSet to 80 kg, it is 60 kg.").assertExists()
        rule.onNodeWithContentDescription("Leave it").performClick()
        rule.onNodeWithContentDescription("Leave it").assertDoesNotExist()
        rule.runOnUiThread { SettingChecks.more = listOf(other.copy(real = 50.0)) }
        rule.waitForIdle()
        rule.onNodeWithText("Control-IQ's other number looks off").assertExists()
    }

    @Test
    fun thePageTakesOtherChecks() {
        show(content = page(listOf(other)))
        pumpSays(50)
        rule.onNodeWithText("You use about 51 u a day").assertExists()
        rule.onNodeWithText("Set to 80 kg, it is 60 kg").assertExists()
    }

    /** From the records on the phone to the page. */
    @Test
    fun itIsReadFromTheHistoryOfThisPump() {
        val now = clockOf(Instant.now(), ZoneId.systemDefault()) - Dates.JANUARY_1_2008_UNIX_EPOCH
        val midnight = now - now % 86_400
        val start = midnight - 6 * 86_400
        val logs: List<HistoryLog> = (0..(now - start) / 3600).map { h ->
            DailyBasalHistoryLog(start + h * 3600, 1000 + h, (h % 24) * 2f, 2f, 0f, false, 80, 3700)
        } + ControlIQCycleHistoryLog(now - 120, 2000, 0, 0, 12_000, 2000, 0, 120, 36, 47, 200, 0, 160)
        val rows = logs.map { HistoryLogItem(it.sequenceNum, 5, it.typeId(), it.cargo, it.pumpTimeSec, LocalDateTime.now()) }.toMutableList()
        show(insulin = null, content = page(history = HistoryLogViewModel(HistoryLogRepo(HistoryLogDummyDao(rows)), 5)))
        pumpSays(30)
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Set to 30 u, you use about 48 u")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Over 6 days. Control-IQ starts from the set number after a restart. Ask your diabetes team.").assertExists()
    }
}
