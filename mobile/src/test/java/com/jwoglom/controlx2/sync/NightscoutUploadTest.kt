package com.jwoglom.controlx2.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncState
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDatabase
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.nightscoutState
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncCoordinator
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatusStore
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncWorker
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.SyncResult
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutClient
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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

/** The upload to Nightscout against a site that answers as Nightscout does, also when it refuses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightscoutUploadTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** What was sent and taken: path and record number, in order. */
    private val taken = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    private val glucose = Collections.synchronizedList(mutableListOf<Int>())
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var refused: Set<String> = emptySet()
    @Volatile private var knowsSecret = true
    private lateinit var server: ServerSocket
    private lateinit var history: HistoryLogDatabase
    private lateinit var positions: NightscoutSyncStateDatabase

    /** One of its own for each test: what a record says is remembered for the whole process by pump and number. */
    private val thisPump = pumps.also { pumps += 2 }
    private var kinds = setOf(ProcessorType.CGM_READING, ProcessorType.BOLUS)

    /** verifyauth is 200 for any secret and says "UNAUTHORIZED" in the text (lib/api/verifyauth.js). An upload is then 401. */
    @Before
    fun openSite() {
        history = Room.inMemoryDatabaseBuilder(context, HistoryLogDatabase::class.java).allowMainThreadQueries().build()
        positions = Room.inMemoryDatabaseBuilder(context, NightscoutSyncStateDatabase::class.java).allowMainThreadQueries().build()
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { s ->
                    val input = s.getInputStream().bufferedReader()
                    val path = (input.readLine() ?: return@use).split(" ")[1]
                    var length = 0
                    while (true) {
                        val h = input.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.startsWith("Content-Length:", true)) length = h.substringAfter(":").trim().toInt()
                    }
                    val text = String(CharArray(length) { input.read().toChar() })
                    asked += path
                    val status = when {
                        "verifyauth" in path -> 200
                        !knowsSecret -> 401
                        path in refused -> 500
                        else -> 200
                    }
                    if (status == 200 && length > 0) JSONArray(text).let { a ->
                        for (i in 0 until a.length()) a.getJSONObject(i).let {
                            taken += path to it.optString("pumpId", it.optString("identifier"))
                            if (it.has("sgv")) glucose += it.getInt("sgv")
                        }
                    }
                    val body = """{"status":200,"message":{"canRead":$knowsSecret,"message":"${if (knowsSecret) "OK" else "UNAUTHORIZED"}"}}"""
                    s.getOutputStream().write("HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                    s.getOutputStream().flush()
                }
            } catch (_: Exception) {
            }
        }
    }

    @After
    fun closeSite() {
        server.close()
        history.close()
        positions.close()
    }

    private fun config() = NightscoutSyncConfig(
        enabled = true, nightscoutUrl = "http://127.0.0.1:${server.localPort}", apiSecret = "made-up-secret-123", enabledProcessors = kinds,
    )

    private fun pumpSeconds(minutesAgo: Long) =
        Dates.fromInstantToJan12008EpochSeconds(LocalDateTime.now().minusMinutes(minutesAgo).toInstant(ZoneOffset.UTC))

    private fun bolus(seq: Long, minutesAgo: Long) = BolusDeliveryHistoryLog(
        pumpSeconds(minutesAgo), seq, seq.toInt(), 0, setOf(), BolusDeliveryHistoryLog.BolusSource.BLUETOOTH_REMOTE_BOLUS, 0, 3000, 0, 0, 0, 3000,
    )

    private fun reading(seq: Long, minutesAgo: Long) = pumpSeconds(minutesAgo).let { DexcomG6CGMHistoryLog(it, seq, 0, 1, -2, 6, -89, 112, it, 481, 0) }
    private fun carbs(seq: Long, minutesAgo: Long) = CarbEnteredHistoryLog(pumpSeconds(minutesAgo), seq, 45f)

    private fun pumpHas(vararg logs: com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog, pump: Int = thisPump) =
        runBlocking { logs.forEach { HistoryLogRepo(history.historyLogDao()).insert(it, pump) } }

    private fun upload(pump: Int = thisPump, historyReadTo: Long = Long.MAX_VALUE): SyncResult = runBlocking {
        NightscoutSyncCoordinator(
            HistoryLogRepo(history.historyLogDao()), NightscoutClient(config().nightscoutUrl, config().apiSecret),
            positions.nightscoutSyncStateDao(), positions.nightscoutProcessorStateDao(), config(), pump, historyReadTo,
        ).syncAll()
    }

    private fun sendNow(pump: Int): NightscoutSyncStatus {
        val prefs = context.getSharedPreferences("controlx2", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        NightscoutSyncConfig.save(prefs, config())
        NightscoutSyncWorker(context, prefs, pump).syncNow()
        repeat(100) {
            val s = NightscoutSyncStatusStore.load(prefs)
            if (s != NightscoutSyncStatus()) return s
            Thread.sleep(100)
        }
        error("no answer: $asked")
    }

    private fun shown(status: NightscoutSyncStatus) = nightscoutState(config(), status, Instant.now())

    // --- What the page says -------------------------------------------------------------------------------------------------------

    @Test
    fun `a wrong secret is not shown as sent`() {
        knowsSecret = false
        runBlocking { HistoryLogRepo(HistoryLogDatabase.getDatabase(context).historyLogDao()).insert(bolus(1, 10), 801) }
        val state = shown(sendNow(801))
        assertEquals("The last attempt failed", state.title)
        assertEquals(CxTone.DANGER, state.tone)
        assertTrue(state.detail, state.detail!!.startsWith("The site refused the API secret."))
        assertFalse(state.detail, "401" in state.detail!!)
        assertTrue("$asked", "/api/v1/treatments" in asked)
    }

    @Test
    fun `a wrong secret is told also when there is nothing to send`() {
        knowsSecret = false
        assertTrue(shown(sendNow(802)).detail!!.startsWith("The site refused the API secret."))
    }

    @Test
    fun `nothing to send is not shown as sent`() {
        val status = sendNow(803)
        assertEquals(null, status.lastSuccessfulSyncMillis)
        assertEquals("Nothing sent yet", shown(status).title)
    }

    // --- What is sent again -------------------------------------------------------------------------------------------------------

    @Test
    fun `what was refused is sent later, and what was taken is not sent again`() {
        pumpHas(reading(11, 20), bolus(12, 15), reading(13, 10))
        refused = setOf("/api/v1/treatments")
        assertTrue(upload() is SyncResult.Failed)
        assertTrue("a second refusal", upload() is SyncResult.Failed)
        assertEquals(listOf("11", "13"), taken.map { it.second })

        pumpHas(bolus(14, 5), reading(15, 4))
        refused = emptySet()
        assertTrue(upload() is SyncResult.Success)
        assertEquals(listOf("11", "13", "15", "12", "14"), taken.map { it.second })
        assertTrue(upload() is SyncResult.NoData)
        assertEquals(5, taken.size)
    }

    @Test
    fun `history refused for a wrong secret is all sent once the secret is right`() {
        pumpHas(reading(11, 20), bolus(12, 15))
        knowsSecret = false
        repeat(2) { assertTrue(upload() is SyncResult.Failed) }
        knowsSecret = true
        assertTrue(upload() is SyncResult.Success)
        assertEquals(listOf("11", "12"), taken.map { it.second })
    }

    @Test
    fun `a single new record does not wait for the next one`() {
        pumpHas(bolus(12, 15))
        assertTrue(upload() is SyncResult.Success)
        pumpHas(bolus(13, 5))
        assertTrue(upload() is SyncResult.Success)
        assertEquals(listOf("12", "13"), taken.map { it.second })
    }

    @Test
    fun `a kind that is switched on later starts from there`() {
        pumpHas(carbs(11, 30), bolus(12, 20))
        upload()
        pumpHas(carbs(13, 15), bolus(14, 10))
        upload()
        kinds = kinds + ProcessorType.CARB
        pumpHas(carbs(15, 5))
        upload()
        assertEquals(listOf("12", "14", "15"), taken.map { it.second })
    }

    /** Before, a failure without a position of its own took the common one the next time, which had moved on. */
    @Test
    fun `positions from before are taken over`() {
        runBlocking { positions.nightscoutSyncStateDao().upsert(NightscoutSyncState(lastProcessedSeqId = 12)) }
        pumpHas(bolus(11, 40), bolus(12, 30), bolus(13, 20))
        refused = setOf("/api/v1/treatments")
        upload()
        refused = emptySet()
        upload()
        assertEquals(listOf("13"), taken.map { it.second })
    }

    @Test
    fun `another pump with lower numbers is not taken for old news`() {
        pumpHas(bolus(900_001, 60))
        upload()
        pumpHas(bolus(40, 60 * 24 * 9), bolus(41, 30), bolus(42, 20), pump = thisPump + 1)
        assertTrue(upload(pump = thisPump + 1) is SyncResult.Success)
        assertEquals("the look-back holds for it too", listOf("900001", "41", "42"), taken.map { it.second })
        pumpHas(bolus(43, 10), pump = thisPump + 1)
        upload(pump = thisPump + 1)
        assertEquals("43", taken.last().second)
    }

    @Test
    fun `nothing recent does not mean everything`() {
        pumpHas(bolus(40, 60 * 24 * 9), bolus(41, 60 * 24 * 8))
        assertTrue(upload() is SyncResult.NoData)
        pumpHas(bolus(42, 5))
        upload()
        assertEquals(listOf("42"), taken.map { it.second })
    }

    // --- While the history is still being read, newest first ----------------------------------------------------------------

    @Test
    fun `records that arrive late are not passed over`() {
        pumpHas(bolus(11, 300))
        upload(historyReadTo = 11)
        // Back at the pump after hours. The newest records are here, the ones before them still on their way.
        pumpHas(bolus(15, 20), bolus(16, 10))
        upload(historyReadTo = 11)
        assertEquals("what is here does not wait", listOf("11", "15", "16"), taken.map { it.second })
        pumpHas(bolus(12, 200), bolus(13, 100), bolus(14, 50))
        upload(historyReadTo = 16)
        assertEquals("sent twice changes nothing on the site, not sent does", listOf("12", "13", "14", "15", "16"), taken.drop(3).map { it.second })
        assertTrue(upload(historyReadTo = 16) is SyncResult.NoData)
    }

    @Test
    fun `a gap the pump cannot fill holds nothing up`() {
        pumpHas(bolus(11, 60), bolus(15, 20))
        upload(historyReadTo = 15)
        assertTrue(upload(historyReadTo = 15) is SyncResult.NoData)
        assertEquals(listOf("11", "15"), taken.map { it.second })
    }

    @Test
    fun `the first upload goes back as far as it should although the history is only half read`() {
        pumpHas(bolus(20, 30), bolus(21, 10))
        upload(historyReadTo = -1)
        pumpHas(bolus(18, 60 * 24 * 9), bolus(19, 600))
        upload(historyReadTo = 21)
        assertEquals("19 is from the last day, 18 is not", setOf("19", "20", "21"), taken.map { it.second }.toSet())
        assertTrue("and that was that", upload(historyReadTo = 21) is SyncResult.NoData)
    }

    // --- Low and high ---------------------------------------------------------------------------------------------------------

    @Test
    fun `the lowest and the highest readings are not left out`() {
        fun special(seq: Long, minutesAgo: Long, status: Int) = pumpSeconds(minutesAgo).let { DexcomG6CGMHistoryLog(it, seq, status, 1, -2, 6, -89, 0, it, 481, 0) }
        pumpHas(reading(11, 30), special(12, 25, 2), special(13, 20, 1), special(14, 15, 6), special(15, 10, 0))
        upload()
        assertEquals("LOW, HIGH, and nothing where the pump had nothing to show", listOf(112, 39, 401), glucose.toList())
    }

    // --- The profile --------------------------------------------------------------------------------------------------------------

    @Test
    fun `the same profile is not sent again each time it is read`() {
        val prefs = context.getSharedPreferences("controlx2", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        NightscoutSyncConfig.save(prefs, config())
        val worker = NightscoutSyncWorker(context, prefs, 804, profileSettlesMs = 50)
        fun sent(vararg read: IDPManager): Int {
            read.forEach(worker::uploadProfile)
            Thread.sleep(1_500)
            return asked.count { it == "/api/v1/profile" }
        }

        knowsSecret = false
        assertEquals("refused", 1, sent(FakeProfilePump().manager()))
        knowsSecret = true
        assertEquals("and so not sent yet. Every answer of one reading counts as one", 2, sent(*Array(5) { FakeProfilePump().manager() }))
        assertEquals("read again after five minutes", 2, sent(FakeProfilePump().manager()))
        val changed = FakeProfilePump.weekday.copy(segments = FakeProfilePump.weekday.segments.map { it.copy(basal = it.basal + 50) })
        assertEquals("a changed one goes out", 3, sent(FakeProfilePump(changed).manager()))
        assertEquals("and changed back", 4, sent(FakeProfilePump().manager()))
    }

    private companion object {
        private var pumps = 700
    }
}
