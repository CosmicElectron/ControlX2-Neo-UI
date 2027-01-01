package com.jwoglom.controlx2.presentation.screens.setup

import com.jwoglom.controlx2.presentation.components.LinkBlock
import com.jwoglom.controlx2.presentation.components.linkBlock
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage.*
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which page a stage of the pairing machine is drawn as. A wrong page here leaves someone stuck with their pump. */
class PairingStepsTest {
    private val expected = mapOf(
        PERMISSIONS_NOT_GRANTED to SetupPage.PERMISSIONS,
        WAITING_PUMP_FINDER_INIT to SetupPage.FIND,
        PUMP_FINDER_SEARCHING_FOR_PUMPS to SetupPage.FIND,
        PUMP_FINDER_SELECT_PUMP to SetupPage.PICK,
        PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE to SetupPage.CODE_KIND,
        PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE to SetupPage.CODE,
        PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD to SetupPage.MOBI_CHARGER,
        PUMP_FINDER_MOBI_PICK_UP_AND_TAP to SetupPage.MOBI_TAP,
        PUMP_FINDER_MOBI_ENTER_PAIRING_CODE to SetupPage.CODE,
        WAITING_PUMP_FINDER_CLEANUP to SetupPage.CONNECT,
        WAITING_PUMPX2_INIT to SetupPage.CONNECT,
        PUMPX2_SEARCHING_FOR_PUMP to SetupPage.CONNECT,
        PUMPX2_PUMP_DISCONNECTED to SetupPage.CONNECT,
        PUMPX2_PUMP_DISCOVERED to SetupPage.CONNECT,
        PUMPX2_PUMP_MODEL_METADATA to SetupPage.CONNECT,
        PUMPX2_INITIAL_PUMP_CONNECTION to SetupPage.CONNECT,
        PUMPX2_WAITING_FOR_PAIRING_CODE to SetupPage.CODE,
        PUMPX2_SENDING_PAIRING_CODE to SetupPage.CONNECT,
        PUMPX2_INVALID_PAIRING_CODE to SetupPage.WRONG_CODE,
        PUMPX2_PUMP_CONNECTED to SetupPage.CONNECTED,
    )

    @Test
    fun everyStageHasItsPage() {
        assertEquals(20, PumpSetupStage.values().size)
        assertEquals(PumpSetupStage.values().toSet(), expected.keys)
        expected.forEach { (stage, page) -> assertEquals(stage.name, page, setupPage(stage)) }
    }

    @Test
    fun withoutTheKindOfCodeThePageAsksForIt() {
        assertEquals(SetupPage.CODE_KIND, setupPage(PUMPX2_WAITING_FOR_PAIRING_CODE, kind = null))
        assertEquals(SetupPage.CODE_KIND, setupPage(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, kind = null))
        assertEquals(SetupPage.CODE, setupPage(PUMP_FINDER_MOBI_ENTER_PAIRING_CODE, kind = null)) // a Mobi has one kind only
    }

    @Test
    fun aRestartedAppWithASavedCodeGoesStraightToConnecting() {
        assertEquals(SetupPage.CONNECT, setupPage(WAITING_PUMP_FINDER_INIT, looksForAnyPump = false))
        assertEquals(WaitingFor.SERVICE, waitingFor(SetupPage.CONNECT, WAITING_PUMP_FINDER_INIT))
        assertEquals(BackTo.Nowhere, backTo(SetupPage.CONNECT, WAITING_PUMP_FINDER_INIT))
    }

    @Test
    fun anEmptyListOfPumpsIsStillSearching() {
        assertEquals(SetupPage.FIND, setupPage(PUMP_FINDER_SELECT_PUMP, pumpsFound = false))
    }

    @Test
    fun aMissingPermissionIsShownInEveryStageThatNeedsIt() {
        val nothing = PhoneState(nearbyAllowed = false, locationAllowed = false, notificationsAllowed = false)
        PumpSetupStage.values().filter { it != PUMPX2_PUMP_CONNECTED }.forEach {
            assertEquals(it.name, SetupPage.PERMISSIONS, setupPage(it, nothing))
        }
        assertEquals(SetupPage.CONNECTED, setupPage(PUMPX2_PUMP_CONNECTED, nothing))
    }

