package com.jwoglom.controlx2.sync.nightscout

import com.jwoglom.controlx2.sync.nightscout.api.NightscoutAuthException
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutHttpException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class NightscoutFailureWordsTest {
    private val failures = listOf(
        NightscoutAuthException("Nightscout API auth failed (401): {}") to "refused the API secret",
        NightscoutHttpException(404, "HTTP 404") to "no Nightscout site at this address",
        NightscoutHttpException(502, "HTTP 502 <html>") to "a problem of its own",
        NightscoutHttpException(413, "HTTP 413") to "did not take the data",
        UnknownHostException("Unable to resolve host \"x\"") to "was not found",
        SocketTimeoutException("timeout") to "did not answer",
        SSLHandshakeException("Trust anchor for certification path not found.") to "no secure connection",
        ConnectException("Failed to connect to /10.0.0.1:443") to "could not be reached",
        IllegalStateException("closed") to "did not work",
        null to "did not work",
    )

    @Test
    fun everyFailureSaysWhatHappenedWithoutTheRawError() = failures.forEach { (e, part) ->
        val words = nightscoutFailureWords(e)
        assertTrue(words, part in words)
        assertTrue(words, words.endsWith("."))
        assertFalse(words, words.any(Char::isDigit) || e?.message.orEmpty().let { it.isNotEmpty() && it in words })
    }

    @Test
    fun aRefusedSecretPointsToTheSecret() =
        assertEquals("The site refused the API secret. Check that it is typed exactly as on the site.", nightscoutFailureWords(NightscoutAuthException("HTTP 403")))
}
