package com.jwoglom.controlx2.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.db.historylog.DbMigration1_2
import com.jwoglom.controlx2.db.historylog.DbMigration2_3
import com.jwoglom.controlx2.db.historylog.DbMigration3_4
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An update of the app over an installed one keeps the history and where the upload stood. Room checks the tables when it opens them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseUpdateTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun old(name: String, version: Int, vararg sql: String) {
        context.getDatabasePath(name).parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null).use { db ->
            sql.forEach(db::execSQL)
            db.version = version
        }
    }

    @Test
    fun theHistoryStays() = runBlocking<Unit> {
        old(
            "history-old", 3,
            "CREATE TABLE `pumpdata_historylog` (`seqId` INTEGER NOT NULL, `pumpSid` INTEGER NOT NULL, `typeId` INTEGER NOT NULL, `cargo` BLOB NOT NULL, " +
                "`pumpTimeSec` INTEGER NOT NULL, `pumpTime` INTEGER NOT NULL, `addedTime` INTEGER NOT NULL, PRIMARY KEY(`seqId`, `pumpSid`))",
            "INSERT INTO pumpdata_historylog VALUES (7, 123, 16, x'10', 500, 0, 0)",
        )
        val db = Room.databaseBuilder(context, HistoryLogDatabase::class.java, "history-old").addMigrations(DbMigration1_2, DbMigration2_3, DbMigration3_4).build()
        assertEquals(500L, db.historyLogDao().getLatest(123).first()!!.pumpTimeSec)
        assertEquals(0, db.historyLogDao().getClockSpans(123).size)
        db.close()
    }

    @Test
    fun thePositionsOfTheUploadStay() = runBlocking<Unit> {
        old(
            "positions-old", 2,
            "CREATE TABLE `nightscout_sync_state` (`id` INTEGER NOT NULL, `lastProcessedSeqId` INTEGER NOT NULL, `lastSyncTime` INTEGER, `firstEnabledTime` INTEGER, " +
                "`lookbackHours` INTEGER NOT NULL, `retroactiveStartTime` INTEGER, `retroactiveEndTime` INTEGER, PRIMARY KEY(`id`))",
            "CREATE TABLE `nightscout_processor_state` (`processorType` TEXT NOT NULL, `lastProcessedSeqId` INTEGER NOT NULL, `lastSuccessTime` INTEGER, PRIMARY KEY(`processorType`))",
            "INSERT INTO nightscout_sync_state VALUES (1, 900, NULL, NULL, 24, NULL, NULL)",
            "INSERT INTO nightscout_processor_state VALUES ('BOLUS', 890, NULL)",
        )
        val db = Room.databaseBuilder(context, NightscoutSyncStateDatabase::class.java, "positions-old")
            .addMigrations(NightscoutSyncStateDatabase.MIGRATION_1_2, NightscoutSyncStateDatabase.MIGRATION_2_3).build()
        assertEquals(900L, db.nightscoutSyncStateDao().getState()!!.lastProcessedSeqId)
        assertEquals(890L, db.nightscoutProcessorStateDao().getByType("BOLUS")!!.lastProcessedSeqId)
        assertEquals(0, db.nightscoutSentDao().count())
        db.close()
    }
}
