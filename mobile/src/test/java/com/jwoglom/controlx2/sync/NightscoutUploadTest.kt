package com.jwoglom.controlx2.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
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

    private fun bolus(seq: Long, minutesAgo: Long) = BolusDeliveryHistoryLog(
        pumpSeconds(minutesAgo), seq, seq.toInt(), 0, setOf(), BolusDeliveryHistoryLog.BolusSource.BLUETOOTH_REMOTE_BOLUS, 0, 3000, 0, 0, 0, 3000,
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
