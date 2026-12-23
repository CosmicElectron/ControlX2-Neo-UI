package com.jwoglom.controlx2.db.historylog

import android.annotation.SuppressLint
import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import timber.log.Timber
import java.io.File
import java.io.IOException

/** Why the file of the history could not be used any more. */
enum class HistoryLoss {
    /** The file is damaged. */
    DAMAGED,

    /** A newer version of the app has written it. */
    NEWER,

    /** It is whole, but this version of the app cannot make sense of it. */
    NOT_UNDERSTOOD,
}

/** That the history had to be begun anew, until the user has read it. */
class HistoryLossNews private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("history_loss", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(HistoryLoss.entries.firstOrNull { it.name == prefs.getString(KEY, null) })

    /** Null when there is nothing to tell. */
    val unread: StateFlow<HistoryLoss?> = state.asStateFlow()

    @SuppressLint("ApplySharedPref") // The app may be about to end.
    internal fun tell(loss: HistoryLoss) {
        prefs.edit().putString(KEY, loss.name).commit()
        state.value = loss
    }

    fun wasRead() {
        prefs.edit().remove(KEY).apply()
        state.value = null
    }

    companion object {
        private const val KEY = "why"
        @Volatile private var instance: HistoryLossNews? = null

        fun of(context: Context): HistoryLossNews =
            instance ?: synchronized(this) { instance ?: HistoryLossNews(context.applicationContext).also { instance = it } }
    }
}

/**
 * How often the file was replaced while pages were reading it. Room goes on, but it watches the tables only of the file it
 * opened first, and never tells of a change again. So who wants to hear of changes has to ask now and then.
 */
internal val replacedWhileOpen = MutableStateFlow(0)

/** What Room says about a file it will never open. */
private class UnusableHistory(val loss: HistoryLoss, cause: Exception) : RuntimeException(cause)

/** SQLITE_ERROR: the tables are not what they should be. A full disk, a busy file and the like have numbers and classes of their own. */
private fun Exception.isAboutTheTables() = this is IllegalStateException ||
    (this::class.java == SQLiteException::class.java && Regex("code 1\\b") in message.orEmpty())

/**
 * Opens the file of the history, and when that can never succeed, puts it aside and begins a new one.
 *
 * Without this a damaged file, or one of a newer version, ended the app each time it was started, and with it went the page
 * for the bolus and its Stop button. (Room deletes a damaged file by itself, and only while it is being opened.)
 *
 * What may pass by itself is left alone: a full disk, a busy file, an error while reading. Then the error goes on to
 * whoever asked, the file stays, and the next question tries again.
 *
 * @param onLoss a new file is begun. Called before the first question to it is answered.
 */
internal class HistoryFileFactory(
    private val context: Context,
    private val real: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
    private val now: () -> Long = System::currentTimeMillis,
    private val onLoss: (HistoryLoss) -> Unit,
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val name = configuration.name ?: return real.create(configuration)
        val file = context.getDatabasePath(name)
        return Guarded(file) {
            real.create(
                SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                    .name(name)
                    .callback(Watching(configuration.callback, file))
                    .noBackupDirectory(configuration.useNoBackupDirectory)
                    .build()
            )
        }
    }

    /** Asks for the database again after the file was put aside. */
    private inner class Guarded(private val file: File, private val make: () -> SupportSQLiteOpenHelper) : SupportSQLiteOpenHelper {
        private var helper = make()
        private var isWal = false

        override val databaseName: String? get() = file.name
        override val writableDatabase: SupportSQLiteDatabase get() = open { it.writableDatabase }
        override val readableDatabase: SupportSQLiteDatabase get() = open { it.readableDatabase }

        @Synchronized
        override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
            isWal = enabled
            helper.setWriteAheadLoggingEnabled(enabled)
        }

        @Synchronized
        override fun close() = helper.close()

        @Synchronized
        private fun open(ask: (SupportSQLiteOpenHelper) -> SupportSQLiteDatabase): SupportSQLiteDatabase = try {
            ask(helper)
        } catch (e: Exception) {
            val loss = when (e) {
                is UnusableHistory -> e.loss
                is SQLiteDatabaseCorruptException -> HistoryLoss.DAMAGED
                else -> throw e
            }
            Timber.e(e, "The history cannot be opened: $loss")
            helper.close()
            putAside(file, loss)
            helper = make().also { it.setWriteAheadLoggingEnabled(isWal) }
            ask(helper)
        }
    }

    /** Room's own callbacks, with two differences: a damaged file is not deleted, and a file of no use is told from an error that passes. */
    private inner class Watching(private val room: SupportSQLiteOpenHelper.Callback, private val file: File) : SupportSQLiteOpenHelper.Callback(room.version) {
        override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)
        override fun onCreate(db: SupportSQLiteDatabase) = useful(HistoryLoss.NOT_UNDERSTOOD) { room.onCreate(db) }
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            useful(HistoryLoss.NOT_UNDERSTOOD) { room.onUpgrade(db, oldVersion, newVersion) }
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            useful(HistoryLoss.NEWER) { room.onDowngrade(db, oldVersion, newVersion) }
        private var wasOpened = false

        override fun onOpen(db: SupportSQLiteDatabase) {
            useful(HistoryLoss.NOT_UNDERSTOOD) { room.onOpen(db) }
            wasOpened = true
        }

        private fun useful(loss: HistoryLoss, work: () -> Unit) = try {
            work()
        } catch (e: Exception) {
            throw if (e.isAboutTheTables()) UnusableHistory(loss, e) else e
        }

        /**
         * Android calls this wherever it meets the damage, also long after the file was opened. The question that met it fails.
         * The next one finds the database closed, and opens the new file.
         */
        override fun onCorruption(db: SupportSQLiteDatabase) {
            Timber.e("The history is damaged")
            try {
                if (db.isOpen) db.close()
            } catch (e: SQLiteException) {
                Timber.w(e, "The damaged history cannot be closed")
            }
            try {
                putAside(file, HistoryLoss.DAMAGED)
                if (wasOpened) replacedWhileOpen.update { it + 1 }
            } catch (e: IOException) {
                Timber.e(e, "The damaged history stays where it is")
            }
        }
    }

    /** The file goes where no backup looks: a damaged one is of no use on another phone, and could make the backup too large. */
    private fun putAside(file: File, loss: HistoryLoss) {
        if (!file.exists()) return
        val folder = File(context.noBackupFilesDir, KEPT_FOLDER).apply { mkdirs() }
        var name = "${file.name}-${loss.name.lowercase()}-${now()}"
        while (File(folder, name).exists()) name += "x"
        if (!file.renameTo(File(folder, name))) throw IOException("$file cannot be renamed")
        // What was written last can still be in these. Left behind, they would be taken for part of the new file.
        for (end in listOf("-wal", "-shm", "-journal")) {
            val part = File(file.path + end)
            if (part.exists() && !part.renameTo(File(folder, name + end))) part.delete()
        }
        Timber.w("The history that cannot be used is kept as ${File(folder, name)}")
        onLoss(loss)
    }

    companion object {
        /** In [Context.getNoBackupFilesDir]. */
        const val KEPT_FOLDER = "unusable-history"
    }
}
