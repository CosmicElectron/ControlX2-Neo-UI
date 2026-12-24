package com.jwoglom.controlx2.test.snapshots

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.Landing
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.StatusMessage
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.profiles.GIVE_UP_MS

/** The insulin profiles on a made-up pump that answers. */
class ProfilesGallery : GalleryTest() {
    private val weekday = FakeProfilePump.weekday
    private val weekend = FakeProfilePump.weekend
    private val x2 = arrayOf(weekday, weekend, weekend.copy(id = 2, name = "Sick days", segments = weekday.segments.map { it.copy(basal = it.basal * 5 / 4) }))

    @Before
    fun clock() = RuntimeEnvironment.setQualifiers("+en-rAU")

    private fun profiles(
        name: String,
        pump: () -> FakeProfilePump = { FakeProfilePump(*x2) },
        deliveryActions: Boolean = true,
        change: () -> Unit = {},
        silent: Boolean = false,
        /** A Mobi takes changes; a t:slim X2 only shows its profiles. */
        mobi: Boolean = true,
        act: ComposeContentTestRule.() -> Unit = {},
    ) = shoot("profiles-$name", act = act) {
        Prefs(ApplicationProvider.getApplicationContext()).setInsulinDeliveryActions(deliveryActions)
        setUpPreviewState(dataStore)
        dataStore.setupDeviceName.value = if (mobi) "Tandem Mobi 789" else "tslim X2 ***789"
        CxNotices.current = null
        dataStore.controlIQEnabled.value = false
        dataStore.idpManager.value = IDPManager()
        change()
        val p = pump()
        return@shoot {
            Landing(
                sendMessage = { _, _ -> },
                sendPumpCommands = { _, messages ->
                    if (!silent) for (m in messages) {
                        val answer = p.answer(m) ?: continue
                        if (answer is StatusMessage) PumpAnswers.deliver(answer)
                        else if (IDPManager.isIDPManagerResponse(answer)) dataStore.idpManager.value = idpManagerAfter(dataStore.idpManager.value, answer)
                    }
                },
                sectionState = LandingSection.PROFILE_ACTIONS,
            )
        }
    }

    private fun ComposeContentTestRule.wait(ms: Long = 1500) {
        mainClock.advanceTimeBy(ms)
        waitForIdle()
    }

