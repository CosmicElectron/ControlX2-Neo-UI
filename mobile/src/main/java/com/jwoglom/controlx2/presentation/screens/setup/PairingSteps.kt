package com.jwoglom.controlx2.presentation.screens.setup

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage.*
import com.jwoglom.controlx2.pump.TandemApp
import com.jwoglom.controlx2.shared.util.prettyPumpName
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType

/*
 * How the pairing machine (PumpSetupStage, 20 stages, moved on by messages from the services) becomes a wizard of a few
 * pages. Nothing here changes a stage. Everything is a plain function, so that each case can be tested.
 */

/** The four things that happen, as the bar at the top counts them. */
internal const val PAIRING_STEPS = 4

internal enum class SetupPage(val step: Int) {
    /** Android has not allowed something the app needs. */
    PERMISSIONS(1),
    BLUETOOTH_OFF(1),
    FIND(1),
    PICK(2),
    CODE_KIND(3),
    CODE(3),
    MOBI_CHARGER(3),
    MOBI_TAP(3),
    WRONG_CODE(3),
    CONNECT(4),

    /** Android itself still holds an old pairing with this pump, and only the user can remove it. */
    STILL_BONDED(4),
    CONNECTED(4),
}

/** What this phone allows right now. The setup machine has no stages for these, so the page looks for itself. */
internal data class PhoneState(
    val nearbyAllowed: Boolean = true,
    /** Only before Android 12. Later versions search for Bluetooth devices without it, and are never asked for it. */
    val locationNeeded: Boolean = false,
    val locationAllowed: Boolean = true,
    /** The phone's own switch for location, where [locationNeeded]. */
    val locationOn: Boolean = true,
    val notificationsAllowed: Boolean = true,
    val bluetoothOn: Boolean = true,
    /** Tandem's own apps that are neither stopped nor switched off. See [TandemApp]. */
    val tandemApps: List<TandemApp> = emptyList(),
) {
    /** The one that may be holding this pump. */
    fun inTheWay(mobi: Boolean): TandemApp? = tandemApps.firstOrNull { it.isForMobi == mobi }

    /** Android lets the app reach the pump. Without it no service runs. */
    val pumpAllowed: Boolean get() = nearbyAllowed && locationAllowed
}

private val beforeThePump = setOf(
    PERMISSIONS_NOT_GRANTED, WAITING_PUMP_FINDER_INIT, PUMP_FINDER_SEARCHING_FOR_PUMPS, PUMP_FINDER_SELECT_PUMP,
)

/** Stages in which the services have not started yet, because they wait for every permission Android was asked for. */
private val servicesNotStarted = setOf(PERMISSIONS_NOT_GRANTED, WAITING_PUMP_FINDER_INIT, WAITING_PUMPX2_INIT)

/** Stages in which the app looks for the pump whose code it has. An old pairing in Android stops it right here. */
private val beforeContact = setOf(WAITING_PUMP_FINDER_CLEANUP, WAITING_PUMPX2_INIT, PUMPX2_SEARCHING_FOR_PUMP)

/** Everything between the code and the pump's yes. */
private val connecting = beforeContact + setOf(
    PUMPX2_PUMP_DISCONNECTED, PUMPX2_PUMP_DISCOVERED, PUMPX2_PUMP_MODEL_METADATA, PUMPX2_INITIAL_PUMP_CONNECTION, PUMPX2_SENDING_PAIRING_CODE,
)

