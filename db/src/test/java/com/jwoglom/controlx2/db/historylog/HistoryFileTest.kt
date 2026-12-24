package com.jwoglom.controlx2.db.historylog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

/** A history that can never be opened again is put aside, and one that only cannot be opened now is left alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryFileTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val lost = mutableListOf<HistoryLoss>()
    private val open = mutableListOf<HistoryLogDatabase>()
    private val file: File get() = context.getDatabasePath(NAME)
    private val kept: List<File> get() = File(context.noBackupFilesDir, HistoryFileFactory.KEPT_FOLDER).listFiles().orEmpty().sorted()

    @After
    fun close() {
        open.forEach { it.close() }
        replacedWhileOpen.value = 0
    }

    private fun history(real: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory()): HistoryLogDatabase =
        Room.databaseBuilder(context, HistoryLogDatabase::class.java, NAME).addMigrations(*HistoryMigrations)
            .openHelperFactory(HistoryFileFactory(context, real) { lost += it }).build().also { open += it }

    private fun HistoryLogDatabase.has(vararg seqIds: Long) =
        assertEquals(seqIds.toList(), runBlocking { historyLogDao().getAll(123).first().map { it.seqId } })

    private fun HistoryLogDatabase.gets(vararg seqIds: Long) = runBlocking { seqIds.forEach { HistoryLogRepo(historyLogDao()).insert(CarbEnteredHistoryLog(500, it, 20f), 123) } }

    /** With a history in the file, and nobody using it. */
    private fun written(vararg seqIds: Long) = history().run {
        gets(*seqIds)
        close()
    }

    /** Every page from this one on. */
    private fun damage(from: Int) = RandomAccessFile(file, "rw").use { f ->
        for (at in 4096L * from until f.length() step 4096) {
            f.seek(at)
            f.write(ByteArray(4096) { 0x5A })
        }
    }

    @Test
    fun `a whole one is opened as ever`() {
        written(1, 2)
        history().has(1, 2)
        assertEquals(emptyList<HistoryLoss>(), lost)
    }

    @Test
    fun `a damaged one is kept under another name and a new one is begun`() {
        file.parentFile!!.mkdirs()
        val garbage = ByteArray(8192) { (it * 31).toByte() }
        file.writeBytes(garbage)
        val db = history()
        db.has()
        db.gets(7)
        db.has(7)
        assertEquals("told once", listOf(HistoryLoss.DAMAGED), lost)
        assertArrayEquals(garbage, kept.single { "damaged" in it.name && !it.name.contains("-wal") && !it.name.contains("-shm") }.readBytes())

        db.close()
        history().has(7)
        assertEquals("and the next start knows nothing of it", 1, lost.size)
    }

    /** The first pages are whole, so it opens. The damage is met when the rows are read. */
    @Test
    fun `damage in the middle is met once`() {
        written(*(1L..2000L).toList().toLongArray())
        damage(from = 20)
        val db = history()
        assertThrows(SQLiteException::class.java) { runBlocking { db.historyLogDao().getAll(123).first() } }
        db.has()
        db.gets(3)
        db.has(3)
        assertEquals(listOf(HistoryLoss.DAMAGED), lost)
        assertTrue(kept.isNotEmpty())
    }

    /** The home page and the chart stay open over it. They must show what is read from the pump again, without a restart. */
    @Test
    fun `a page that was open hears of the new records`() {
        written(*(1L..2000L).toList().toLongArray())
        val db = history()
        runBlocking {
            val seen = MutableStateFlow<Long?>(null)
            val page = launch(Dispatchers.IO) { db.historyLogDao().getLatest(123).forPage(null, 50).collect { seen.value = it?.seqId } }
            withTimeout(10_000) { seen.first { it == 2000L } }
            db.gets(2001)
            withTimeout(10_000) { seen.first { it == 2001L } }
            damage(from = 1)
            assertThrows(SQLiteException::class.java) { runBlocking { db.historyLogDao().getAll(123).first() } }
            db.gets(5000)
            withTimeout(10_000) { seen.first { it == 5000L } }
            db.gets(5001)
            withTimeout(10_000) { seen.first { it == 5001L } }
            page.cancelAndJoin()
        }
        assertEquals(listOf(HistoryLoss.DAMAGED), lost)
    }

    @Test
    fun `one of a newer version is kept as it is`() {
        written(1, 2)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }
        val db = history()
        db.has()
        assertEquals(listOf(HistoryLoss.NEWER), lost)
        SQLiteDatabase.openDatabase(kept.single { "newer" in it.name && it.name.last().isDigit() }.path, null, SQLiteDatabase.OPEN_READONLY).use {
            assertEquals(99, it.version)
            it.rawQuery("SELECT COUNT(*) FROM pumpdata_historylog", null).use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
        }
    }

    @Test
    fun `one with other tables than it should have is kept too`() {
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("CREATE TABLE somebody (elses INTEGER)")
            it.version = 4
        }
        history().has()
        assertEquals(listOf(HistoryLoss.NOT_UNDERSTOOD), lost)
    }

    /** A full disk, a file somebody else holds, an error while reading: tomorrow it may open. */
    @Test
    fun `what passes leaves the file alone`() {
        written(1, 2)
        for (error in listOf(SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)"), SQLiteDatabaseLockedException("database is locked (code 5 SQLITE_BUSY)"), SQLiteException("unknown error (code 14)"))) {
            var fails = true
            val db = history { configuration ->
                val real = FrameworkSQLiteOpenHelperFactory().create(configuration)
                object : SupportSQLiteOpenHelper by real {
                    override val writableDatabase get() = if (fails) throw error else real.writableDatabase
                    override val readableDatabase get() = if (fails) throw error else real.readableDatabase
                }
            }
            assertThrows(error::class.java) { runBlocking { db.historyLogDao().getAll(123).first() } }
            fails = false
            db.has(1, 2)
            db.close()
        }
        assertEquals(emptyList<HistoryLoss>(), lost)
        assertEquals(emptyList<File>(), kept)
    }

    @Test
    fun `it is told until it was read`() {
        val news = HistoryLossNews.of(context)
        news.tell(HistoryLoss.DAMAGED)
        assertEquals(HistoryLoss.DAMAGED, news.unread.value)
        news.wasRead()
        assertEquals(null, news.unread.value)
    }

    /** What was read before is missing now, so the upload must not take the gap for one that stays. */
    @Test
    fun `the app's own database begins to read anew`() {
        HistoryReadTo(context).set(123, 5000)
        HistoryLogDatabase.historyFileFactory(context).let { factory ->
            file.parentFile!!.mkdirs()
            file.writeBytes(ByteArray(4096) { 1 })
            Room.databaseBuilder(context, HistoryLogDatabase::class.java, NAME).addMigrations(*HistoryMigrations).openHelperFactory(factory).build().also { open += it }.has()
        }
        assertEquals(-1L, HistoryReadTo(context).get(123))
        assertEquals(HistoryLoss.DAMAGED, HistoryLossNews.of(context).unread.value)
        HistoryLossNews.of(context).wasRead()
    }

    private companion object {
        const val NAME = "history-file"
    }
}
