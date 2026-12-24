package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.util.prettyPumpName
import com.jwoglom.controlx2.util.UpdateAnswer
import java.time.Instant

/** What the Settings page says. Kept apart from the drawing so a wrong word can be caught by a test. */
object SettingsText {
    const val FORK_URL = "https://github.com/CosmicElectron/ControlX2-Neo-UI"
    const val ORIGINAL_URL = "https://github.com/jwoglom/controlX2"
    const val INTER_LICENCE_URL = "https://github.com/rsms/inter/blob/master/LICENSE.txt"

    /** The pump by the name people know. */
    fun pumpTitle(deviceName: String?, paired: Boolean): String = when {
        !deviceName.isNullOrBlank() -> prettyPumpName(deviceName)
        paired -> "Your pump"
        else -> "No pump paired"
    }

    /** What the pill under the pump's name leaves open. "Connected" says it all. */
    fun linkLine(link: PumpLink, lastHeard: Instant?, now: Instant): String? {
        val heard = lastHeard?.let { "Last heard ${ReadingAge.words(it, now)}" }
        return when (link) {
            PumpLink.CONNECTED -> null
            PumpLink.RECONNECTING -> listOfNotNull("Not connected right now, trying again", heard).joinToString(". ")
            PumpLink.AT_REST -> listOfNotNull("Not connected right now", heard).joinToString(". ")
            PumpLink.OFF -> listOfNotNull("The link is off", heard).joinToString(". ")
        }
    }

    fun linkPill(link: PumpLink): Pair<String, CxTone> = when (link) {
        PumpLink.CONNECTED -> "Connected" to CxTone.OK
        PumpLink.RECONNECTING -> "Reconnecting" to CxTone.WARNING
        PumpLink.AT_REST -> "Not connected" to CxTone.WARNING
        PumpLink.OFF -> "Off" to CxTone.NEUTRAL
    }

    /** The pump's software, as far as the app can tell: what the pump says it speaks. */
    fun protocolLine(major: Int?, minor: Int?): String? =
        if (major == null || minor == null) null else "Your pump speaks protocol $major.$minor"

    // The pump link switch

    const val LINK_SWITCH_TITLE = "Talk to the pump"
    const val LINK_ON_LINE = "For glucose, alerts and boluses"
    const val LINK_OFF_LINE = "Off. The app does not talk to the pump: no new readings, no alerts, no boluses, and the watch gets nothing."
    const val LINK_OFF_TITLE = "Stop talking to the pump?"
    const val LINK_OFF_TEXT = "The app stops in the background and restarts. Until you turn this on again nothing updates, no pump alerts reach this phone or your watch, and no bolus can be given from here. The pump itself carries on as normal."
    const val LINK_OFF_CONFIRM = "Stop talking to the pump"

    // Pair again

    fun pairAgainText(mobi: Boolean): String =
        "This phone forgets the pump's pairing, and the app restarts. " +
            (if (mobi) "Then place the Mobi on its charging pad to pair it again. "
            else "Then, on the pump, open Options, Device Settings, Bluetooth Settings. If it is still listed, choose Unpair Device, then choose Pair Device and type the code here. ") +
            "Until you have paired again the phone gets no glucose, alerts or boluses from the pump. Your history on this phone stays."

    const val PAIR_AGAIN_TITLE = "Forget the pump and pair again?"
    const val PAIR_AGAIN_CONFIRM = "Forget the pump"
    const val PAIR_AGAIN_AFTER_BOLUS = "A bolus is under way. Forget the pump when it is over: without the pairing this phone could not stop the bolus any more."
    const val LINK_OFF_AFTER_BOLUS = "Turns off when the bolus is over, so that it can still be stopped."

    // Pump clock

    const val CLOCK_TITLE = "Set the pump's clock"
    const val CLOCK_ROW_LINE = "Match it to this phone's time"
    const val CLOCK_DIALOG_TEXT = "The pump keeps the time that shows on its own screen. Basal profiles, insulin on board and history all follow it."

    const val CLOCK_X2_TITLE = "The pump's clock"

    /** A reading of the pump's clock is told as one of now only for this long after it was heard. */
    val CLOCK_READING_FRESH: java.time.Duration = java.time.Duration.ofMinutes(15)

    /**
     * What the row about the clock of a t:slim X2 says: how far it is off, when that is known, and where it is set on the
     * pump. [ahead] is how far the pump is ahead of the phone.
     */
    fun clockOnPump(ahead: java.time.Duration?): String =
        (ahead?.let { PumpClock.gapWords(it.negated()).replaceFirstChar(Char::uppercase) + ". " } ?: "") +
            "Set it on the pump: ${ChangeGroup.CLOCK.place}."

    fun clockConfirmText(newFace: String): String = "Set the pump to $newFace"

    const val CLOCK_LARGE_WARNING = "This changes the pump's clock by hours. If that is not what you expect, check the time zone of this phone first."

    // Find my pump