    @Test
    fun locationOnlyHoldsUpWhatWaitsForIt() {
        val phone = PhoneState(locationAllowed = false)
        assertEquals(SetupPage.PERMISSIONS, setupPage(WAITING_PUMP_FINDER_INIT, phone))
        // The search runs already, so there is nothing to hold up.
        assertEquals(SetupPage.FIND, setupPage(PUMP_FINDER_SEARCHING_FOR_PUMPS, phone))
        assertEquals(SetupPage.CONNECT, setupPage(PUMPX2_SEARCHING_FOR_PUMP, phone))
    }

    /** Before Android 12 a search finds nothing while the phone's location is off, and nothing else says so. */
    @Test
    fun locationSwitchedOffIsSaidWhileTheAppSearches() {
        val phone = PhoneState(locationNeeded = true, locationOn = false)
        listOf(WAITING_PUMP_FINDER_INIT, PUMP_FINDER_SEARCHING_FOR_PUMPS, PUMPX2_SEARCHING_FOR_PUMP).forEach {
            assertEquals(it.name, SetupPage.PERMISSIONS, setupPage(it, phone))
        }
        assertEquals(SetupPage.CODE, setupPage(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, phone))
        assertEquals(SetupPage.CONNECT, setupPage(PUMPX2_INITIAL_PUMP_CONNECTION, phone))
    }

    @Test
    fun aNewCodeCanBeTypedWhileTheAppGoesOnTrying() {
        val trying = expected.filterValues { it == SetupPage.CONNECT }.keys + PUMPX2_WAITING_FOR_PAIRING_CODE
        trying.forEach {
            assertEquals(it.name, SetupPage.CODE, setupPage(it, typesNewCode = true))
            assertEquals(it.name, SetupPage.CODE_KIND, setupPage(it, kind = null, typesNewCode = true))
        }
        assertEquals(SetupPage.WRONG_CODE, setupPage(PUMPX2_INVALID_PAIRING_CODE, typesNewCode = true))
        assertEquals(SetupPage.CONNECTED, setupPage(PUMPX2_PUMP_CONNECTED, typesNewCode = true))
    }

    @Test
    fun theHomePageNamesWhatThePhoneIsMissing() {
        assertNull(linkBlock(PhoneState(), holdsLink = true))
        assertNull(linkBlock(PhoneState(notificationsAllowed = false), holdsLink = true))
        assertEquals(LinkBlock.BLUETOOTH_OFF, linkBlock(PhoneState(bluetoothOn = false), holdsLink = true))
        assertNull("the watch talks to the pump", linkBlock(PhoneState(bluetoothOn = false), holdsLink = false))
        assertEquals(LinkBlock.NOT_ALLOWED, linkBlock(PhoneState(nearbyAllowed = false, bluetoothOn = false), holdsLink = true))
        assertEquals(LinkBlock.NOT_ALLOWED, linkBlock(PhoneState(locationNeeded = true, locationAllowed = false), holdsLink = false))
    }

    @Test
    fun notificationsCanBeDoneWithout() {
        val phone = PhoneState(notificationsAllowed = false)
        assertEquals(SetupPage.PERMISSIONS, setupPage(PUMP_FINDER_SELECT_PUMP, phone))
        assertEquals(SetupPage.PICK, setupPage(PUMP_FINDER_SELECT_PUMP, phone, wentOnWithoutNotifications = true))
        // Once a pump is chosen nobody is interrupted any more.
        assertEquals(SetupPage.CODE, setupPage(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, phone))
    }

    @Test
    fun bluetoothOffIsSaid() {
        assertEquals(SetupPage.BLUETOOTH_OFF, setupPage(PUMP_FINDER_SEARCHING_FOR_PUMPS, PhoneState(bluetoothOn = false)))
        assertEquals(SetupPage.BLUETOOTH_OFF, setupPage(PUMPX2_PUMP_DISCONNECTED, PhoneState(bluetoothOn = false)))
    }

