package com.jwoglom.controlx2.presentation.ui.setup

import com.jwoglom.controlx2.presentation.navigation.PumpSetupStage
import com.jwoglom.controlx2.shared.util.prettyPumpName

// Pairing the pump with the watch, as plain functions. Same order and words as the phone (screens/setup/PairingSteps).

/** How many digits a short pairing code has. */
internal const val CODE_LENGTH = 6

// --- Which pumps are there ---------------------------------------------------------------------------------------------

/** The name on a found pump's row. The finder reports a pump that does not say its name as "NO NAME". */
internal fun foundPumpName(name: String): String =
    if (name.isBlank() || name == "NO NAME" || name == "null") "Pump without a name" else prettyPumpName(name)

/** Entries that carry no address are noise: an empty list arrives as one empty entry. */
internal fun realPumps(pumps: List<Pair<String, String>>?): List<Pair<String, String>> =
    pumps.orEmpty().filter { it.second.isNotBlank() && it.second != "null" }.distinctBy { it.second }

internal object FinderText {
    const val SCANNING = "Searching"
    fun scanningLine(mobi: Boolean): String =
        if (mobi) "Put the Mobi on its charging pad." else "On the pump, open Bluetooth Settings and turn on Mobile Connection."
    const val SCAN_AGAIN = "Scan again"

    /** After this long without a pump the page says what to check. The user is still walking through the pump's menus. */
    const val HELP_AFTER_SECONDS = 45

    const val HELP_TITLE = "No pump yet"
    const val HELP_LINE = "Stay close to the pump. If it shows Unpair Device, unpair it there first."

    fun head(count: Int): String = if (count == 1) "Is this your pump?" else "Which is your pump?"

    const val SERIAL_NOTE = "Check the last 3 digits: Options, My Pump, Pump Info."
    const val MORE = "Not in the list?"
}

// --- The pairing code --------------------------------------------------------------------------------------------------

/** What the code page can be asked for, from the stage the pairing machine is in. */
internal enum class CodeAsk {
    /** The pump waits for a code. */
    CODE,

    /** The pump did not take the last code. The service has stopped, and a new code typed now would be ignored. */
    REFUSED,

    /** No stage in which a code makes sense. Nothing is typed, because it would silently go nowhere. */
    NOT_ASKING,
}

internal fun codeAsk(stage: PumpSetupStage?): CodeAsk = when (stage) {
    PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP, PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE -> CodeAsk.CODE
    PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE -> CodeAsk.REFUSED
    else -> CodeAsk.NOT_ASKING
}

/** The number pad. A digit is added only while there is room, and nothing but digits is taken. */
internal fun padPress(code: String, digit: Char): String =
    if (digit in '0'..'9' && code.length < CODE_LENGTH) code + digit else code

internal fun padBack(code: String): String = code.dropLast(1)

internal fun codeReady(code: String): Boolean = code.length == CODE_LENGTH && code.all { it in '0'..'9' }

/** What the digits typed so far say, for TalkBack. */
internal fun codeSpoken(code: String): String = when {
    code.isEmpty() -> "No digits yet. The code has $CODE_LENGTH."
    codeReady(code) -> "${code.toList().joinToString(" ")}. All $CODE_LENGTH digits."
    else -> "${code.toList().joinToString(" ")}. ${code.length} of $CODE_LENGTH digits."
}

/** The digits as they stand in the readout, one to a slot: the typed ones, then empty places. */
internal fun codeSlots(code: String): List<Char?> = List(CODE_LENGTH) { code.getOrNull(it) }

internal object CodeText {
    const val INTRO_TITLE = "Pairing code"
    const val INTRO_LINE = "The pump shows it under Pair Device."
    const val ENTER = "Enter the code"
    const val LONG_CODE = "Code has letters?"

    const val CHECKING = "Checking the code"
    const val CHECKING_LINE = "Keep the watch next to the pump."

    /** After this long without anything from the pump. */
    const val SILENT_AFTER_SECONDS = 25
    const val SILENT_TITLE = "No answer"
    const val SILENT_LINE = "Is the code still on the pump? If not, start over."

    const val REFUSED_TITLE = "Code not accepted"
    const val REFUSED_LINE = "Wrong digit, or older than five minutes."
    const val START_OVER = "Start over"

    const val NOT_ASKING_TITLE = "No code is asked"
    const val NOT_ASKING_LINE = "Start over to look for the pump."

    const val PAIR = "Pair"
    const val DELETE = "Delete the last digit"
}

// --- Pairing that cannot be done from a watch ---------------------------------------------------------------------------

internal object UnsupportedText {
    const val TITLE = "Code too long"
    const val LINE = "This pump asks for 16 letters and numbers. Pair it on the phone."
    const val HAND_BACK = "Use the phone"
}

// --- The pump is still paired in Android --------------------------------------------------------------------------------

internal object BondedText {
    const val TITLE = "Pump still paired"

    fun line(pumpName: String?): String = "Android still has ${pumpName ?: "the pump"}."

    const val OPEN = "Bluetooth settings"
    const val OPEN_NOTE = "Forget the pump there"
    const val RETRY = "I forgot it"
    const val RETRY_NOTE = "Try again"
    const val STILL_THERE_TITLE = "Still in the list"
    const val STILL_THERE_LINE = "Forget it there first."
    const val NO_SETTINGS_TITLE = "No settings page"
    const val NO_SETTINGS = "Open Android's settings, then Connected devices."
}
