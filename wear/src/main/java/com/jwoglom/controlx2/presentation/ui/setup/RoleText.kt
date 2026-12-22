package com.jwoglom.controlx2.presentation.ui.setup

import com.jwoglom.controlx2.shared.enums.DeviceRole

// What the page "who talks to the pump" says, as plain functions: tested without drawing anything. The words follow the
// phone's Settings (SettingsText), turned round for the watch.

/** Which of the two devices holds the Bluetooth link to the pump. */
internal enum class Talker { PHONE, WATCH }

/** The watch's role is "pump host" when the watch itself holds the link, and "client" when it follows the phone. */
internal fun talkerOf(role: DeviceRole): Talker = if (role == DeviceRole.PUMP_HOST) Talker.WATCH else Talker.PHONE

internal fun roleOf(talker: Talker): DeviceRole = if (talker == Talker.WATCH) DeviceRole.PUMP_HOST else DeviceRole.CLIENT

/** A question on the whole screen, with what the button says. */
internal data class RoleQuestion(
    val title: String,
    val text: String,
    val confirm: String,
    val close: String,
    val danger: Boolean = false,
)

internal object RoleText {
    const val HEAD = "Who talks to the pump?"
    const val IN_USE = "In use"
    const val CHOOSE = "Use"
    const val PAIR_AGAIN_NOTE = "Changing it means pairing the pump again."

    const val RESET_ROW = "Pair the pump again"
    const val RESET_LINE = "Forget the pump on this watch and start over"

    fun name(t: Talker): String = when (t) {
        Talker.PHONE -> "Phone"
        Talker.WATCH -> "Watch"
    }

    /** What each device does when it is the one in charge. */
    fun line(t: Talker): String = when (t) {
        Talker.PHONE -> "Holds the Bluetooth link to the pump. The watch follows it."
        Talker.WATCH -> "Holds the Bluetooth link itself. The phone then follows the watch."
    }

    /** How to pair the pump with whichever device has just taken over. */
    fun repairHow(mobi: Boolean): String =
        if (mobi) "Place the Mobi on its charging pad to pair it."
        else "On the pump, open Options, Device Settings, Bluetooth Settings. If it lists the old pairing, choose Unpair Device, then choose Pair Device."

    /** The question before the pump is handed to the other device. [current] is who holds it now. */
    fun switchQuestion(current: Talker, mobi: Boolean): RoleQuestion = when (current) {
        Talker.PHONE -> RoleQuestion(
            title = "Let the watch talk to the pump?",
            text = "The watch restarts and takes over, and the phone is asked to step back. The pump has to be paired again, on the watch. ${repairHow(mobi)} " +
                "Afterwards check on the phone that it has stepped back.",
            confirm = "Hand over to the watch",
            close = "Keep the phone",
        )
        Talker.WATCH -> RoleQuestion(
            title = "Give the pump back to the phone?",
            text = "The watch restarts as the phone's helper, and the phone is asked to take over. The pump has to be paired again, on the phone. ${repairHow(mobi)} " +
                "Afterwards check on the phone that it has taken over.",
            confirm = "Hand over to the phone",
            close = "Keep the watch",
        )
    }

    /** "Start over": the watch becomes the one in charge whatever state it was in, and forgets the pump. */
    fun resetQuestion(mobi: Boolean): RoleQuestion = RoleQuestion(
        title = "Forget the pump and pair again?",
        text = "This watch forgets the pump's pairing, restarts, and asks the phone to step back. " +
            "Until you have paired again the watch gets no glucose or alerts. ${repairHow(mobi)}",
        confirm = "Forget the pump",
        close = "Cancel",
        danger = true,
    )

    /** For TalkBack: which device is in use. */
    fun spoken(t: Talker): String = "${name(t)}. ${line(t)}"
}
