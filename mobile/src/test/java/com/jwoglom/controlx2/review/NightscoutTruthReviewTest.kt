package com.jwoglom.controlx2.review

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDatabase
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.nightscoutState
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatusStore
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncWorker
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Review: "Last sent just now", in green, although the site refused everything.
 *
 * The site here answers as Nightscout does to a wrong API secret: /api/v1/verifyauth is 200 with "UNAUTHORIZED" in the
 * body (lib/api/verifyauth.js), every upload is 401.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightscoutTruthReviewTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val asked = Collections.synchronizedList(mutableListOf<String>())

    private fun site(): Int {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) server.accept().use { s ->
                val input = s.getInputStream().bufferedReader()
                val first = input.readLine() ?: return@use
                var length = 0
                while (true) {
                    val h = input.readLine() ?: break
                    if (h.isEmpty()) break
                    if (h.startsWith("Content-Length:", true)) length = h.substringAfter(":").trim().toInt()
                }
                repeat(length) { input.read() }
                val auth = "verifyauth" in first
                val body = """{"message":"UNAUTHORIZED"}"""
                asked += "$first -> ${if (auth) 200 else 401}"
                s.getOutputStream().write(
                    "HTTP/1.1 ${if (auth) "200 OK" else "401 Unauthorized"}\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray(),
                )
                s.getOutputStream().flush()
            }
        }
        return server.localPort
    }

    private fun sendNow(config: NightscoutSyncConfig): NightscoutSyncStatus {
        val prefs = context.getSharedPreferences("controlx2", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        NightscoutSyncConfig.save(prefs, config)
        NightscoutSyncWorker(context, prefs, 789).syncNow()
        repeat(100) {
            val s = NightscoutSyncStatusStore.load(prefs)
            if (s != NightscoutSyncStatus()) return s
            Thread.sleep(100)
        }
        error("no answer: $asked")
    }

    @Test
    fun `a wrong secret is not shown as sent`() {
        runBlocking {
            val pumpNow = Dates.fromInstantToJan12008EpochSeconds(LocalDateTime.now().toInstant(ZoneOffset.UTC)) - 600
            HistoryLogRepo(HistoryLogDatabase.getDatabase(context).historyLogDao()).apply {
                (1L..3L).forEach { insert(BolusDeliveryHistoryLog(pumpNow + it, it, it.toInt(), 0, setOf(), BolusDeliveryHistoryLog.BolusSource.BLUETOOTH_REMOTE_BOLUS, 0, 3000, 0, 0, 0, 3000), 789) }
            }
        }
        val config = NightscoutSyncConfig(enabled = true, nightscoutUrl = "http://127.0.0.1:${site()}", apiSecret = "wrong-secret-123")
        val status = sendNow(config)
        val shown = nightscoutState(config, status, Instant.now())
        val cursor = runBlocking { NightscoutSyncStateDatabase.getDatabase(context).nightscoutProcessorStateDao().getByType("BOLUS")?.lastProcessedSeqId }
        println("site: $asked\nshown: $shown\nbolus cursor after the refusal: $cursor of 3")
        assertNotEquals("shown: ${shown.title}. The site was asked: $asked", CxTone.OK, shown.tone)
    }

    /** No history at all, so nothing was uploaded. */
    @Test
    fun `nothing to send is not shown as sent`() {
        val config = NightscoutSyncConfig(enabled = true, nightscoutUrl = "http://127.0.0.1:${site()}", apiSecret = "wrong-secret-123")
        NightscoutSyncWorker(context, context.getSharedPreferences("controlx2", Context.MODE_PRIVATE), 1)
        val status = sendNow(config)
        val shown = nightscoutState(config, status, Instant.now())
        println("site: $asked\nshown: $shown")
        assertEquals("shown: ${shown.title}, but no upload was made: $asked", false, shown.title.startsWith("Last sent") && asked.none { "POST" in it || "PUT" in it })
    }
}