    @Test
    fun anOldPairingInAndroidIsShownUntilThePumpIsFound() {
        listOf(WAITING_PUMP_FINDER_CLEANUP, WAITING_PUMPX2_INIT, PUMPX2_SEARCHING_FOR_PUMP).forEach {
            assertEquals(SetupPage.STILL_BONDED, setupPage(it, stillBonded = true))
        }
        assertEquals(SetupPage.CONNECT, setupPage(PUMPX2_PUMP_DISCOVERED, stillBonded = true))
        assertEquals(SetupPage.CONNECTED, setupPage(PUMPX2_PUMP_CONNECTED, stillBonded = true))
    }

    @Test
    fun backLeadsOnePageBackAndNeverToAnError() {
        fun back(stage: PumpSetupStage) = backTo(setupPage(stage), stage)
        assertEquals(BackTo.Welcome, back(WAITING_PUMP_FINDER_INIT))
        assertEquals(BackTo.Welcome, back(PUMP_FINDER_SEARCHING_FOR_PUMPS))
        assertEquals(BackTo.Stage(PUMP_FINDER_SEARCHING_FOR_PUMPS), back(PUMP_FINDER_SELECT_PUMP))
        assertEquals(BackTo.Stage(PUMP_FINDER_SELECT_PUMP), back(PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE))
        assertEquals(BackTo.Stage(PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE), back(PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE))
        listOf(PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD, PUMP_FINDER_MOBI_PICK_UP_AND_TAP, PUMP_FINDER_MOBI_ENTER_PAIRING_CODE).forEach {
            assertEquals(BackTo.Stage(PUMP_FINDER_SELECT_PUMP), back(it))
        }
        // The old "Back" on the connected page showed "invalid code" for a pump that was paired.
        assertEquals(BackTo.Nowhere, back(PUMPX2_PUMP_CONNECTED))
        PumpSetupStage.values().filter { it.ordinal >= WAITING_PUMP_FINDER_CLEANUP.ordinal }.forEach {
            assertEquals(it.name, BackTo.Nowhere, back(it))
        }
    }

    @Test
    fun noClockRunsWhileItIsTheUsersTurn() {
        fun waiting(stage: PumpSetupStage) = waitingFor(setupPage(stage), stage)
        listOf(
            PERMISSIONS_NOT_GRANTED, PUMP_FINDER_SELECT_PUMP, PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE,
            PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, PUMP_FINDER_MOBI_PLACE_ON_CHARGING_PAD, PUMP_FINDER_MOBI_PICK_UP_AND_TAP,
            PUMP_FINDER_MOBI_ENTER_PAIRING_CODE, PUMPX2_WAITING_FOR_PAIRING_CODE, PUMPX2_INVALID_PAIRING_CODE, PUMPX2_PUMP_CONNECTED,
        ).forEach { assertNull(it.name, waiting(it)) }
        assertEquals(WaitingFor.SERVICE, waiting(WAITING_PUMP_FINDER_INIT))
        assertEquals(WaitingFor.SERVICE, waiting(WAITING_PUMPX2_INIT))
        assertEquals(WaitingFor.ANY_PUMP, waiting(PUMP_FINDER_SEARCHING_FOR_PUMPS))
        // A link that comes and goes keeps one clock, or the help would never appear.
        listOf(PUMPX2_SEARCHING_FOR_PUMP, PUMPX2_PUMP_DISCOVERED, PUMPX2_INITIAL_PUMP_CONNECTION, PUMPX2_PUMP_DISCONNECTED).forEach {
            assertEquals(WaitingFor.THIS_PUMP, waiting(it))
        }
    }