    private fun ComposeContentTestRule.tap(text: String) {
        onNodeWithText(text).performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.open(name: String = "Weekday") {
        wait()
        tap(name)
    }

    private fun ComposeContentTestRule.reach(text: String) {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        waitForIdle()
    }

    private fun ComposeContentTestRule.openSegment(description: String = "5:00 am to 10:30 am") {
        open()
        onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("$description, ", substring = true))
        onNodeWithContentDescription("$description, ", substring = true).performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.type(field: String, text: String) {
        onNodeWithContentDescription(field, substring = true).performTextReplacement(text)
        waitForIdle()
    }

    // --- The list ---------------------------------------------------------------------------------------------------------

    @Test fun list() = profiles("list") { wait() }
    @Test fun listOne() = profiles("list-one", pump = { FakeProfilePump(weekend.copy(name = "Standard")) }) { wait() }
    @Test fun listEmpty() = profiles("list-empty", pump = { FakeProfilePump(*emptyArray<PumpProfile>()) }) { wait() }
    @Test fun loading() = profiles("loading", silent = true) { wait(600) }
    @Test fun noAnswer() = profiles("no-answer", silent = true) { wait(GIVE_UP_MS + 1000) }
    @Test fun disconnected() = profiles("disconnected", change = { dataStore.pumpConnected.value = false }) { wait() }
    @Test fun disconnectedOld() = profiles("disconnected-old", change = {
        dataStore.pumpConnected.value = false
        dataStore.idpManager.value = FakeProfilePump(*x2).manager()
    }) { wait() }
    @Test fun listMobi() = profiles("list-mobi", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" }) { wait() }

    // --- A t:slim X2: the profiles are shown, nothing changes them ------------------------------------------------------------

    @Test fun listX2() = profiles("list-x2", mobi = false) { wait() }
    @Test fun listX2Empty() = profiles("list-x2-empty", pump = { FakeProfilePump(*emptyArray<PumpProfile>()) }, mobi = false) { wait() }
    @Test fun listX2Disconnected() = profiles("list-x2-disconnected", mobi = false, change = {
        dataStore.pumpConnected.value = false
        dataStore.idpManager.value = FakeProfilePump(*x2).manager()
    }) { wait() }
    @Test fun profileX2() = profiles("profile-x2", mobi = false) { open() }
    @Test fun profileX2Down() = profiles("profile-x2-down", mobi = false) {
        open()
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
    }
    @Test fun profileX2Large() = large("profile-x2-large", mobi = false) { open() }

    // --- One profile ------------------------------------------------------------------------------------------------------

    @Test fun profile() = profiles("profile") { open() }
    @Test fun profileDown() = profiles("profile-down", change = { dataStore.controlIQEnabled.value = true }) {
        open()
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
    }
    @Test fun profileInactive() = profiles("profile-inactive") { open("Weekend") }
    @Test fun profileOff() = profiles("profile-actions-off", deliveryActions = false) { open() }
    @Test fun profileMgdl() = profiles("profile-mgdl", change = { dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL }) { open() }
    @Test fun profileMobiDown() = profiles("profile-mobi-down", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" }) {
        open("Weekend")
        reach("Delete profile")
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
    }
    @Test fun profileFull() = profiles("profile-full", pump = {
        FakeProfilePump(weekday.copy(name = "Sixteen letters.", carbsOn = false, segments = List(16) { SegmentValues(it * 90, 625 + it * 37 % 11 * 90, 8_500, 110, 45) }))
    }) { open("Sixteen letters.") }
    @Test fun profileLarge() = large("profile-large") { open() }
    @Test fun profileLargeDown() = large("profile-large-down") {
        open()
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
    }

    // --- Changing ---------------------------------------------------------------------------------------------------------

    @Test fun edit() = profiles("edit") { openSegment() }
    @Test fun editFirst() = profiles("edit-first") { openSegment("12:00 am to 5:00 am") }
    @Test fun editTyped() = profiles("edit-typed") {
        openSegment()
        type("Basal", "2.2")
        type("Target", "110")
        type("Carb ratio", "8")
    }
    @Test fun editLarge() = large("edit-large") { openSegment() }
    @Test fun editQuestion() = profiles("edit-question") {
        openSegment()
        type("Basal", "2.2")
        type("Carb ratio", "8")
        tap("Check the change")
    }
    @Test fun editRefused() = profiles("edit-refused", pump = { FakeProfilePump(*x2).apply { changeStatus = 1 } }) {
        openSegment()
        type("Basal", "1.1")
        tap("Check the change")
        onAllNodesWithTextLast("Change segment")
        wait(500)
    }
    @Test fun editSilence() = profiles("edit-silence", pump = { FakeProfilePump(*x2).apply { changeStatus = null } }) {
        openSegment()
        type("Correction", "3")
        tap("Check the change")
        onAllNodesWithTextLast("Change segment")
        wait(12_000)
    }
    @Test fun editLostPump() = profiles("edit-lost-pump") {
        openSegment()
        type("Basal", "1.1")
        runOnUiThread { dataStore.pumpConnected.value = false }
        wait(500)
    }
    @Test fun editOvertaken() = profiles("edit-overtaken") {
        openSegment()
        type("Basal", "1.1")
        runOnUiThread { dataStore.idpManager.value = FakeProfilePump(weekday.copy(segments = weekday.segments.map { it.copy(basal = 600) })).manager() }
        wait(500)
    }
    @Test fun editNotThere() = profiles("edit-not-there", pump = { FakeProfilePump(*x2).apply { keepsChanges = false } }) {
        openSegment()
        type("Basal", "1.1")
        tap("Check the change")
        onAllNodesWithTextLast("Change segment")
        wait(2_000)
    }
    @Test fun editChecking() = profiles("edit-checking") {
        openSegment()
        type("Basal", "1.1")
        tap("Check the change")
        onAllNodesWithTextLast("Change segment")
        wait(100)
    }
    @Test fun editDone() = profiles("edit-done") {
        openSegment()
        type("Basal", "1.1")
        tap("Check the change")
        onAllNodesWithTextLast("Change segment")
        wait(2_000)
    }
    @Test fun add() = profiles("add") { openAdd() }
    @Test fun addTime() = profiles("add-time") {
        openAdd()
        tap("Starts at")
    }
    @Test fun addReady() = profiles("add-ready") {
        openAdd()
        tap("Starts at")
        tap("Set to 8:00 pm")
        type("Basal", "0.9")
    }
    @Test fun addQuestion() = profiles("add-question") {
        openAdd()
        tap("Starts at")
        tap("Set to 8:00 pm")
        type("Basal", "0.9")
        tap("Check and add")
    }

    // --- Only on a Mobi ---------------------------------------------------------------------------------------------------

    @Test fun newProfile() = profiles("new", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" }) { openNew() }
    @Test fun newProfileMissing() = profiles("new-missing", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" }) {
        openNew()
        type("Basal", "0.8")
        tap("Check and create")
    }
    @Test fun delete() = profiles("delete", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" }) {
        open("Weekend")
        reach("Delete profile")
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        tap("Delete profile")
    }
    @Test fun activate() = profiles("activate", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" }) {
        open("Weekend")
        reach("Delete profile")
        onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        tap("Make active")
    }

    private fun ComposeContentTestRule.openAdd() {
        open()
        reach("Add a time segment")
        tap("Add a time segment")
    }

    private fun ComposeContentTestRule.openNew() {
        wait()
        reach("New profile")
        tap("New profile")
    }

    /** The button of a dialog, where the page behind it has the same words. */
    private fun ComposeContentTestRule.onAllNodesWithTextLast(text: String) {
        val nodes = onAllNodes(hasText(text) and hasClickAction())
        nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
        waitForIdle()
    }

    private fun large(name: String, mobi: Boolean = true, act: ComposeContentTestRule.() -> Unit) {
        RuntimeEnvironment.setFontScale(if (mobi) 1.6f else 2.0f)
        profiles(name, act = act, mobi = mobi)
    }
}

/** The clock for a start time, with the phone upright and on its side. */
class TimeDialogGallery : GalleryTest() {
    @Before
    fun clock() = RuntimeEnvironment.setQualifiers("+en-rAU")

    @Test fun upright() = shoot("time-dialog-upright") {
        { com.jwoglom.controlx2.presentation.screens.sections.components.profiles.TimeDialog(start = 630, is24h = false, problem = { null }, onPick = {}, onClose = {}) }
    }

    @Test fun onItsSide() {
        RuntimeEnvironment.setQualifiers("w923dp-h412dp-land-420dpi")
        shoot("time-dialog-landscape") {
            { com.jwoglom.controlx2.presentation.screens.sections.components.profiles.TimeDialog(start = 630, is24h = false, problem = { null }, onPick = {}, onClose = {}) }
        }
    }

    @Test fun onItsSideWrongTime() {
        RuntimeEnvironment.setQualifiers("w923dp-h412dp-land-420dpi")
        shoot("time-dialog-landscape-wrong") {
            { com.jwoglom.controlx2.presentation.screens.sections.components.profiles.TimeDialog(start = 630, is24h = true, problem = { "Another segment starts at 10:30 am." }, onPick = {}, onClose = {}) }
        }
    }

    @Test fun onItsSideLargeFont() {
        RuntimeEnvironment.setQualifiers("w923dp-h412dp-land-420dpi")
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("time-dialog-landscape-large") {
            { com.jwoglom.controlx2.presentation.screens.sections.components.profiles.TimeDialog(start = 630, is24h = false, problem = { null }, onPick = {}, onClose = {}) }
        }
    }
}

/** A question that was locked because the phone was put away while it was open. */
class LockedQuestionGallery : GalleryTest() {
    private fun locked(name: String) = shoot("locked-question-$name") {
        {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val change = androidx.compose.runtime.remember {
                com.jwoglom.controlx2.presentation.pump.PumpChange(scope, { _, _ -> }, { null })
            }
            com.jwoglom.controlx2.presentation.design.CxChangeDialog(
                change,
                title = "Stop the temp rate?",
                text = "It is set to 120 % until 3:30 pm. Basal goes back to your profile's rate.",
                confirmText = "Stop temp rate",
                confirmEnabled = false,
                onConfirm = {},
                onClose = {},
                content = com.jwoglom.controlx2.presentation.pump.overtakenContent(true, "The temp rate"),
            )
        }
    }

    /** The same after a request that got no answer: only the way out is left. */
    @Test fun noAnswer() = shoot("locked-question-no-answer") {
        {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val change = androidx.compose.runtime.remember {
                com.jwoglom.controlx2.presentation.pump.PumpChange(scope, { _, _ -> }, { null }, timeoutMs = 1)
            }
            androidx.compose.runtime.LaunchedEffect(Unit) { change.send(com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest()) }
            com.jwoglom.controlx2.presentation.design.CxChangeDialog(
                change,
                title = "Stop the temp rate?",
                text = "It is set to 120 % until 3:30 pm. Basal goes back to your profile's rate.",
                confirmText = "Stop temp rate",
                confirmEnabled = false,
                onConfirm = {},
                onClose = {},
                content = com.jwoglom.controlx2.presentation.pump.overtakenContent(true, "The temp rate"),
            )
        }
    }

    @Test fun normal() = locked("normal")

    @Test fun largeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        locked("large")
    }
}
