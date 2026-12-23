package com.jwoglom.controlx2.presentation.screens.sections.components.home

import android.Manifest
import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.SettingsText
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.pumpx2.pump.PumpState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the home page says when the phone or the pairing is in the way, and where its buttons lead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class HomeLinkTest {
    @get:Rule
    val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = shadowOf(context as Application)
    private val nearby = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

    @Before
    fun fresh() {
        Prefs(context).prefs().edit().clear().commit()
        Prefs(context).run { setTosAccepted(true); setServiceEnabled(true); setPumpSetupComplete(true); setAppSetupComplete(true) }
        setUpPreviewState(dataStore)
        app.grantPermissions(*nearby, Manifest.permission.POST_NOTIFICATIONS)
        val bluetooth = context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager
        shadowOf(bluetooth.adapter).setEnabled(true)
    }

    @After
    fun back() = setUpPreviewState(dataStore)

    private fun home() = rule.setContent { LandingForPreview() }

    @Test
    fun itSaysThatNotificationsAreOff() {
        app.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Prefs(context).setInsulinDeliveryActions(true)
        home()
        rule.onNodeWithText("Notifications are off").assertExists()
        rule.onNodeWithText("cannot ask you about a bolus from the watch", substring = true).assertExists()
        rule.onNodeWithText("Open Android's settings").performClick()
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, app.nextStartedActivity.action)
    }

    @Test
    fun itSaysNothingWhileTheyAreOn() {
        home()
        rule.onAllNodesWithText("Notifications are off").assertCountEquals(0)
    }

    /** Before Android 13 there is no permission, only the switch in Android's settings. */
    @Test
    @Config(sdk = [31])
    fun anOlderPhoneKnowsItToo() {
        shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).setNotificationsEnabled(false)
        home()
        rule.onNodeWithText("Notifications are off").assertExists()
    }

    /** The app was just opened and the pump is not near: its name is not known, but the pairing steps of the two models differ. */
    @Test
    fun aMobiThatIsNotNearGetsTheStepsOfAMobi() {
        Prefs(context).setPumpModelName("Tandem Mobi")
        dataStore.setupDeviceName.value = null
        dataStore.pumpConnected.value = false
        dataStore.pumpSetupStage.value = PumpSetupStage.WAITING_PUMP_FINDER_INIT
        dataStore.pairingCodeMissing.value = true
        home()
        rule.onNodeWithText("Pair again").performClick()
        rule.onNodeWithText(SettingsText.pairAgainText(mobi = true)).assertExists()
    }

    @Test
    fun aMissingCodeLeadsToPairingAgain() {
        PumpState.setPairingCode(context, "")
        dataStore.pumpConnected.value = false
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE
        home()
        rule.onNodeWithText("The pump needs a new pairing code").assertExists()
        rule.onNodeWithText("Pair again").performClick()
        rule.onNodeWithText(SettingsText.PAIR_AGAIN_TITLE).assertExists()
        assertTrue("nothing is forgotten before the question", Prefs(context).pumpSetupComplete())
        rule.onNodeWithText(SettingsText.PAIR_AGAIN_CONFIRM).performScrollTo().performClick()
        assertFalse(Prefs(context).pumpSetupComplete())
        assertTrue(Prefs(context).pumpFinderServiceEnabled())
    }
}