    @Test
    fun progressFollowsTheStages() {
        fun now(stage: PumpSetupStage) = connectProgress(stage).firstOrNull { it.second == Progress.NOW }?.first
        assertEquals("Look for the pump", now(WAITING_PUMP_FINDER_CLEANUP))
        assertEquals("Look for the pump", now(PUMPX2_PUMP_DISCONNECTED))
        assertEquals("Connect over Bluetooth", now(PUMPX2_PUMP_DISCOVERED))
        // Android's own question comes while the first connection stands, before any code is sent.
        assertEquals("Connect over Bluetooth", now(PUMPX2_INITIAL_PUMP_CONNECTION))
        assertEquals("The pump checks the code", now(PUMPX2_SENDING_PAIRING_CODE))
        assertTrue(connectProgress(PUMPX2_PUMP_CONNECTED).all { it.second == Progress.DONE })
    }

    @Test
    fun pumpsAreNamedAsPeopleKnowThem() {
        assertEquals("t:slim X2 ··789", foundPumpName("tslim X2 ***789"))
        assertEquals("Pump without a name", foundPumpName("NO NAME"))
        assertEquals(listOf("a" to "AA:BB"), realPumps(listOf("" to "", "a" to "AA:BB", "a" to "AA:BB", "x" to "null")))
        assertEquals(emptyList<Pair<String, String>>(), realPumps(null))
    }

    @Test
    fun thePumpsOwnWordsStandOut() {
        val text = pumpWords("Tap *OPTIONS*, then *Device Settings*.")
        assertEquals("Tap OPTIONS, then Device Settings.", text.text)
        assertEquals(listOf("OPTIONS", "Device Settings"), text.spanStyles.map { text.text.substring(it.start, it.end) })
    }

    @Test
    fun everyWaitHasHelpAndNoneIsForTheOtherPump() {
        WaitingFor.values().forEach { waiting ->
            listOf(true, false).forEach { assertNotNull(helpFor(waiting, it).steps.first()) }
        }
        assertTrue(helpFor(WaitingFor.ANY_PUMP, mobi = false).steps.none { it.contains("charging pad") })
        for (mobi in listOf(true, false)) for (waiting in listOf(WaitingFor.ANY_PUMP, WaitingFor.THIS_PUMP)) {
            assertTrue("Tandem's own app is named first where it can be in the way", helpFor(waiting, mobi, "t:connect").steps.first().startsWith("t:connect is on this phone"))
            assertTrue("and not at all where it cannot", helpFor(waiting, mobi).steps.none { "Tandem" in it || "t:connect" in it })
        }
        assertTrue(findSteps(mobi = false).none { it.contains("Mobi ") || it.contains("charging") })
        // A pump that is still paired with the official app has to let go of that first.
        assertTrue(findSteps(mobi = false)[2].contains("Unpair Device"))
    }

    @Test
    fun codesAreCleanedAndNeverCutToFitFromTheClipboard() {
        val short = PairingCodeType.SHORT_6CHAR
        val long = PairingCodeType.LONG_16CHAR
        assertEquals("1234", cleanCode("12a3-4", short))
        assertEquals("aB3dEf5g", cleanCode("aB3d-Ef5g é", long)) // capitals stay as they are typed
        assertTrue(isWholeCode("123 456", short))
        assertEquals("123456", codeFromClipboard("Code: 123 456", short))
        assertNull(codeFromClipboard("1234567", short))
        assertNull(codeFromClipboard("123456", long))
        assertNull(codeFromClipboard(null, short))
        assertEquals("Type the code the pump shows: 6 digits.", codeProblem("", short))
        assertEquals("One digit is missing. The code has 6 digits.", codeProblem("12345", short))
        assertEquals("12 characters are missing. The code has 16 letters and numbers.", codeProblem("abcd", long))
        assertNull(codeProblem("aB3d-Ef5g-H7jK-9mNp", long))
    }

    @Test
    fun theSavedKindOfCodeIsReadBack() {
        assertEquals(PairingCodeType.SHORT_6CHAR, savedCodeKind("SHORT_6CHAR"))
        assertEquals(PairingCodeType.LONG_16CHAR, savedCodeKind("LONG_16CHAR"))
        assertNull(savedCodeKind(""))
        assertNull(savedCodeKind(null))
        assertNull(savedCodeKind("something else"))
    }
}
