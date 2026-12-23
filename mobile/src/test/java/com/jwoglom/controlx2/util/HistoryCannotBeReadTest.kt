package com.jwoglom.controlx2.util

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogDao
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.HistoryLoss
import com.jwoglom.controlx2.db.historylog.HistoryLossNews
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.Dashboard
import com.jwoglom.controlx2.presentation.screens.sections.components.home.HistoryLossBanner
import com.jwoglom.controlx2.presentation.screens.sections.components.home.historyLossNotice
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BGHistoryLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The history is a comfort. Without it the app still has a bolus page and a Stop button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryCannotBeReadTest {
    @get:Rule
    val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** A database on a full disk. */
    private class FullDao(private val real: HistoryLogDummyDao = HistoryLogDummyDao(mutableListOf())) : HistoryLogDao by real {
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

    @Test
    fun `the home page stays`() {
        setUpPreviewState(dataStore)
        val dao = FullDao()
        val history = HistoryLogViewModel(HistoryLogRepo(dao), 123)
        rule.setContent { CxPreview { CompositionLocalProvider(LocalDataStore provides dataStore) { Dashboard(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, historyLogViewModel = history) } } }
        rule.waitForIdle()
        assertTrue("it was asked, and refused", dao.refused > 0)
        assertTrue(rule.onAllNodesWithText("3h").fetchSemanticsNodes().isNotEmpty())
    }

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

    @Test
    fun `a history that starts again is told once`() {
        val news = HistoryLossNews.of(context)
        context.getSharedPreferences("history_loss", Context.MODE_PRIVATE).edit().clear().commit()
        news.wasRead()
        rule.setContent { CxPreview { HistoryLossBanner() } }
        assertEquals(0, rule.onAllNodesWithText("The history starts again").fetchSemanticsNodes().size)
        // It is met while the page is open already.
        rule.runOnIdle { HistoryLossNews::class.java.declaredMethods.first { it.name.startsWith("tell") }.invoke(news, HistoryLoss.DAMAGED) }
        rule.onNodeWithText("The history starts again").assertIsDisplayed()
        rule.onNodeWithText("OK").performClick()
        assertEquals(0, rule.onAllNodesWithText("The history starts again").fetchSemanticsNodes().size)
        assertEquals(null, news.unread.value)
    }

    @Test
    fun `what is read again is only promised when it is`() {
        for (loss in HistoryLoss.entries) {
            assertTrue("from the pump again" in historyLossNotice(loss, isRead = true).text)
            assertTrue("from the pump again" !in historyLossNotice(loss, isRead = false).text)
        }
    }
}
