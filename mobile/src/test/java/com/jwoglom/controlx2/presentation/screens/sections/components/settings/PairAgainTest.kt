package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Forgetting the pump throws the keys away at once, and a running bolus could not be stopped from this phone any more. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class PairAgainTest {
    @get:Rule
    val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val line = object : PhoneBolus.Line {
        override fun isConnected() = true
        override fun send(type: SendType, messages: List<Message>) {}
        override fun requestBolus(request: InitiateBolusRequest) {}
        override fun forgetRequest(bolusId: Int) {}
    }

    @Before
    fun connect() = PhoneBolus.connect(context, line)

    @After
    fun disconnect() {
        PhoneBolus.session.flow.done()
        PhoneBolus.disconnect(line)
    }

    private fun bolusEnds() {
        PhoneBolus.onPumpMessage(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
        PhoneBolus.onPumpMessage(LastBolusStatusResponse(1, 77, 100, 4100, BolusStatus.COMPLETE.id(), 0, 0, 0, byteArrayOf(0, 0)))
    }

    @Test
    fun notWhileABolusIsUnderWay() {
        rule.setContent { CxPreview { PairAgainDialog(mobi = false, sendMessage = { _, _ -> }, onClose = {}) } }
        rule.onNodeWithText(SettingsText.PAIR_AGAIN_CONFIRM).assertIsEnabled()
        rule.runOnIdle {
            PhoneBolus.session.flow.follow(4.1, 77)
            PhoneBolus.onPumpMessage(CurrentBolusStatusResponse(1, 77, 100, 4100, 8, 0))
        }
        rule.onNodeWithText(SettingsText.PAIR_AGAIN_CONFIRM).assertIsNotEnabled()
        rule.onNodeWithText(SettingsText.PAIR_AGAIN_AFTER_BOLUS).assertExists()
        rule.runOnIdle { bolusEnds() }
        rule.waitForIdle()
        assertEquals(true, PhoneBolus.session.flow.stage is BolusStage.Finished)
        rule.onNodeWithText(SettingsText.PAIR_AGAIN_CONFIRM).assertIsEnabled()
        rule.onNodeWithText(SettingsText.pairAgainText(false)).assertExists()
    }
}
