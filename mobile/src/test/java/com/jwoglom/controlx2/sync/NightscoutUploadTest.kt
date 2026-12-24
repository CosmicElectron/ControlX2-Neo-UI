package com.jwoglom.controlx2.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.MadeUpMorning
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.nightscout.NightscoutProcessorState
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncState
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDatabase
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.nightscoutState
import com.jwoglom.controlx2.shared.util.PumpTime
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
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import java.util.TimeZone
import kotlin.concurrent.thread

/** The upload to Nightscout against a site that answers as Nightscout does, also when it refuses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightscoutUploadTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** What was sent and taken: path and record number, in order. */
    private val taken = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    /** Which times each record was given. */
    private val times = Collections.synchronizedMap(mutableMapOf<String, MutableSet<Instant>>())
    private val glucose = Collections.synchronizedList(mutableListOf<Int>())
    private val received = Collections.synchronizedList(mutableListOf<JSONObject>())
    private val entries = Collections.synchronizedList(mutableListOf<JSONObject>())
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var refused: Set<String> = emptySet()
    @Volatile private var knowsSecret = true
    @Volatile private var answerIsLost = false
    private lateinit var server: ServerSocket
    private lateinit var history: HistoryLogDatabase
    private lateinit var positions: NightscoutSyncStateDatabase

    /** One of its own for each test: what a record says is remembered for the whole process by pump and number. */
    private val thisPump = pumps.also { pumps += 2 }
    /** Set by a test that is about the clock. In the others it is right, and the pump has just said so, as it does every five minutes. */
    private var clockIsTold = false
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
                            val number = it.optString("pumpId", it.optString("identifier"))
                            taken += path to number
                            times.getOrPut(number) { mutableSetOf() } += Instant.parse(it.optString("created_at", it.optString("dateString")))
                            if (it.has("sgv")) glucose += it.getInt("sgv")
                            if ("treatments" in path) received += it else if (it.has("sgv")) entries += it
                        }
                    }
                    if (answerIsLost && "treatments" in path) return@use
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

    private fun bolus(seq: Long, minutesAgo: Long, id: Int = seq.toInt(), given: Int = 3000) = BolusDeliveryHistoryLog(
        pumpSeconds(minutesAgo), seq, id, 0, setOf(), BolusDeliveryHistoryLog.BolusSource.BLUETOOTH_REMOTE_BOLUS, 0, 3000, 0, 0, 0, given,
    )

    private fun reading(seq: Long, minutesAgo: Long) = pumpSeconds(minutesAgo).let { DexcomG6CGMHistoryLog(it, seq, 0, 1, -2, 6, -89, 112, it, 481, 0) }
    private fun clockSet(seq: Long, minutesAgo: Long, movedBy: Long): TimeChangedHistoryLog {
        val after = pumpSeconds(minutesAgo)
        fun ofDay(seconds: Long) = Math.floorMod(seconds, 86_400L) * 1000
        // Written as the pump does: the milliseconds of the day before and after. A set across midnight comes with a change of the date.
        return TimeChangedHistoryLog(after, seq, ofDay(after) - movedBy * 60_000, ofDay(after), 0)
    }

    private fun carbs(seq: Long, minutesAgo: Long) = CarbEnteredHistoryLog(pumpSeconds(minutesAgo), seq, 45f)

    private fun pumpHas(vararg logs: com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog, pump: Int = thisPump) =
        runBlocking { logs.forEach { HistoryLogRepo(history.historyLogDao()).insert(it, pump) } }

    private fun upload(pump: Int = thisPump, historyReadTo: Long = Long.MAX_VALUE): SyncResult = runBlocking {
        if (!clockIsTold) clockShows(0, pump = pump).also { clockIsTold = false }
        NightscoutSyncCoordinator(
            HistoryLogRepo(history.historyLogDao()), NightscoutClient(config().nightscoutUrl, config().apiSecret),
            positions.nightscoutSyncStateDao(), positions.nightscoutProcessorStateDao(), positions.nightscoutSentDao(), config(), pump, historyReadTo,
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
        clockShows(0, pump = 801, into = HistoryLogDatabase.getDatabase(context))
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
        pumpHas(carbs(15, 5), request(16, 5, 45), bolus(17, 4, id = 16))
        upload()
        assertEquals(listOf("12", "14", "17", "15"), taken.map { it.second })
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
        assertEquals("each once", listOf("12", "13", "14"), taken.drop(3).map { it.second })
        assertTrue(upload(historyReadTo = 16) is SyncResult.NoData)
    }

    /** The pump was silent when they were asked for, so they count as not to be had, and the next connection brings them. */
    @Test
    fun `records that the pump gives in the end are sent`() {
        pumpHas(bolus(40, 60), bolus(49, 10))
        upload(historyReadTo = 49)
        pumpHas(bolus(41, 50), bolus(45, 30))
        upload(historyReadTo = 49)
        assertEquals(listOf("40", "49", "41", "45"), taken.map { it.second })
    }

    /** The pump is out of reach for the night, or reading its history was switched off in the middle. */
    @Test
    fun `an open gap does not send the same again and again`() {
        pumpHas(bolus(10, 600))
        upload(historyReadTo = 10)
        pumpHas(*(1001L..1100L).map { reading(it, 300 - it / 10) }.toTypedArray())
        assertTrue(upload(historyReadTo = 10) is SyncResult.Success)
        repeat(3) { assertTrue("so the page does not say that something was sent", upload(historyReadTo = 10) is SyncResult.NoData) }
        assertEquals(101, taken.size)
    }

    @Test
    fun `the history of another pump with higher numbers is not passed over`() {
        pumpHas(bolus(500, 60))
        upload(historyReadTo = 500)
        val other = thisPump + 1
        pumpHas(bolus(90_020, 20), bolus(90_021, 10), pump = other)
        upload(pump = other, historyReadTo = -1)
        pumpHas(bolus(90_018, 40), bolus(90_019, 30), pump = other)
        upload(pump = other, historyReadTo = 90_021)
        assertEquals(listOf("500", "90020", "90021", "90018", "90019"), taken.map { it.second })
        // And back to the first one.
        pumpHas(bolus(501, 5))
        upload(historyReadTo = 501)
        assertEquals("501", taken.last().second)
        assertEquals(6, taken.size)
    }

    @Test
    fun `after emptying the database nothing is passed over and nothing is sent twice`() {
        pumpHas(bolus(499, 70), bolus(500, 60))
        upload(historyReadTo = 500)
        runBlocking { history.historyLogDao().deleteAll() }
        pumpHas(bolus(560, 5), bolus(561, 4))
        upload(historyReadTo = -1)
        pumpHas(bolus(499, 70), bolus(500, 60), bolus(501, 50), bolus(530, 30))
        upload(historyReadTo = 561)
        assertEquals(listOf("499", "500", "560", "561", "501", "530"), taken.map { it.second })
    }

    // --- One bolus, one entry ------------------------------------------------------------------------------------------------

    /**
     * What the site has after all of that, as Nightscout keeps it: what comes with the time and the kind of an entry takes its place.
     * Its newest version also wants the same insulin and carbs, and else keeps both (lib/server/treatment-fallback-key.js).
     */
    private fun onSite(newest: Boolean): List<JSONObject> = received.groupBy { t ->
        listOf(t.getString("created_at"), t.getString("eventType")) + if (newest) listOf(t.optDouble("insulin", 0.0), t.optDouble("carbs", 0.0)) else emptyList()
    }.values.map { it.last() }

    /** Both versions of a site have these entries: the insulin given at once, and what it adds as basal (units an hour for some minutes). */
    private fun assertBoluses(vararg nowAndLater: Pair<Double, Double>) {
        for (newest in listOf(false, true)) {
            val entries = onSite(newest).map { t ->
                fun number(name: String) = t.optDouble(name, 0.0)
                Math.round(number("insulin") * 1000) / 1000.0 to Math.round(number("relative") * number("duration") / 60 * 1000) / 1000.0
            }
            assertEquals(nowAndLater.toList(), entries)
        }
    }

    private fun delivery(seq: Long, minutesAgo: Long, isEnd: Boolean, given: Int, now: Int = 1500, later: Int = 500, minutes: Int = 120, id: Int = 248) = BolusDeliveryHistoryLog(
        pumpSeconds(minutesAgo), seq, id, if (isEnd) 0 else 1, setOf(), BolusDeliveryHistoryLog.BolusSource.GUI, id and 255, now, later, 0, minutes, given,
    )

    private fun minutesAgo(t: JSONObject) = Duration.between(Instant.parse(t.getString("created_at")), Instant.now()).seconds / 60.0

    @Test
    fun `the start of a normal bolus is no entry of its own`() {
        pumpHas(delivery(11, 20, isEnd = false, given = 0, now = 3000, later = 0, minutes = 0))
        upload()
        assertEquals("nothing given yet", 0, received.size)
        pumpHas(delivery(12, 18, isEnd = true, given = 3000, now = 3000, later = 0, minutes = 0))
        upload()
        assertBoluses(3.0 to 0.0)
        assertEquals("Bolus", received.single().getString("eventType"))
        assertEquals("the time it had before, so that an entry from an older version is replaced", 18.0, minutesAgo(received.single()), 1.0)
    }

    @Test
    fun `a bolus that was cut short keeps what it gave`() {
        pumpHas(delivery(11, 20, isEnd = false, given = 0, now = 760, later = 0, minutes = 0, id = 1), delivery(12, 19, isEnd = true, given = 364, now = 760, later = 0, minutes = 0, id = 1))
        pumpHas(delivery(13, 15, isEnd = false, given = 0, now = 760, later = 0, minutes = 0, id = 2), delivery(14, 14, isEnd = true, given = 0, now = 760, later = 0, minutes = 0, id = 2))
        upload()
        assertBoluses(0.364 to 0.0)
    }

    /** The pump writes every five minutes how much it has given of it. */
    @Test
    fun `an extended bolus is one entry while it runs and after it`() {
        pumpHas(delivery(11, 122, isEnd = false, given = 0))
        upload()
        assertBoluses()
        pumpHas(delivery(12, 121, isEnd = false, given = 900))
        upload()
        assertEquals("its first part is not complete, and a site could not replace it", 0, received.size)
        pumpHas(delivery(13, 117, isEnd = false, given = 1520))
        upload()
        assertBoluses(1.5 to 0.02)
        pumpHas(delivery(14, 60, isEnd = false, given = 1750))
        upload()
        assertBoluses(1.5 to 0.25)
        pumpHas(delivery(15, 1, isEnd = true, given = 2000))
        upload()
        assertBoluses(1.5 to 0.5)
        val entry = received.last()
        assertEquals("Combo Bolus", entry.getString("eventType"))
        assertEquals(listOf(2.0, 75.0, 25.0, 120.0, 0.25), listOf("enteredinsulin", "splitNow", "splitExt", "duration", "relative").map(entry::getDouble))
        assertEquals("when it began", 122.0, minutesAgo(entry), 1.0)
        upload()
        assertEquals("nothing is sent again", 3, received.size)
    }

    @Test
    fun `an extended bolus that was stopped keeps what it gave`() {
        pumpHas(delivery(11, 30, isEnd = false, given = 0), delivery(12, 25, isEnd = false, given = 1510), delivery(13, 21, isEnd = true, given = 1530))
        upload()
        assertBoluses(1.5 to 0.03)
        // Stopped in its first part.
        pumpHas(delivery(14, 15, isEnd = false, given = 0, id = 249))
        upload()
        pumpHas(delivery(15, 14, isEnd = true, given = 400, id = 249))
        upload()
        assertBoluses(1.5 to 0.03, 0.4 to 0.0)
    }

    @Test
    fun `an extended bolus with nothing at once is one entry`() {
        pumpHas(delivery(11, 100, isEnd = false, given = 0, now = 0, later = 2000), delivery(12, 40, isEnd = false, given = 1000, now = 0, later = 2000))
        upload()
        assertBoluses(0.0 to 1.0)
        pumpHas(delivery(13, 2, isEnd = true, given = 1700, now = 0, later = 2000))
        upload()
        assertBoluses(0.0 to 1.7)
    }

    /** Back in reach after hours, and the newest records come first. */
    @Test
    fun `an extended bolus waits for its start`() {
        pumpHas(reading(10, 200))
        upload(historyReadTo = 10)
        pumpHas(delivery(15, 5, isEnd = true, given = 2000))
        upload(historyReadTo = 10)
        assertEquals(0, received.size)
        pumpHas(delivery(12, 126, isEnd = false, given = 0), delivery(13, 121, isEnd = false, given = 1520), reading(14, 60), reading(11, 130))
        upload(historyReadTo = 15)
        assertBoluses(1.5 to 0.5)
        assertEquals(126.0, minutesAgo(received.single()), 1.0)
    }

    @Test
    fun `an extended bolus without its start is sent when it has ended`() {
        pumpHas(reading(10, 200), delivery(14, 61, isEnd = false, given = 1750))
        upload(historyReadTo = 14)
        assertEquals("when it began is not known", 0, received.size)
        pumpHas(delivery(15, 5, isEnd = true, given = 1900))
        upload(historyReadTo = 15)
        assertBoluses(1.5 to 0.4)
        assertEquals("it gave 0.4 of 0.5 in two hours", 5.0 + 96, minutesAgo(received.single()), 1.0)
        pumpHas(delivery(12, 126, isEnd = false, given = 0))
        upload(historyReadTo = 15)
        assertEquals("a late record says nothing new", 1, received.size)
    }

    // --- Carbs ---------------------------------------------------------------------------------------------------------------

    private fun entered(seq: Long, minutesAgo: Long, grams: Int) = CarbEnteredHistoryLog(pumpSeconds(minutesAgo), seq, grams.toFloat())
    private fun request(seq: Long, minutesAgo: Long, grams: Int) = BolusRequestedMsg1HistoryLog(pumpSeconds(minutesAgo), seq, seq.toInt(), 1, false, grams, 0, 0f, 10_000)
    private fun carbsOnSite() = received.map { it.getInt("carbs") }

    @Test
    fun `carbs that were corrected on the pump are sent once`() {
        kinds = setOf(ProcessorType.CARB)
        pumpHas(entered(11, 30, 45))
        upload()
        assertEquals("it can still be corrected", 0, received.size)
        pumpHas(entered(12, 29, 15))
        upload()
        pumpHas(request(13, 29, 15))
        upload()
        assertEquals("the bolus has given nothing yet", 0, received.size)
        pumpHas(bolus(14, 28, id = 13))
        upload()
        assertEquals(listOf(15), carbsOnSite())
        pumpHas(entered(15, 5, 30), request(16, 5, 30), bolus(17, 4, id = 16))
        upload()
        assertEquals("another meal is another entry", listOf(15, 30), carbsOnSite())
        assertTrue(upload() is SyncResult.NoData)
    }

    @Test
    fun `carbs without a bolus are never sent`() {
        kinds = setOf(ProcessorType.CARB)
        pumpHas(entered(11, 90, 57), reading(12, 80), reading(13, 50))
        upload()
        assertEquals(0, received.size)
        assertTrue("and are not asked about again", upload() is SyncResult.NoData)
        pumpHas(entered(14, 4, 40), request(15, 4, 40), bolus(16, 3, id = 15))
        upload()
        assertEquals(listOf(40), carbsOnSite())
    }

    /** The app names the carbs just before it asks for the bolus. */
    @Test
    fun `carbs of a bolus that was cancelled are never sent, and those of one that was cut short are`() {
        kinds = setOf(ProcessorType.CARB)
        pumpHas(entered(11, 50, 57), request(12, 50, 57), delivery(13, 50, isEnd = false, given = 0, id = 12))
        upload()
        pumpHas(delivery(14, 49, isEnd = true, given = 0, id = 12))
        upload()
        assertEquals(0, received.size)
        pumpHas(entered(15, 40, 48), request(16, 40, 48), bolus(17, 39, id = 16, given = 50))
        upload()
        assertEquals(listOf(48), carbsOnSite())
        assertTrue(upload() is SyncResult.NoData)
    }

    @Test
    fun `carbs wait for records that are still on their way`() {
        kinds = setOf(ProcessorType.CARB)
        pumpHas(entered(11, 60, 45))
        upload(historyReadTo = 11)
        pumpHas(reading(20, 5))
        upload(historyReadTo = 11)
        assertEquals("the correction may be among them", 0, received.size)
        pumpHas(entered(12, 59, 15), request(13, 59, 15), bolus(14, 58, id = 13), *(15L..19L).map { reading(it, 30) }.toTypedArray())
        upload(historyReadTo = 20)
        assertEquals(listOf(15), carbsOnSite())
    }

    /** They were sent as carbs by a version that took them for carbs, or have never been sent as what they are. Nothing follows from that. */
    @Test
    fun `records that got their right kind are not sent again`() {
        kinds = ProcessorType.all()
        pumpHas(reading(11, 60), bolus(12, 55), entered(13, 50, 20), reading(14, 2))
        upload()
        val before = taken.size
        history.openHelper.writableDatabase.execSQL("UPDATE pumpdata_historylog SET typeId = 48 WHERE seqId = 11")
        history.openHelper.writableDatabase.execSQL("UPDATE pumpdata_historylog SET typeId = 280 WHERE seqId = 13")
        assertTrue(upload() is SyncResult.NoData)
        assertEquals(before, taken.size)
    }

    // --- An update of the app -------------------------------------------------------------------------------------------------

    private fun positionsWere(common: Long, lastSuccess: LocalDateTime, vararg of: Pair<ProcessorType, Long>) = runBlocking {
        positions.nightscoutSyncStateDao().upsert(NightscoutSyncState(lastProcessedSeqId = common, lastSyncTime = lastSuccess))
        of.forEach { (type, seqId) -> positions.nightscoutProcessorStateDao().upsert(NightscoutProcessorState(type.name, seqId, lastSuccess)) }
    }

    @Test
    fun `each kind goes on from its own old position`() {
        pumpHas(bolus(11, 40), reading(12, 30), bolus(13, 20), reading(14, 10))
        positionsWere(13, LocalDateTime.now().minusMinutes(1), ProcessorType.CGM_READING to 13, ProcessorType.BOLUS to 11)
        upload()
        assertEquals(listOf("14", "13"), taken.map { it.second })
        assertTrue(upload() is SyncResult.NoData)
    }

    /** The version before waited in front of a gap with its position, and had sent what came after it. */
    @Test
    fun `what the version before sent behind a gap does not come again`() {
        fun wasRead(seq: Long, minutesAgo: Long, readMinutesAgo: Long) = runBlocking {
            history.historyLogDao().insert(HistoryLogItem(bolus(seq, minutesAgo), LocalDateTime.now().minusMinutes(readMinutesAgo)).let {
                HistoryLogItem(it.seqId, thisPump, it.typeId, it.cargo, it.pumpTimeSec, it.pumpTimeLocal(), it.addedTime)
            })
        }
        wasRead(10, 600, 500)
        wasRead(50, 30, 20)
        wasRead(51, 25, 20)
        positionsWere(10, LocalDateTime.now().minusMinutes(15), ProcessorType.BOLUS to 10)
        wasRead(49, 35, 2)
        wasRead(52, 5, 2)
        upload(historyReadTo = 10)
        assertEquals(listOf("49", "52"), taken.map { it.second })
    }

    @Test
    fun `old positions are not taken for those of another pump`() {
        pumpHas(bolus(500, 60))
        positionsWere(500, LocalDateTime.now().minusMinutes(1), ProcessorType.BOLUS to 500)
        val other = thisPump + 1
        pumpHas(bolus(90_019, 60 * 40), bolus(90_020, 20), pump = other)
        upload(pump = other)
        assertEquals("with the look-back, as every new pump", listOf("90020"), taken.map { it.second })
        pumpHas(bolus(501, 5))
        upload()
        assertEquals("they stay with the pump they are of", listOf("90020", "501"), taken.map { it.second })
    }

    // --- When it happened -----------------------------------------------------------------------------------------------------

    /** The pump says its time, [ahead] minutes ahead of the phone's. */
    private fun clockShows(ahead: Long, minutesAgo: Long = 0, pump: Int = thisPump, into: HistoryLogDatabase = history) = runBlocking {
        if (pump == thisPump) clockIsTold = true
        val at = Instant.now().minus(Duration.ofMinutes(minutesAgo))
        val shown = LocalDateTime.ofInstant(at, ZoneId.systemDefault()).plusMinutes(ahead).toInstant(ZoneOffset.UTC)
        HistoryLogRepo(into.historyLogDao()).clockShows(pump, PumpTime(shown, at))
    }

    private fun assertSentAs(minutesAgo: Map<Long, Long>) {
        for ((seq, ago) in minutesAgo) {
            val time = times.getValue("$seq").single()
            assertEquals("$seq", ago.toDouble(), Duration.between(time, Instant.now()).seconds / 60.0, 1.0)
        }
        assertEquals("each once", minutesAgo.keys.map { "$it" }.sorted(), taken.map { it.second }.sorted())
    }

    /** Singapore to Sydney: the phone takes the new time by itself, the pump's clock is still that of Singapore. */
    @Test
    fun `after a flight everything keeps the time it happened`() {
        clockShows(ahead = -180, minutesAgo = 1)
        pumpHas(reading(11, 180 + 2), bolus(12, 180 + 1))
        upload(historyReadTo = 12)
        assertSentAs(mapOf(11L to 2, 12L to 1))
    }

    /** Nightscout tells a repeated treatment by its time alone, and the same bolus with another time counts twice there. */
    @Test
    fun `a repeated bolus has the time it had before, although the phone is in another zone now`() {
        val home = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
            clockShows(ahead = 0, minutesAgo = 35)
            pumpHas(bolus(50, 30))
            answerIsLost = true
            assertTrue(upload() is SyncResult.Failed)
            answerIsLost = false
            TimeZone.setDefault(TimeZone.getTimeZone("Australia/Sydney"))
            assertTrue(upload() is SyncResult.Success)
        } finally {
            TimeZone.setDefault(home)
        }
        assertTrue("sent more than once", taken.size > 1)
        assertEquals("one bolus on the site", 1, times.getValue("50").size)
    }

    /** Three hours behind, then somebody puts it right. What was not sent before that keeps its place too. */
    @Test
    fun `setting the pump's clock moves nothing on the site`() {
        clockShows(ahead = -180, minutesAgo = 60)
        pumpHas(bolus(11, 180 + 90), bolus(12, 180 + 50))
        clockShows(ahead = -180, minutesAgo = 45)
        upload(historyReadTo = 12)
        clockShows(ahead = 0, minutesAgo = 20)
        pumpHas(bolus(16, 10), bolus(17, 5))
        assertTrue("it could have been set once more since", upload(historyReadTo = 12) is SyncResult.NoData)
        clockShows(ahead = 0, minutesAgo = 4)
        upload(historyReadTo = 12)
        assertEquals("sure for what is newer than the change", listOf("11", "12", "16", "17"), taken.map { it.second })
        pumpHas(bolus(13, 180 + 40), clockSet(14, 25, movedBy = 180), bolus(15, 23))
        clockShows(ahead = 0)
        upload(historyReadTo = 17)
        assertSentAs(mapOf(11L to 90, 12L to 50, 13L to 40, 15L to 23, 16L to 10, 17L to 5))
    }

    /** Back in reach after hours, and the clock was put back meanwhile. The newest records come first, the one that tells of the change later. */
    @Test
    fun `a clock that was put back while the pump was out of reach moves nothing on the site`() {
        clockShows(ahead = 180, minutesAgo = 600)
        pumpHas(bolus(11, 620 - 180))
        clockShows(ahead = 180, minutesAgo = 590)
        upload(historyReadTo = 11)
        clockShows(ahead = 0, minutesAgo = 6)
        pumpHas(bolus(18, 240), bolus(19, 30))
        clockShows(ahead = 0, minutesAgo = 1)
        upload(historyReadTo = 11)
        assertEquals("19 looks like one from before the change too", listOf("11"), taken.map { it.second })
        pumpHas(bolus(12, 500 - 180), clockSet(13, 300, movedBy = -180), *(14L..17L).map { bolus(it, 299 - it) }.toTypedArray())
        clockShows(ahead = 0)
        upload(historyReadTo = 19)
        assertSentAs(mapOf(11L to 620L, 12L to 500L, 18L to 240L, 19L to 30L) + (14L..17L).associateWith { 299 - it })
    }

    @Test
    fun `nothing goes out before the pump has said its time`() {
        clockIsTold = true
        pumpHas(bolus(11, 180 + 5))
        assertTrue(upload() is SyncResult.NoData)
        clockShows(ahead = -180)
        upload()
        assertSentAs(mapOf(11L to 5))
    }

    @Test
    fun `what was written around a change of the clock waits until the pump has said its time again`() {
        clockShows(ahead = -180, minutesAgo = 30)
        pumpHas(bolus(11, 180 + 20), clockSet(12, 10, movedBy = 180), bolus(13, 8))
        assertTrue(upload(historyReadTo = 13) is SyncResult.NoData)
        clockShows(ahead = 0)
        upload(historyReadTo = 13)
        assertSentAs(mapOf(11L to 20, 13L to 8))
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

    // --- What the sensor sends again -------------------------------------------------------------------------------------------

    private fun ago(entry: JSONObject) = Math.round((Instant.now().toEpochMilli() - entry.getLong("date")) / 60_000.0)

    /** Each reading once, with its own time, and the mark on nothing but what was sent again. */
    private fun assertMorningIsOnSite() {
        assertEquals(MadeUpMorning.measured, entries.map(::ago).sortedDescending())
        entries.forEach { assertEquals("${ago(it)} minutes ago", MadeUpMorning.glucose(ago(it)), it.getInt("sgv")) }
        assertEquals(MadeUpMorning.live, entries.filter { !it.has("backfill") }.map(::ago).sortedDescending())
        assertTrue(entries.filter { it.has("backfill") }.all { it.getBoolean("backfill") })
    }

    @Test
    fun `after a restart of the pump each reading goes out once and with its own time`() {
        val records = MadeUpMorning(Instant.now()).records()
        for (some in records.chunked(7)) {
            pumpHas(*some.toTypedArray())
            upload()
        }
        assertMorningIsOnSite()
        assertTrue(upload() is SyncResult.NoData)
        assertEquals("a live one as always, at the time it was written", records.last().pumpTimeSec, pumpSeconds(0) - (Instant.now().toEpochMilli() - entries.last().getLong("date")) / 1000)
    }

    @Test
    fun `the trend goes by when they were taken`() {
        pumpHas(*MadeUpMorning(Instant.now()).records().toTypedArray())
        upload()
        assertMorningIsOnSite()
        val steepest = entries.mapNotNull { it.optString("direction").ifEmpty { null } }.toSet()
        assertTrue("$steepest", steepest.isNotEmpty() && steepest.all { it in setOf("Flat", "FortyFiveUp", "FortyFiveDown") })
    }

    /** The app was out of reach and reads the newest records first. The first live ones come last. */
    @Test
    fun `a reading that may still come as it was is waited for`() {
        val records = MadeUpMorning(Instant.now()).records()
        upload(historyReadTo = 99)
        for (some in records.chunked(20).reversed()) {
            pumpHas(*some.toTypedArray())
            upload(historyReadTo = 99)
        }
        upload(historyReadTo = records.last().sequenceNum)
        assertMorningIsOnSite()
        assertTrue(upload(historyReadTo = records.last().sequenceNum) is SyncResult.NoData)
    }

    @Test
    fun `also on a day on which the clock was set`() {
        clockShows(ahead = -60, minutesAgo = 300)
        clockShows(ahead = -60, minutesAgo = 90)
        val records = MadeUpMorning(Instant.now(), clockSetAt = 82, movedBy = 60).records()
        clockShows(ahead = 0)
        for (some in records.chunked(30)) {
            pumpHas(*some.toTypedArray())
            clockShows(ahead = 0)
            upload()
        }
        assertMorningIsOnSite()
    }

    /** The clock was set at another moment of that morning: before the restart, between the two lots, and after them. */
    private fun morningWithClock(at: Long, by: Long) {
        val records = MadeUpMorning(Instant.now(), clockSetAt = at, movedBy = by).records()
        clockShows(ahead = -by, minutesAgo = 300)
        clockShows(ahead = -by, minutesAgo = at + 2)
        clockShows(ahead = 0, minutesAgo = at - 1)
        clockShows(ahead = 0)
        for (some in records.chunked(30)) {
            pumpHas(*some.toTypedArray())
            clockShows(ahead = 0)
            upload()
        }
        clockShows(ahead = 0)
        upload()
        assertMorningIsOnSite()
    }

    @Test fun `the clock set forward before the restart`() = morningWithClock(82, 60)
    @Test fun `the clock set back before the restart`() = morningWithClock(82, -60)
    @Test fun `the clock set back three hours in the gap`() = morningWithClock(168, -180)
    @Test fun `the clock set forward between the lots`() = morningWithClock(12, 60)
    @Test fun `the clock set back between the lots`() = morningWithClock(12, -60)
    @Test fun `the clock set forward after the lots`() = morningWithClock(3, 180)
    @Test fun `the clock set back after the lots`() = morningWithClock(3, -60)

    /** An old 45 whose own time the pump did not keep. A site takes the newest `date` for the present reading. */
    @Test
    fun `a reading whose time nobody knows is not sent as one of now`() {
        pumpHas(reading(11, 30), DexcomG6CGMHistoryLog(pumpSeconds(1), 12, 0, 2, 0, 6, -89, 45, 0, 2530, 1))
        upload()
        assertEquals("nothing says when it was, so there is no right time to send it with", listOf(112 to 30L), entries.map { it.getInt("sgv") to ago(it) })
    }

    /** The look-back of a new pump is a day. Hours that were sent again count by when they were. */
    @Test
    fun `what is older than the look-back stays out also when it was sent again`() {
        fun again(seq: Long, taken: Long) = DexcomG6CGMHistoryLog(pumpSeconds(5), seq, 0, 2, 0, 6, -89, 112, pumpSeconds(taken), 2530, 1)
        pumpHas(reading(10, 5), again(11, 60 * 26), again(12, 60 * 20))
        upload()
        assertEquals(listOf("10", "12"), taken.map { it.second }.sorted())
    }

    /** They went out at a wrong time with a version from before. A site knows an entry by its time, so a right one would only be one more. */
    @Test
    fun `what was sent before is left alone`() {
        val records = MadeUpMorning(Instant.now()).records()
        pumpHas(*records.toTypedArray())
        positionsWere(records.last().sequenceNum, LocalDateTime.now().minusMinutes(1), ProcessorType.CGM_READING to records.last().sequenceNum)
        assertTrue(upload() is SyncResult.NoData)
        assertEquals(0, entries.size)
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