internal fun setupPage(
    stage: PumpSetupStage,
    phone: PhoneState = PhoneState(),
    wentOnWithoutNotifications: Boolean = false,
    pumpsFound: Boolean = true,
    kind: PairingCodeType? = PairingCodeType.SHORT_6CHAR,
    stillBonded: Boolean = false,
    /** False once a pump and its code are saved: a restarted app then goes straight on to that pump. */
    looksForAnyPump: Boolean = true,
    /** The user has asked to type a new code while the app is trying to connect. Its attempts must not turn the page. */
    typesNewCode: Boolean = false,
): SetupPage = when {
    stage == PUMPX2_PUMP_CONNECTED -> SetupPage.CONNECTED
    stage == PERMISSIONS_NOT_GRANTED -> SetupPage.PERMISSIONS
    !phone.nearbyAllowed -> SetupPage.PERMISSIONS
    !phone.locationAllowed && stage in servicesNotStarted -> SetupPage.PERMISSIONS
    !phone.bluetoothOn -> SetupPage.BLUETOOTH_OFF
    !phone.locationOn && (stage in beforeThePump || stage in beforeContact) -> SetupPage.PERMISSIONS
    !phone.notificationsAllowed && !wentOnWithoutNotifications && stage in beforeThePump -> SetupPage.PERMISSIONS
    typesNewCode && stage in connecting -> if (kind == null) SetupPage.CODE_KIND else SetupPage.CODE
    stillBonded && stage in beforeContact -> SetupPage.STILL_BONDED
    else -> when (stage) {
        PERMISSIONS_NOT_GRANTED -> SetupPage.PERMISSIONS
        WAITING_PUMP_FINDER_INIT -> if (looksForAnyPump) SetupPage.FIND else SetupPage.CONNECT
        PUMP_FINDER_SEARCHING_FOR_PUMPS -> SetupPage.FIND
        PUMP_FINDER_SELECT_PUMP -> if (pumpsFound) SetupPage.PICK else SetupPage.FIND
        PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE -> SetupPage.CODE_KIND
        // Without a known kind there would be no boxes to type into.
        PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE,
        PUMPX2_WAITING_FOR_PAIRING_CODE -> if (kind == null) SetupPage.CODE_KIND else SetupPage.CODE
        PUMP_FINDER_MOBI_ENTER_PAIRING_CODE -> SetupPage.CODE
        PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD -> SetupPage.MOBI_CHARGER
        PUMP_FINDER_MOBI_PICK_UP_AND_TAP -> SetupPage.MOBI_TAP
        PUMPX2_INVALID_PAIRING_CODE -> SetupPage.WRONG_CODE
        WAITING_PUMP_FINDER_CLEANUP,
        WAITING_PUMPX2_INIT,
        PUMPX2_SEARCHING_FOR_PUMP,
        PUMPX2_PUMP_DISCONNECTED,
        PUMPX2_PUMP_DISCOVERED,
        PUMPX2_PUMP_MODEL_METADATA,
        PUMPX2_INITIAL_PUMP_CONNECTION,
        PUMPX2_SENDING_PAIRING_CODE -> SetupPage.CONNECT
        PUMPX2_PUMP_CONNECTED -> SetupPage.CONNECTED
    }
}

/** Where "Back" goes. Back only turns a page: it forgets nothing and never undoes what the pump has done. */
internal sealed interface BackTo {
    /** Nowhere: from here on the services are talking to the pump, and only "Start over" makes sense. */
    object Nowhere : BackTo
    object Welcome : BackTo
    data class Stage(val stage: PumpSetupStage) : BackTo
}

internal fun backTo(page: SetupPage, stage: PumpSetupStage): BackTo = when (page) {
    SetupPage.PERMISSIONS, SetupPage.BLUETOOTH_OFF, SetupPage.FIND ->
        if (stage in beforeThePump) BackTo.Welcome else BackTo.Nowhere
    SetupPage.PICK -> BackTo.Stage(PUMP_FINDER_SEARCHING_FOR_PUMPS)
    SetupPage.CODE_KIND, SetupPage.CODE -> when (stage) {
        PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE -> BackTo.Stage(PUMP_FINDER_SELECT_PUMP)
        PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE -> BackTo.Stage(PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE)
        PUMP_FINDER_MOBI_ENTER_PAIRING_CODE -> BackTo.Stage(PUMP_FINDER_SELECT_PUMP)
        else -> BackTo.Nowhere
    }
    // The Mobi pages follow the pump's own state and would jump forward again at once, so back leads out of all of them.
    SetupPage.MOBI_CHARGER, SetupPage.MOBI_TAP -> BackTo.Stage(PUMP_FINDER_SELECT_PUMP)
    SetupPage.CONNECT, SetupPage.STILL_BONDED, SetupPage.WRONG_CODE, SetupPage.CONNECTED -> BackTo.Nowhere
}

/** What the app is waiting for. Null while it is the user's turn: then no time runs, and nobody is told to hurry. */
internal enum class WaitingFor(val helpAfterSeconds: Int) {
    /** The app's own background service. */
    SERVICE(15),

    /** Any pump to show up. The user is still walking through the pump's menus, which takes a while. */
    ANY_PUMP(60),

    /** The chosen pump to connect and take the code. */
    THIS_PUMP(20),
}

