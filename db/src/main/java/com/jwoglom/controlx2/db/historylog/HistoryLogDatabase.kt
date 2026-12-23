package com.jwoglom.controlx2.db.historylog

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jwoglom.controlx2.db.util.Converters


@Database(entities = [HistoryLogItem::class, PumpClockSpan::class], version = 5, exportSchema = false)
@TypeConverters(Converters::class)
abstract class HistoryLogDatabase : RoomDatabase() {
    abstract fun historyLogDao(): HistoryLogDao

    companion object {
        @Volatile
        private var INSTANCE: HistoryLogDatabase? = null

        /** Whatever went with the old file is missing again, and is read from the pump once more. */
        internal fun historyFileFactory(context: Context) = HistoryFileFactory(context) { loss ->
            HistoryReadTo(context).forget()
            HistoryLossNews.of(context).tell(loss)
        }

        fun getDatabase(context: Context): HistoryLogDatabase {
            return INSTANCE ?: synchronized(this) {
                // The service and the page ask at the same time. Two would each put a damaged file aside.
                INSTANCE?.let { return it }
                val instance = Room.databaseBuilder(
                        context.applicationContext,
                        HistoryLogDatabase::class.java,
                        HistoryLogTable
                    ).addMigrations(*HistoryMigrations)
                    .openHelperFactory(historyFileFactory(context.applicationContext))
                    .build()
                INSTANCE = instance
                return instance
            }
        }
    }
}

val DbMigration1_2: Migration = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE $HistoryLogTable "
                + " ADD COLUMN pumpTime INTEGER NOT NULL DEFAULT(0)");
    }
}

/** What the pump's clock showed and when. */
val DbMigration3_4: Migration = object : Migration(3, 4) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "CREATE TABLE IF NOT EXISTS `$PumpClockTable` (`pumpSid` INTEGER NOT NULL, `firstAt` INTEGER NOT NULL, " +
                "`lastAt` INTEGER NOT NULL, `ahead` INTEGER NOT NULL, `lastSeqId` INTEGER NOT NULL, PRIMARY KEY(`pumpSid`, `firstAt`))"
        )
    }
}

val DbMigration2_3: Migration = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Add the raw pump clock column (local wall-clock seconds since 2008-01-01).
        database.execSQL(
            "ALTER TABLE $HistoryLogTable ADD COLUMN pumpTimeSec INTEGER NOT NULL DEFAULT 0"
        )
        // Backfill from the existing pumpTime column. pumpTime is stored as fake-UTC
        // epoch millis by Room's TypeConverter, where:
        //   storedMillis = (pumpTimeSec + JANUARY_1_2008_UNIX_EPOCH) * 1000
        // So: pumpTimeSec = (storedMillis / 1000) - 1199145600
        database.execSQL(
            "UPDATE $HistoryLogTable SET pumpTimeSec = (pumpTime / 1000) - 1199145600"
        )
    }
}

/** The record's number as the pump wrote it: the lower 12 bits of its first two bytes, the lower byte first. SQLite has no way to read a byte but this one. */
private const val NumberInCargo =
    "((instr('0123456789ABCDEF', substr(hex(substr(cargo, 1, 1)), 1, 1)) - 1) * 16" +
        " + (instr('0123456789ABCDEF', substr(hex(substr(cargo, 1, 1)), 2, 1)) - 1)" +
        " + (instr('0123456789ABCDEF', substr(hex(substr(cargo, 2, 1)), 2, 1)) - 1) * 256)"

/**
 * pumpX2 1.9.0 took the records of some numbers for others: the two that belong to a bolus from the phone (292, 293) for a
 * charger that was plugged in and pulled out (36, 37), and so on. They were stored as what they were taken for. The bytes
 * of the pump are stored beside that, so each gets back the number it came with.
 *
 * One statement, and Android puts a migration into one transaction: when the app ends in the middle, nothing has happened.
 * No upload repeats anything for it: what was sent is remembered by the numbers of the records, whatever kind they are.
 */
val DbMigration4_5: Migration = object : Migration(4, 5) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("UPDATE $HistoryLogTable SET typeId = $NumberInCargo WHERE length(cargo) >= 2 AND typeId != $NumberInCargo")
    }
}

/** All there are, for whoever opens the database. */
val HistoryMigrations: Array<Migration> = arrayOf(DbMigration1_2, DbMigration2_3, DbMigration3_4, DbMigration4_5)
