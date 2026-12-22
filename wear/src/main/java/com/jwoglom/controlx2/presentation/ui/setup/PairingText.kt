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
    const val SCANNING = "Looking for pumps"
    const val SCANNING_LINE = "On the pump, open Bluetooth Settings and turn on Mobile Connection. A Mobi goes on its charging pad."
    const val SCAN_AGAIN = "Scan again"

    /** After this long without a pump the page says what to check. The user is still walking through the pump's menus. */
    const val HELP_AFTER_SECONDS = 45

    const val HELP_TITLE = "No pump found yet"
    const val HELP_LINE = "Keep the watch next to the pump. If the pump shows Unpair Device, it is still paired with another phone or app: unpair it there first."

    fun head(count: Int): String = if (count == 1) "Is this your pump?" else "Which is your pump?"

    const val SERIAL_NOTE = "The last three digits are on the pump under Options, My Pump, Pump Info."
    const val MORE = "Not in the list? Look again."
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
    const val INTRO_TITLE = "Enter the pairing code"
    const val INTRO_LINE = "The pump shows it under Bluetooth Settings, Pair Device. It works for five minutes."
    const val ENTER = "Enter the code"
    const val LONG_CODE = "My code has letters"

    const val CHECKING = "Checking the code"
    const val CHECKING_LINE = "The pump is looking at it. Keep the watch next to the pump."

    /** After this long without anything from the pump. */
    const val SILENT_AFTER_SECONDS = 25
    const val SILENT_TITLE = "The pump has not answered"
    const val SILENT_LINE = "Keep the watch next to the pump and check that its Pairing Code screen is still open. If it is, start over with a new code."

    const val REFUSED_TITLE = "The code was not accepted"
    const val REFUSED_LINE = "A digit was wrong, the code was older than five minutes, or the connection broke while the pump checked it. " +
        "On the pump, close the old code with the cross, then choose Pair Device for a new one."
    const val START_OVER = "Start over"

    const val NOT_ASKING_TITLE = "The pump is not asking for a code"
    const val NOT_ASKING_LINE = "Start over to look for the pump again."

    const val PAIR = "Pair"
    const val DELETE = "Delete the last digit"
}

// --- Pairing that cannot be done from a watch ---------------------------------------------------------------------------

internal object UnsupportedText {
    const val TITLE = "This code is too long for the watch"
    const val LINE = "A pump on older software asks for 16 letters and numbers. Pair it with the phone and let the watch follow it."
    const val HAND_BACK = "Use the phone instead"
}

// --- The pump is still paired in Android --------------------------------------------------------------------------------

internal object BondedText {
    const val TITLE = "Forget the old pairing"

    fun line(pumpName: String?): String =
        "Android still has ${pumpName ?: "the pump"} from an earlier pairing. In Bluetooth settings, forget it, then come back."

    const val OPEN = "Open Bluetooth settings"
    const val RETRY = "I removed it, try again"
    const val STILL_THERE_TITLE = "Still in Android's list"
    const val STILL_THERE_LINE = "Remove the pump there first, then try again."
    const val NO_SETTINGS = "This watch has no Bluetooth settings page. Remove the pump in Android's settings, under Connected devices."
}
