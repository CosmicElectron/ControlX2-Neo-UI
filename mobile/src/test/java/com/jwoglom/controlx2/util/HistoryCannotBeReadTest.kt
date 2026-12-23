package com.jwoglom.controlx2.util

import android.database.sqlite.SQLiteFullException
import com.jwoglom.controlx2.db.historylog.HistoryLogDao
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BGHistoryLog
import java.time.Instant
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A database on a full disk. */
internal class FullDao(private val real: HistoryLogDummyDao = HistoryLogDummyDao(mutableListOf())) : HistoryLogDao by real {
    @Volatile var isFull = true
    @Volatile var refused = 0
    private fun <T> asked(of: () -> Flow<T>): Flow<T> = flow { check(); emit(of().first()) }
    private fun check() { if (isFull) refused++; if (isFull) throw SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)") }

    override fun getAllIds(pumpSid: Int, min: Long, max: Long): List<Long> = check().let { real.getAllIds(pumpSid, min, max) }
    override fun getCount(pumpSid: Int) = asked { real.getCount(pumpSid) }
    override fun getCount(pumpSid: Int, min: Long, max: Long) = asked { real.getCount(pumpSid, min, max) }
    override fun getCountAboveSeqId(pumpSid: Int, minSeqId: Long) = asked { real.getCountAboveSeqId(pumpSid, minSeqId) }
    override fun getLatest(pumpSid: Int) = asked { real.getLatest(pumpSid) }
    override fun getOldest(pumpSid: Int) = asked { real.getOldest(pumpSid) }
    override fun getAll(pumpSid: Int) = asked { real.getAll(pumpSid) }
    override fun getLatestForType(pumpSid: Int, typeId: Int) = asked { real.getLatestForType(pumpSid, typeId) }
    override fun getLatestItemsForType(pumpSid: Int, typeId: Int, maxItems: Int) = asked { real.getLatestItemsForType(pumpSid, typeId, maxItems) }
    override fun getLatestItemsForTypes(pumpSid: Int, typeIds: List<Int>, maxItems: Int) = asked { real.getLatestItemsForTypes(pumpSid, typeIds, maxItems) }
    override fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long) = asked { real.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec) }
    override suspend fun getHolesSince(pumpSid: Int, minSeqId: Long) = check().let { real.getHolesSince(pumpSid, minSeqId) }
    override suspend fun insert(historyLogItem: HistoryLogItem): Long = check().let { real.insert(historyLogItem) }
}

/** The history is a comfort. A full disk stops the reading of it, and nothing else. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryCannotBeReadTest {
    @Test
    fun `reading from the pump goes on when there is room again`() = runBlocking {
        val dao = FullDao()
        val failed = mutableListOf<Throwable>()
        val scope = CoroutineScope(Dispatchers.Default + Job() + CoroutineExceptionHandler { _, e -> failed += e })
        lateinit var fetcher: HistoryLogFetcher
        fetcher = HistoryLogFetcher(
            HistoryLogRepo(dao), 123,
            commandSender = { last, count -> for (seq in last downTo last - count + 1) fetcher.onStreamResponse(BGHistoryLog(seq * 300, seq, 100, 0, 0, 0f, 0, 0, 0, 0, 0)) },
            requestDelayMs = 1, pollIntervalMs = 1, fetchGroupTimeoutMs = 50,
        )
        suspend fun status() {
            fetcher.onStatusResponse(HistoryLogStatusResponse(5, 1, 5), scope)
            scope.coroutineContext[Job]!!.children.forEach { it.join() }
        }
        fetcher.onPumpTime(PumpTime(Instant.now(), Instant.now()))
        status()
        assertEquals(emptyList<Throwable>(), failed)
        dao.isFull = false
        status()
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), dao.getAllIds(123, 0, 100))
    }
}
