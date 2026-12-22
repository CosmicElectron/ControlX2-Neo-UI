package com.jwoglom.controlx2.review

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.presentation.util.ShouldLogToFile
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.response.authentication.AbstractCentralChallengeResponse
import com.jwoglom.pumpx2.pump.messages.response.qualifyingEvent.QualifyingEvent
import com.welie.blessed.BluetoothPeripheral
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

/** Review: "Share the debug logs" says the logs can hold the serial number and readings. They hold the pump's keys too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LogKeysReviewTest {
    private class Pump(context: Context) : TandemPump(context) {
        override fun onReceiveMessage(p: BluetoothPeripheral?, m: Message?) {}
        override fun onReceiveQualifyingEvent(p: BluetoothPeripheral?, e: MutableSet<QualifyingEvent>?) {}
        override fun onWaitingForPairingCode(p: BluetoothPeripheral?, c: AbstractCentralChallengeResponse?) {}
    }

    @Test
    fun `the pairing keys are not in the log files that are shared`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Timber.uprootAll()
        setupTimber("MUA", context = context, logToFile = true, shouldLog = ShouldLogToFile(context))
        val pump = Pump(context)
        PumpState.pairingCodeType = PairingCodeType.SHORT_6CHAR
        PumpState.setJpakeDerivedSecret(context, "0badcafe".repeat(8))
        // What the service does on every connection after the first.
        try { pump.pair(mockk(relaxed = true), null, "493817") } catch (e: Throwable) { println("after the log line: $e") }
        Thread.sleep(500)
        val logs = context.filesDir.listFiles { f -> f.name.startsWith("debugLog-") }.orEmpty().joinToString("\n") { it.readText() }
        println(logs.lines().filter { "PUMP-PAIR" in it })
        assertFalse("the shared log holds the pairing code and the derived secret", "493817" in logs || "0badcafe" in logs)
    }
}