    const val FIND_TITLE = "Make the pump beep"
    const val FIND_ROW_LINE = "Helps you find it"
    const val FIND_DIALOG_TEXT = "The pump plays a sound until it has finished. It does not change any setting."

    // Support bundle

    const val SUPPORT_TITLE = "Share the debug logs"
    const val SUPPORT_ROW_LINE = "A zip of the app's logs, to send when something goes wrong"

    fun supportText(files: Int, lines: String, from: String, to: String): String =
        "$files log ${if (files == 1) "file" else "files"} with $lines lines, from $from to $to. " +
            "You choose where they go. They can contain the pump's serial number and your readings, so do not post them in public. The pairing code and the keys to the pump are taken out."

    // Role (watch hosts the pump)

    fun roleLabel(role: DeviceRole): String = when (role) {
        DeviceRole.PUMP_HOST -> "Phone"
        DeviceRole.CLIENT -> "Watch"
    }

    fun roleSwitchTitle(newRole: DeviceRole): String = "Let the ${roleLabel(newRole).lowercase()} talk to the pump?"

    fun roleSwitchText(newRole: DeviceRole, mobi: Boolean): String {
        val who = when (newRole) {
            DeviceRole.CLIENT -> "The phone restarts as the watch's helper and the watch takes over the pump."
            DeviceRole.PUMP_HOST -> "The phone restarts and takes over the pump, and the watch becomes the helper."
        }
        return "$who The pump has to be paired again with whichever device takes over. " + repairHow(mobi)
    }

    fun rescueText(mobi: Boolean): String =
        "Makes this phone the one that talks to the pump, forgets the pump's pairing and asks the watch to step back. " + repairHow(mobi)

    private fun repairHow(mobi: Boolean): String =
        if (mobi) "Place the Mobi on its charging pad to pair it."
        else "On the pump, choose Unpair Device, then Pair Device, under Options, Device Settings, Bluetooth Settings."

    // Updates

    const val UPDATE_TITLE = "Check for an update now"
    const val UPDATE_ROW_LINE = "Asks GitHub if this fork has a newer version"

    /** What the question to GitHub has brought. Null while it is under way. */
    fun updateWords(answer: UpdateAnswer?): Pair<String, String> = when (answer) {
        null -> "Asking GitHub" to "Is there a newer version of this app?"
        is UpdateAnswer.Newer -> "There is a newer version" to "${answer.name} is out. Its page says what is new, and has the file to install."
        UpdateAnswer.UpToDate -> "You are up to date" to "No newer version of this app has been released."
        UpdateAnswer.NoAnswer -> "No answer" to "GitHub could not be reached. Check that the phone is online, then try again."
    }

    // About

    const val FORK_LINE = "This is an independent fork of ControlX2. It is not made or supported by Tandem, Dexcom or the original project, and it is not approved for medical use."

    // Feature flags

    fun flagTitle(flag: com.jwoglom.controlx2.shared.FeatureFlag): String = when (flag) {
        com.jwoglom.controlx2.shared.FeatureFlag.BTHostSwitch -> "Choose which device talks to the pump"
    }

    fun flagLine(flag: com.jwoglom.controlx2.shared.FeatureFlag): String = when (flag) {
        com.jwoglom.controlx2.shared.FeatureFlag.BTHostSwitch ->
            "Adds two rows to Settings, under Pump: one hands the pump over to the watch, and one forgets the pump's pairing to start over. Using them means pairing the pump again."
    }

    const val FLAGS_NOTE = "Each device keeps its own list, so switching one on here does nothing on the watch. Leave them off unless you know why you want one."

    // Debug tools

    const val DEBUG_BANNER = "These tools talk straight to the pump or erase data. You do not need them to use the app."

    const val XDRIP_TEST_TITLE = "Send a made-up reading to xDrip+?"
    const val XDRIP_TEST_TEXT = "This puts a reading of 6.8 mmol/L (123 mg/dL) into xDrip+ as if it came from your sensor, and xDrip+ cannot tell the difference. xDrip+ takes it only when its Hardware Data Source is xDrip+ Sync Follower. Then it may show it, alert on it, draw it on the graph or upload it. Use it only to try the link, and remove the reading in xDrip+ afterwards."
    const val XDRIP_TEST_CONFIRM = "Send the made-up reading"

    const val PUMP_STATE_TITLE = "Show the pump's pairing details?"
    const val PUMP_STATE_TEXT = "This shows the pump's address and the keys that let a phone pair with it. Anyone who sees them could use them. Do not share them or take a picture of them."
    const val PUMP_STATE_CONFIRM = "Show them"

    fun clearLogsText(files: Int): String =
        if (files == 0) "There are no debug log files." else "Deletes $files debug log ${if (files == 1) "file" else "files"} from this phone. It cannot be undone."

    const val EMPTY_DB_TITLE = "Empty the history database?"
    const val EMPTY_DB_TEXT = "Removes every history log this phone has saved. The pump keeps its own history, and the app can copy it again, which takes a while. The graph and the figures that need the history are empty until then."
}
