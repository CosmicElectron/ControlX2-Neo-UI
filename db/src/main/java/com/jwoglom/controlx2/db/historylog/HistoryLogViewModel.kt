package com.jwoglom.controlx2.db.historylog

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Instant

/** Long enough for what passes, and not so often that it costs something. */
private const val TRY_AGAIN_MS = 30_000L

/**
 * For a page. When the history cannot be read, the page has [nothing] and lives on, and the same question is asked again
 * after a while. What was read before stays, unless the file it came from is gone.
 */
internal fun <T> Flow<T>.orNothing(nothing: T, tryAgainMs: Long = TRY_AGAIN_MS): Flow<T> = flow {
    var hasAnswer = false
    emitAll(this@orNothing.onEach { hasAnswer = true }.retryWhen { e, _ ->
        if (e !is Exception || e is CancellationException) return@retryWhen false
        Timber.e(e, "The history cannot be read")
        val isGone = e is SQLiteDatabaseCorruptException
        if (isGone || !hasAnswer) emit(nothing)
        hasAnswer = true
        // The file was put aside already, and the new one is there.
        delay(if (isGone) 1000 else tryAgainMs)
        true
    })
}

/** For a file that Room does not watch. */
private fun <T> Flow<T>.askedAgain(everyMs: Long): Flow<T> = flow {
    while (true) {
        emit(first())
        delay(everyMs)
    }
}.distinctUntilChanged()

/** What a page shows as long as it is open. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> Flow<T>.forPage(nothing: T, tryAgainMs: Long = TRY_AGAIN_MS): Flow<T> =
    replacedWhileOpen.flatMapLatest { (if (it == 0) this else askedAgain(tryAgainMs)).orNothing(nothing, tryAgainMs) }

private fun <T> Flow<T?>.liveOrNull(): LiveData<T?> = forPage(null).asLiveData()
private fun <T> Flow<List<T>>.live(): LiveData<List<T>> = forPage(emptyList()).asLiveData()

class HistoryLogViewModel(private val repo: HistoryLogRepo, private val pumpSid: Int): ViewModel() {
    val count: LiveData<Long?> = repo.getCount(pumpSid).liveOrNull()
    val all: LiveData<List<HistoryLogItem>> = repo.getAll(pumpSid).live()
    val latest: LiveData<HistoryLogItem?> = repo.getLatest(pumpSid).liveOrNull()
    val oldest: LiveData<HistoryLogItem?> = repo.getOldest(pumpSid).liveOrNull()

    fun getCountAboveSeqId(minSeqId: Long): LiveData<Long?> {
        return repo.getCountAboveSeqId(pumpSid, minSeqId).liveOrNull()
    }

    fun latestForType(typeId: Int): LiveData<HistoryLogItem?> {
        return repo.getLatestForType(pumpSid, typeId).liveOrNull()
    }

    fun latestItemsForType(typeId: Int, maxItems: Int): LiveData<List<HistoryLogItem>> {
        return repo.getLatestItemsForType(pumpSid, typeId, maxItems).live()
    }

    fun latestItemsForType(typeClass: Class<out HistoryLog>, maxItems: Int): LiveData<List<HistoryLogItem>> {
        val typeId = LOG_MESSAGE_CLASS_TO_ID[typeClass]
            ?: return repo.getLatestItemsForTypes(pumpSid, emptyList(), maxItems).live()
        return latestItemsForType(typeId, maxItems)
    }

    fun latestItemsForTypes(typeIds: Array<Int>, maxItems: Int): LiveData<List<HistoryLogItem>> {
        return repo.getLatestItemsForTypes(pumpSid, typeIds.toList(), maxItems).live()
    }

    fun latestItemsForTypes(typeClasses: List<Class<out HistoryLog>>, maxItems: Int): LiveData<List<HistoryLogItem>> {
        return latestItemsForTypes(
            typeClasses.mapNotNull { LOG_MESSAGE_CLASS_TO_ID[it] }.toTypedArray(),
            maxItems,
        )
    }

    /**
     * Query history log items of the given types at or after [minPumpTimeSec].
     *
     * [minPumpTimeSec] is in the pump's time domain: local wall-clock seconds since
     * 2008-01-01. Compute it by subtracting from [com.jwoglom.pumpx2.pump.messages
     * .response.currentStatus.TimeSinceResetResponse.getCurrentTime], e.g.:
     *   `currentPumpTime - (6 * 3600)` for the last 6 hours.
     *
     * No timezone conversion needed — pump seconds compared to pump seconds.
     */
    fun itemsForTypesSince(typeClasses: List<Class<out HistoryLog>>, minPumpTimeSec: Long): LiveData<List<HistoryLogItem>> {
        val typeIds = typeClasses.mapNotNull { LOG_MESSAGE_CLASS_TO_ID[it] }
        return repo.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec).live()
    }

    /** Like [itemsForTypesSince], but read once, for work that is done in the background now and then. */
    suspend fun readItemsForTypesSince(typeClasses: List<Class<out HistoryLog>>, minPumpTimeSec: Long): List<HistoryLogItem> {
        val typeIds = typeClasses.mapNotNull { LOG_MESSAGE_CLASS_TO_ID[it] }
        return repo.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec).first()
    }

    /** Where records are missing among those from [minSeqId] on. */
    suspend fun readHolesSince(minSeqId: Long): List<HistoryLogHole> = repo.getHolesSince(pumpSid, minSeqId)

    companion object {
        /**
         * Estimate the current pump clock value from [Instant.now] when
         * [TimeSinceResetResponse] is not yet available. The pump clock tracks
         * local wall-clock time as seconds since 2008-01-01, so:
         *   pumpTimeSec ≈ localEpochSec - JANUARY_1_2008_UNIX_EPOCH
         */
        fun estimateCurrentPumpTimeSec(): Long {
            val offsetSec = java.util.TimeZone.getDefault()
                .getOffset(System.currentTimeMillis()) / 1000L
            return Instant.now().epochSecond + offsetSec - Dates.JANUARY_1_2008_UNIX_EPOCH
        }
    }

    fun insert(historyLogItem: HistoryLogItem) = viewModelScope.launch {
        try {
            repo.insert(historyLogItem)
        } catch (e: SQLiteException) {
            Timber.e(e, "The record cannot be stored")
        }
    }

}

class HistoryLogViewModelFactory(private val repo: HistoryLogRepo, private val pumpSid: Int) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(HistoryLogViewModel::class.java)) {
            Timber.i("HistoryLogViewModel created with pumpSid=$pumpSid")
            @Suppress("UNCHECKED_CAST")
            return HistoryLogViewModel(repo, pumpSid) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}