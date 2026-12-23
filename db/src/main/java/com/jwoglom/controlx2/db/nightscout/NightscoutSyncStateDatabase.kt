package com.jwoglom.controlx2.db.nightscout

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jwoglom.controlx2.db.util.Converters

@Database(
    entities = [NightscoutSyncState::class, NightscoutProcessorState::class, NightscoutSent::class],
    version = 3,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class NightscoutSyncStateDatabase : RoomDatabase() {
    abstract fun nightscoutSyncStateDao(): NightscoutSyncStateDao
    abstract fun nightscoutProcessorStateDao(): NightscoutProcessorStateDao
    abstract fun nightscoutSentDao(): NightscoutSentDao

    companion object {
        @Volatile
        private var INSTANCE: NightscoutSyncStateDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `$NightscoutProcessorStateTable` (" +
                    "`processorType` TEXT NOT NULL, " +
                    "`lastProcessedSeqId` INTEGER NOT NULL, " +
                    "`lastSuccessTime` INTEGER, " +
                    "PRIMARY KEY(`processorType`))"
                )
            }
        }

        /** The positions of before stay where they are. The first upload takes them over, see NightscoutSyncCoordinator. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `$NightscoutSentTable` (`pumpSid` INTEGER NOT NULL, `processorType` TEXT NOT NULL, " +
                    "`numbers` TEXT NOT NULL, `sendFrom` INTEGER NOT NULL, PRIMARY KEY(`pumpSid`, `processorType`))"
                )
            }
        }

        fun getDatabase(context: Context): NightscoutSyncStateDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    NightscoutSyncStateDatabase::class.java,
                    NightscoutSyncStateTable
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                INSTANCE = instance
                return instance
            }
        }
    }
}
