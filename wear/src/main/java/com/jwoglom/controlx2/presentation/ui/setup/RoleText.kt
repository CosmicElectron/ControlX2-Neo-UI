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
    const val PAIR_AGAIN_NOTE = "Changing it means pairing again."

    const val RESET_ROW = "Pair the pump again"
    const val RESET_LINE = "Forgets it first"

    fun name(t: Talker): String = when (t) {
        Talker.PHONE -> "Phone"
        Talker.WATCH -> "Watch"
    }

    /** What each device does when it is the one in charge: who follows whom. */
    fun line(t: Talker): String = when (t) {
        Talker.PHONE -> "The watch follows it"
        Talker.WATCH -> "The phone follows it"
    }

    /**
     * The question before the pump is handed to the other device. [current] is who holds it now. The words do not name
     * a pump model: how to pair is told where it is done, on the pump-finder pages.
     */
    fun switchQuestion(current: Talker): RoleQuestion = when (current) {
        Talker.PHONE -> RoleQuestion(
            title = "Use the watch?",
            text = "The app restarts. Then pair the pump again.",
            confirm = "Use the watch",
            close = "Cancel",
        )
        Talker.WATCH -> RoleQuestion(
            title = "Use the phone?",
            text = "The app restarts. Then pair the pump again.",
            confirm = "Use the phone",
            close = "Cancel",
        )
    }

    /** "Start over": the watch becomes the one in charge whatever state it was in, and forgets the pump. */
    fun resetQuestion(): RoleQuestion = RoleQuestion(
        title = "Forget the pump?",
        text = "No glucose or alerts until you pair again. The app restarts.",
        confirm = "Forget the pump",
        close = "Cancel",
        danger = true,
    )

    /** For TalkBack: which device is in use. */
    fun spoken(t: Talker): String = "${name(t)}. ${line(t)}"
}
