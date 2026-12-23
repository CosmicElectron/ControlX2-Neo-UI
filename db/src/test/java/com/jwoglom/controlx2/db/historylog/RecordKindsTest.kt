package com.jwoglom.controlx2.db.historylog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UnknownHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UsbConnectedHistoryLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rows that an older version stored as something else get back the kind the pump gave them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecordKindsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun forget() = itemLruCache.evictAll()

    /** A record as the pump writes it, with [top] in the four bits above the number. */
    private fun cargo(number: Int, seqId: Long, top: Int = 0): ByteArray = ByteArray(26) { (it * 37 + number).toByte() }.also {
        it[0] = number.toByte()
        it[1] = (number shr 8 or (top shl 4)).toByte()
        for (i in 0..3) it[6 + i] = (seqId shr (8 * i)).toByte()
    }

    private fun stored(name: String, rows: SQLiteDatabase.() -> Unit) {
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(
                "CREATE TABLE `pumpdata_historylog` (`seqId` INTEGER NOT NULL, `pumpSid` INTEGER NOT NULL, `typeId` INTEGER NOT NULL, `cargo` BLOB NOT NULL, " +
                    "`pumpTimeSec` INTEGER NOT NULL, `pumpTime` INTEGER NOT NULL, `addedTime` INTEGER NOT NULL, PRIMARY KEY(`seqId`, `pumpSid`))"
            )
            db.execSQL(
                "CREATE TABLE `pumpdata_clock` (`pumpSid` INTEGER NOT NULL, `firstAt` INTEGER NOT NULL, `lastAt` INTEGER NOT NULL, " +
                    "`ahead` INTEGER NOT NULL, `lastSeqId` INTEGER NOT NULL, PRIMARY KEY(`pumpSid`, `firstAt`))"
            )
            db.beginTransaction()
            db.rows()
            db.setTransactionSuccessful()
            db.endTransaction()
            db.version = 4
        }
    }

    private fun SQLiteDatabase.row(seqId: Long, typeId: Int, cargo: ByteArray) =
        execSQL("INSERT INTO pumpdata_historylog VALUES (?, 123, ?, ?, 500, 0, 0)", arrayOf<Any>(seqId, typeId, cargo))

    private fun <T> opened(name: String, ask: suspend HistoryLogDao.() -> T): T {
        val db = Room.databaseBuilder(context, HistoryLogDatabase::class.java, name).addMigrations(*HistoryMigrations).build()
        try {
            return runBlocking(Dispatchers.IO) { db.historyLogDao().ask() }
        } finally {
            db.close()
        }
    }

    @Test
    fun `a bolus from the phone is no charger any more`() {
        val carbs = CarbEnteredHistoryLog(500, 4, 45f)
        val given = BolusDeliveryHistoryLog(500, 5, 9, 0, setOf(), BolusDeliveryHistoryLog.BolusSource.GUI, 9, 2000, 0, 0, 0, 2000)
        stored("kinds-few") {
            row(1, 36, cargo(292, 1))
            row(2, 37, cargo(293, 2, top = 1))
            row(3, 48, cargo(304, 3))
            row(4, 48, carbs.cargo)
            row(5, 280, given.cargo)
            row(6, 36, cargo(36, 6))
            row(7, 55, cargo(311, 7))
        }
        val rows = opened("kinds-few") { getAll(123).first() }
        assertEquals(listOf(292, 293, 304, 48, 280, 36, 311), rows.map { it.typeId })
        assertTrue(rows[2].parse() is UnknownHistoryLog)
        assertEquals(45f, (rows[3].parse() as CarbEnteredHistoryLog).carbs)
        assertEquals(2000, (rows[4].parse() as BolusDeliveryHistoryLog).deliveredTotal)
        assertTrue(rows[5].parse() is UsbConnectedHistoryLog)
    }

    /** Each number there can be, with each value of the bits above it, comes out as the library reads it now. */
    @Test
    fun `every number is read as the library does`() {
        val all = (0..4095).map { cargo(it, it + 1L, top = it % 16) }
        stored("kinds-all") { all.forEachIndexed { i, c -> row(i + 1L, 7, c) } }
        val rows = opened("kinds-all") { getAll(123).first() }
        assertEquals(all.map { HistoryLogParser.typeIdOf(it) }, rows.map { it.typeId })
    }

    @Test
    fun `a row without the bytes of the pump stays as it is`() {
        stored("kinds-short") {
            row(1, 16, byteArrayOf(0x10))
            row(2, 17, byteArrayOf())
        }
        assertEquals(listOf(16, 17), opened("kinds-short") { getAll(123).first() }.map { it.typeId })
    }

    @Test
    fun `an update that was ended in the middle is made again`() {
        stored("kinds-ended") { row(1, 36, cargo(292, 1)) }
        SQLiteDatabase.openDatabase(context.getDatabasePath("kinds-ended").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.beginTransaction()
            db.execSQL("UPDATE pumpdata_historylog SET typeId = 292")
            db.version = 5
            db.endTransaction() // without having been successful
            assertEquals(4, db.version)
        }
        assertEquals(292, opened("kinds-ended") { getLatest(123).first() }!!.typeId)
    }

    @Test
    fun `a long history takes seconds`() {
        stored("kinds-many") { repeat(100_000) { row(it + 1L, if (it % 3 == 0) 36 else 280, cargo(if (it % 3 == 0) 292 else 280, it + 1L)) } }
        val before = System.nanoTime()
        assertEquals(33_334L, opened("kinds-many") { getTypeStats(123) }.single { it.typeId == 292 }.count)
        val seconds = (System.nanoTime() - before) / 1e9
        println("100,000 rows were put right in $seconds s")
        assertTrue("$seconds s", seconds < 10)
    }
}
