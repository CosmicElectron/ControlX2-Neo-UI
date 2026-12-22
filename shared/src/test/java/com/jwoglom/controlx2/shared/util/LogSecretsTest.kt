package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines are the ones pumpX2 1.9.0 and this app write, with made-up keys. */
class LogSecretsTest {
    private val secret = "0badcafe".repeat(8)
    private val nonce = "a1b2c3d4e5f60718"

    @After
    fun clean() {
        PumpStateSupplier.pumpPairingCode = null
        PumpStateSupplier.jpakeDerivedSecretHex = null
        PumpStateSupplier.jpakeServerNonceHex = null
    }

    private fun hides(line: String, vararg keys: String): String {
        val out = LogSecrets.hide(line)
        keys.forEach { assertFalse("$it is still in: $out", it in out) }
        assertTrue(out, LogSecrets.HIDDEN in out)
        return out
    }

    @Test
    fun `the lines of pumpX2 lose their keys and nothing else`() {
        assertEquals(
            "PUMP-PAIR(SHORT_6CHAR, CONFIRM, pairingCode=(hidden), derivedSecret=(hidden))",
            hides("PUMP-PAIR(SHORT_6CHAR, CONFIRM, pairingCode=493817, derivedSecret=$secret)", "493817", secret),
        )
        assertEquals("PUMP-PAIR(SHORT_6CHAR, BOOTSTRAP, pairingCode=(hidden))", hides("PUMP-PAIR(SHORT_6CHAR, BOOTSTRAP, pairingCode=493817)", "493817"))
        assertEquals("PUMP-PAIR(LONG_16CHAR, (hidden))", hides("PUMP-PAIR(LONG_16CHAR, aB3dEf5gH7jK9mNp)", "aB3d"))
        hides("JpakeDerivedSecret=$secret", secret)
        hides("JpakeServerNonce=$nonce", nonce)
        hides("derivedSecret=$secret", secret)
        hides("Req3 DerivedSecret=$secret", secret)
        hides("Req4: serverNonce3=$nonce", nonce)
        hides("serverNonce4=$nonce", nonce)
        hides(
            "DETERMINE-PUMP-AUTH-KEY-LINE PUMP_AUTHENTICATION_KEY=99ff99ff PUMP_JPAKE_DERIVED_SECRET=$secret PUMP_JPAKE_SERVER_NONCE=$nonce",
            "99ff99ff", secret, nonce,
        )
        hides("DETERMINE-PUMP-AUTH-KEY-LINE PUMP_AUTHENTICATION_KEY=aB3dEf5gH7jK9mNp PUMP_JPAKE=NULL", "aB3d")
    }

    @Test
    fun `the lines of the app lose the code, old ones too`() {
        hides("mobile sendMessage: /to-server/set-pairing-code 493817", "493817")
        hides("phone messageReceived: /to-server/set-pairing-code: 493817 from local", "493817").let { assertTrue(it.endsWith(" from local")) }
        hides("service messageReceived: /to-server/set-pairing-code aB3dEf5gH7jK9mNp from local", "aB3d")
        hides("invalid-pairing-code with code: 493817", "493817")
        hides("Pairing with saved code: 493817 centralChallenge: null", "493817")
        val exported = """{"pairingCode":"493817","jpakeDerivedSecret":"$secret","jpakeServerNonce":"$nonce","savedBluetoothMAC":"AA:BB"}"""
        assertEquals("""{"pairingCode":"(hidden)","jpakeDerivedSecret":"(hidden)","jpakeServerNonce":"(hidden)","savedBluetoothMAC":"AA:BB"}""", hides(exported, "493817", secret, nonce))
        hides("""{\"pairingCode\":\"493817\"}""", "493817")
    }

    @Test
    fun `the Nightscout secret is one of them`() {
        hides("NightscoutSyncConfig(enabled=true, nightscoutUrl=https://example.org, apiSecret=correct-horse, syncIntervalMinutes=5)", "correct-horse")
            .let { assertTrue(it, "https://example.org" in it && "syncIntervalMinutes=5" in it) }
        hides("GET https://example.org/api/v1/entries?token=reader-12ab&count=1", "reader-12ab").let { assertTrue(it.endsWith("&count=1")) }
        hides("GET https://correct-horse@example.org/api/v1", "correct-horse")
        assertTrue(listOf("nightscout_api_secret", "initiateBolusSecret", "http-debug-api-password", "pairingCode", "jpakeServerNonce").all(LogSecrets::isSecret))
        assertFalse(listOf("pumpfinder-pairing-code-type", "tos-accepted", "http-debug-api-username", "pumpfinder-pump-mac").any(LogSecrets::isSecret))
    }

    @Test
    fun `what helps to find a fault stays`() {
        listOf(
            "Starting CommService in standard mode: filterToMac=AA:BB pairingCodeType=SHORT_6CHAR",
            "onWaitingForPairingCode: no saved pairing code, waiting for user input",
            "set-pairing-code received in service",
            "sendPumpPairingMessage: cannot send pump pairing message: lastPeripheral=null pairingCodeCentralChallenge=null",
            "PumpSession(token=PumpSessionToken(id=3), isActive=true)",
            "PARSED-MESSAGE(txId=3  , AUTHORIZATION):\tJpake3SessionKeyResponse[appInstanceId=0,deviceKeyNonce={1,2,3}]",
            "HISTORY-LOG-MESSAGE(493817): BolusCompletedHistoryLog[bolusId=1234]",
            "https://example.org/api/v1/entries?count=1",
        ).forEach { assertEquals(it, LogSecrets.hide(it)) }
    }

    @Test
    fun `the keys in use are found without their name`() {
        PumpStateSupplier.pumpPairingCode = java.util.function.Supplier { "493817" }
        PumpStateSupplier.jpakeDerivedSecretHex = java.util.function.Supplier { secret }
        PumpStateSupplier.jpakeServerNonceHex = java.util.function.Supplier { "" }
        assertEquals("typed (hidden), then $HID.", LogSecrets.hide("typed 493817, then $secret."))
        assertEquals("a longer number is another number", "1493817 and 4938170", LogSecrets.hide("1493817 and 4938170"))
    }

    private companion object { const val HID = LogSecrets.HIDDEN }
}