internal fun waitingFor(page: SetupPage, stage: PumpSetupStage): WaitingFor? = when (page) {
    SetupPage.FIND -> if (stage == WAITING_PUMP_FINDER_INIT) WaitingFor.SERVICE else WaitingFor.ANY_PUMP
    SetupPage.CONNECT -> if (stage == WAITING_PUMPX2_INIT || stage == WAITING_PUMP_FINDER_INIT) WaitingFor.SERVICE else WaitingFor.THIS_PUMP
    else -> null
}

internal class Help(val title: String, val steps: List<String>)

/** @param app what Tandem's app is called, when that may be holding the pump. Otherwise nobody hears of it. */
internal fun helpFor(waiting: WaitingFor, mobi: Boolean, app: String? = null): Help = when (waiting) {
    WaitingFor.SERVICE -> Help(
        "The app's pump service has not started",
        listOf(
            "Turn Bluetooth off and on again.",
            "Open the app's settings below and check that Nearby devices is allowed.",
            "On the same page tap Force stop, then open ControlX2 again.",
            "If nothing else helps, tap Storage there, then Clear storage. That erases this app's settings, and you start again from the beginning.",
        ),
    )
    WaitingFor.ANY_PUMP -> Help(
        "No pump found yet",
        listOfNotNull(app?.let(::stopFirst)) + if (mobi) listOf(
            "Take the pump off the charging pad and put it back.",
            "Keep the phone next to it.",
            "Turn Bluetooth on the phone off and on again.",
        ) else listOf(
            "Keep the phone next to the pump.",
            "Check that Mobile Connection is on. If the pump shows Unpair Device, it is still paired with another phone or app: tap that first.",
            "Turn Bluetooth on the phone off and on again.",
        ),
    )
    WaitingFor.THIS_PUMP -> Help(
        "This takes longer than usual",
        listOfNotNull(
            app?.let(::stopFirst),
            "Keep the phone next to the pump.",
            "If Android asks whether to pair with the pump, tap Pair. The question can hide in the notifications.",
            "Turn Bluetooth on the phone off and on again.",
            if (mobi) null else "If the code on the pump is older than five minutes, tap Pair Device there again, then Enter a new code.",
        ),
    )
}

private fun stopFirst(app: String) = "$app is on this phone and may be holding the pump. Open its page and tap Force stop."

/** How to get the pump ready. Words in *stars* are the pump's own, exactly as they stand on its screen. */
internal fun findSteps(mobi: Boolean): List<String> = if (mobi) listOf(
    "Put the Mobi on its charging pad.",
    "Check that it is on and charging.",
    "If it does not show up here, take it off the pad and put it back.",
) else listOf(
    "On the pump's Home screen tap *OPTIONS*, the down arrow, then *Device Settings*.",
    "Tap *Bluetooth Settings* and turn on *Mobile Connection*.",
    "The pump asks if you want to pair now: tap the tick. If Mobile Connection was on already, tap *Pair Device*. If it shows *Unpair Device*, tap that first: it is still paired with another phone or app.",
    "The pump shows a *Pairing Code*. Leave that screen open. The cross on it cancels the pairing.",
)

/** Turns the *starred* words into bold ones. */
internal fun pumpWords(text: String): AnnotatedString = buildAnnotatedString {
    text.split('*').forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
    }
}

internal enum class Progress { DONE, NOW, LATER }

/** The three things that happen after the code was given, in the order they happen. */
internal fun connectProgress(stage: PumpSetupStage): List<Pair<String, Progress>> {
    val now = when (stage) {
        PUMPX2_PUMP_DISCOVERED, PUMPX2_PUMP_MODEL_METADATA, PUMPX2_INITIAL_PUMP_CONNECTION -> 1
        PUMPX2_WAITING_FOR_PAIRING_CODE, PUMPX2_SENDING_PAIRING_CODE -> 2
        PUMPX2_PUMP_CONNECTED -> 3
        else -> 0
    }
    return listOf("Look for the pump", "Connect over Bluetooth", "The pump checks the code").mapIndexed { i, name ->
        name to if (i < now) Progress.DONE else if (i == now) Progress.NOW else Progress.LATER
    }
}

/** The name on a found pump's card. The finder reports a pump that does not say its name as "NO NAME". */
internal fun foundPumpName(name: String): String =
    if (name.isBlank() || name == "NO NAME" || name == "null") "Pump without a name" else prettyPumpName(name)

/** Entries that carry no address are noise: an empty list arrives as one empty entry. */
internal fun realPumps(pumps: List<Pair<String, String>>?): List<Pair<String, String>> =
    pumps.orEmpty().filter { it.second.isNotBlank() && it.second != "null" }.distinctBy { it.second }
