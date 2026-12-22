package com.jwoglom.controlx2

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.pumpx2.shared.L
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import timber.log.Timber

/** The watch writes no log to a file. What goes to Android's own log can be read out with a cable, so no key may be in it. */
@RunWith(RobolectricTestRunner::class)
class WatchLogTest {
    @Before
    @After
    fun noTrees() = Timber.uprootAll()

    @Test
    fun noKeyGoesIntoTheLog() {
        setupTimber("WA", context = ApplicationProvider.getApplicationContext<Context>())
        ShadowLog.clear()
        L.i("TandemPump", "PUMP-PAIR(type=SHORT_6CHAR, pairingCode=482915, derivedSecret=0badc0de0badc0de)")
        Timber.i("wear sendMessage: /to-server/set-pairing-code 482915")
        Timber.d("config NightscoutSyncConfig(enabled=true, apiSecret=correcthorse, syncIntervalMinutes=15)")
        val log = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertTrue("it was written at all", log.contains("PUMP-PAIR") && log.contains("syncIntervalMinutes=15"))
        for (key in listOf("482915", "0badc0de", "correcthorse")) assertFalse(key, log.contains(key))
    }
}
