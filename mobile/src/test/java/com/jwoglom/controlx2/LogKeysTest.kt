package com.jwoglom.controlx2

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.presentation.util.ShouldLogToFile
import com.jwoglom.controlx2.presentation.util.createSupportBundleZip
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.response.authentication.AbstractCentralChallengeResponse
import com.jwoglom.pumpx2.pump.messages.response.qualifyingEvent.QualifyingEvent
import com.welie.blessed.BluetoothPeripheral
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber
import java.io.File
import java.util.zip.ZipFile

/** Whoever has the pairing code and the derived secret can talk to the pump as this phone does. No log may hold them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LogKeysTest {
    private class Pump(context: Context) : TandemPump(context) {
        override fun onReceiveMessage(p: BluetoothPeripheral?, m: Message?) {}
        override fun onReceiveQualifyingEvent(p: BluetoothPeripheral?, e: MutableSet<QualifyingEvent>?) {}
        override fun onWaitingForPairingCode(p: BluetoothPeripheral?, c: AbstractCentralChallengeResponse?) {}
    }

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val code = "493817"
    private val secret = "0badcafe".repeat(8)
    private val nonce = "a1b2c3d4e5f60718"

    @Before
    fun setUp() = clean()

    @After
    fun clean() {
        Timber.uprootAll()
        PumpState.resetState(context)
        Prefs(context).prefs().edit().clear().commit()
        context.filesDir.listFiles()?.forEach { it.delete() }
    }

    private fun logs() = context.filesDir.listFiles { f -> f.name.startsWith("debugLog-") }.orEmpty().joinToString("\n") { it.readText() }

    private fun assertNoKeys(text: String) = listOf(code, secret, nonce).forEach { assertFalse("$it in: ${text.lines().find { l -> it in l }}", it in text) }

    /** With everything written that can be written, and the library saying it in its own words. */
    @Test
    fun `the library's own lines reach the file without the keys`() {
        Prefs(context).setVerboseFileLoggingEnabled(true)
        setupTimber("MUA", context = context, logToFile = true, shouldLog = ShouldLogToFile(context))
        val pump = Pump(context)
        PumpState.pairingCodeType = PairingCodeType.SHORT_6CHAR
        PumpState.setJpakeDerivedSecret(context, secret)
        val peripheral = mockk<BluetoothPeripheral>(relaxed = true)
        // What the service does on every connection after the first.
        runCatching { pump.pair(peripheral, null, code) }
        PumpState.setJpakeServerNonce(context, nonce)
        runCatching { pump.onPumpConnected(peripheral) }
        PumpStateSupplier.authenticationKey.get()
        PumpState.pairingCodeType = PairingCodeType.LONG_16CHAR
        runCatching { pump.pair(peripheral, null, "aB3dEf5gH7jK9mNp") }

        val logs = logs()
        listOf("PUMP-PAIR(SHORT_6CHAR, CONFIRM", "JpakeDerivedSecret=", "JpakeServerNonce=", "DETERMINE-PUMP-AUTH-KEY-LINE", "PUMP-PAIR(LONG_16CHAR")
            .forEach { assertTrue("the line is still there: $it", it in logs) }
        assertNoKeys(logs)
        assertFalse("aB3dEf5gH7jK9mNp" in logs)
    }

    @Test
    fun `a log from an older version is cleaned on its way out, and older bundles are gone`() {
        File(context.filesDir, "debugLog-MUA.txt").writeText(
            "2026-01-02T03:04:05Z,MUA,TandemPump,4,PUMP-PAIR(SHORT_6CHAR, CONFIRM, pairingCode=$code, derivedSecret=$secret),null\n" +
                "2026-01-02T03:04:06Z,MUA,TandemPump,4,JpakeServerNonce=$nonce,null\n" +
                "2026-01-02T03:04:07Z,MUA,L:Messages,4,CurrentBatteryV2Response[batteryPercent=80],null\n",
        )
        val old = File(context.filesDir, "controlx2-support-bundle-20260101T000000Z.zip").apply { writeText("keys") }
        val zip = createSupportBundleZip(context, "20260102T000000Z")
        val text = ZipFile(zip).use { z -> z.getInputStream(z.getEntry("debugLog-MUA.txt")).bufferedReader().readText() }
        assertNoKeys(text)
        assertEquals(3, text.trim().lines().size)
        assertTrue("CurrentBatteryV2Response[batteryPercent=80],null" in text)
        assertFalse(old.exists())
    }

    @Test
    fun `the debug server says neither the code nor what is kept secret`() {
        Prefs(context).setHttpDebugApiEnabled(true)
        Prefs(context).setHttpDebugApiUsername("me")
        Prefs(context).setHttpDebugApiPassword("hunter22")
        Prefs(context).prefs().edit().putString("initiateBolusSecret", secret).commit()
        val server = HttpDebugApiService(context)
        server.start()
        try {
            fun open(path: String) = java.net.URL("http://127.0.0.1:18282$path").openConnection().apply {
                setRequestProperty("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString("me:hunter22".toByteArray()))
                readTimeout = 5000
            }.getInputStream().bufferedReader()

            val prefs = open("/api/prefs").use { it.readText() }
            assertNoKeys(prefs)
            assertFalse("hunter22" in prefs)
            assertTrue(prefs, "initiateBolusSecret" in prefs && "\"http-debug-api-username\":\"me\"" in prefs)

            open("/api/comm/messages").use { stream ->
                Thread.sleep(300)
                server.onMessagingReceived(MessagePaths.TO_SERVER_SET_PAIRING_CODE, code.toByteArray(), "test")
                val line = generateSequence { stream.readLine() }.first { "set-pairing-code" in it.replace("\\/", "/") }
                assertFalse(code in line)
                assertFalse("its hex", code.toByteArray().joinToString("") { "%02x".format(it) } in line)
            }
        } finally {
            server.stop()
        }
    }
}
