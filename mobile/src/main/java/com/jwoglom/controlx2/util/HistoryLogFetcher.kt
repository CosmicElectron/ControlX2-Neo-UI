package com.jwoglom.controlx2.util

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.pump.PumpHistoryLogFetcher
import com.jwoglom.controlx2.pump.PumpSession
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

const val InitialHistoryLogCount = 5000
const val FetchGroupTimeoutMs = 4000

/** As many records as one request may ask for. */
private const val ChunkSize = 32

/** A record that did not come after this many requests, although the pump answers, is not asked for again before the next connection. */
private const val Tries = 2

/**
 * Reads the pump's history into the database: the last [InitialHistoryLogCount] records, newest first.
 *
 * Before every request it looks for what is missing at that moment. So a gap that a lost connection has left in the
 * middle is filled as well, nothing is asked for twice, and what the pump adds while a long history is being read comes
 * first. When the pump falls silent it stops, and goes on with the next status. So it does when the database cannot be read
 * or written at the moment (the disk is full): nothing here may end the app, which would take the bolus page with it.
 *
 * @param onHistoryRead told when nothing up to this number is missing any more that the pump would give
 */
class HistoryLogFetcher(
    private val historyLogRepo: HistoryLogRepo,
    val pumpSid: Int,
    private val commandSender: suspend (startSeqId: Long, count: Int) -> Unit,
    private val autoFetchEnabled: () -> Boolean = { true },
    private val canRequest: () -> Boolean = { true },
    private val broadcastCallback: ((HistoryLogItem) -> Unit)? = null,
    private val requestDelayMs: Long = 1000,
    private val pollIntervalMs: Long = 500,
    private val fetchGroupTimeoutMs: Long = FetchGroupTimeoutMs.toLong(),
    private val onHistoryRead: (Long) -> Unit = {},
) : PumpHistoryLogFetcher {
    /** The numbers of the records to have here, as the pump last said. */
    @Volatile
    private var wanted: LongRange? = null

    private val isReading = AtomicBoolean(false)

    /** How many records have come from the pump, whichever they were. */
    private val heard = AtomicLong()

    /** How often a record was asked for in vain, while the pump did answer. */
    private val unanswered = HashMap<Long, Int>()

    private val streamResponseLock = Mutex()
    @Volatile
    private var cancelled = false

    constructor(
        historyLogRepo: HistoryLogRepo,
        pumpSid: Int,
        pumpSession: PumpSession,
        autoFetchEnabled: () -> Boolean = { true },
        broadcastCallback: ((HistoryLogItem) -> Unit)? = null,
        onHistoryRead: (Long) -> Unit = {},
    ) : this(
        historyLogRepo = historyLogRepo,
        pumpSid = pumpSid,
        commandSender = { start, count -> pumpSession.sendCommand(HistoryLogRequest(start, count)) },
        autoFetchEnabled = autoFetchEnabled,
        canRequest = { pumpSession.isActive },
        broadcastCallback = broadcastCallback,
        onHistoryRead = onHistoryRead,
    )

    override fun cancel() {
        cancelled = true
    }

    private fun shouldContinue(): Boolean {
        return !cancelled && autoFetchEnabled() && canRequest()
    }

    override suspend fun onStatusResponse(message: HistoryLogStatusResponse, scope: CoroutineScope) {
        if (!shouldContinue()) return
        val last = message.lastSequenceNum
        // The pump deletes its oldest records after a long time, and the others keep their numbers.
        val first = maxOf(last - InitialHistoryLogCount, message.firstSequenceNum, 0L)
        wanted = minOf(first, last)..last
        startReading(scope)
    }

    private fun startReading(scope: CoroutineScope) {
        if (!isReading.compareAndSet(false, true)) return // the one that is at it sees the new range
        scope.launch {
            var seen: LongRange? = null
            try {
                while (shouldContinue()) {
                    val range = wanted ?: break
                    val chunk = newestMissing(range)
                    if (chunk != null) {
                        if (read(chunk)) continue
                        Timber.i("HistoryLogFetcher: the pump is silent, the next status goes on from here")
                        break
                    }
                    Timber.i("HistoryLogFetcher: the history is here up to ${range.last}, without ${unanswered.count { it.value >= Tries }} records")
                    onHistoryRead(range.last)
                    seen = range
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "HistoryLogFetcher: the database does not work, the next status tries again")
            } finally {
                isReading.set(false)
            }
            // The pump may have said more in the moment before the flag was down.
            if (seen != null && seen != wanted && shouldContinue()) startReading(scope)
        }
    }

    /** The newest records that are missing, as many as one request takes. */
    private fun newestMissing(range: LongRange): LongRange? {
        val present = historyLogRepo.getAllIds(pumpSid, range.first, range.last)
        for (gap in getMissingIds(present, range.first, range.last).asReversed()) {
            var to = gap.last
            while (to >= gap.first && isGivenUp(to)) to--
            if (to < gap.first) continue
            var from = to
            while (from > gap.first && to - from + 1 < ChunkSize && !isGivenUp(from - 1)) from--
            return from..to
        }
        return null
    }

    private fun isGivenUp(seqId: Long) = (unanswered[seqId] ?: 0) >= Tries

    /** @return false when the pump says nothing at all at the moment, so that nothing is known about these records */
    private suspend fun read(chunk: LongRange): Boolean {
        val count = (chunk.last - chunk.first + 1).toInt()
        val before = heard.get()
        ask(chunk) { (historyLogRepo.getCount(pumpSid, chunk.first, chunk.last).firstOrNull() ?: 0) >= count }
        if (!shouldContinue()) return true
        // Out of reach or busy looks the same as "I do not have these". A record it has given before tells the two apart.
        if (heard.get() == before && !answers()) {
            // Then what was asked for just before may have been lost in the same way.
            unanswered.values.removeAll { it < Tries }
            return false
        }

        val missing = getMissingIds(historyLogRepo.getAllIds(pumpSid, chunk.first, chunk.last), chunk.first, chunk.last)
        if (missing.isNotEmpty()) Timber.i("HistoryLogFetcher: no answer for $missing")
        for (gap in missing) for (id in gap) unanswered[id] = (unanswered[id] ?: 0) + 1
        return true
    }

    private suspend fun answers(): Boolean {
        val known = historyLogRepo.getLatest(pumpSid).firstOrNull()?.seqId ?: return false
        val before = heard.get()
        ask(known..known) { heard.get() != before }
        return heard.get() != before
    }

    /** Sends one request and waits until [isDone] or the time is up. */
    private suspend fun ask(chunk: LongRange, isDone: suspend () -> Boolean) {
        Timber.i("HistoryLogFetcher: asking for ${chunk.first} to ${chunk.last}")
        // HistoryLogRequest returns items backward from the start ID, so it is asked for from its end.
        commandSender(chunk.last, (chunk.last - chunk.first + 1).toInt())

        delay(requestDelayMs)
        var waited = 0L
        while (shouldContinue()) {
            delay(pollIntervalMs)
            waited += pollIntervalMs
            if (isDone() || waited >= fetchGroupTimeoutMs) return
        }
    }

    override suspend fun onPumpTime(time: PumpTime) = streamResponseLock.withLock {
        try {
            historyLogRepo.clockShows(pumpSid, time)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "HistoryLogFetcher: the pump's time cannot be written down, it says it again soon")
        }
    }

    override suspend fun onStreamResponse(log: HistoryLog) {
        streamResponseLock.withLock {
            heard.incrementAndGet()
            Timber.d("HistoryLogFetcher onStreamResponse ${log.sequenceNum}")
            val item = HistoryLogItem(
                seqId = log.sequenceNum,
                pumpSid = pumpSid,
                typeId = log.typeId(),
                cargo = log.cargo,
                pumpTimeSec = log.pumpTimeSec,
                pumpTime = LocalDateTime.ofInstant(log.pumpTimeSecInstant, ZoneId.systemDefault()),
                addedTime = LocalDateTime.now()
            )
            val isNew = try {
                historyLogRepo.insert(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Then it is missing, and is asked for again.
                Timber.e(e, "HistoryLogFetcher: record ${log.sequenceNum} cannot be stored")
                return
            }
            // One that is here already, or comes twice, is left as it is.
            if (isNew) broadcastCallback?.invoke(item)
        }
    }
}

fun getMissingIds(present: List<Long>, min: Long, max: Long): List<LongRange> {
    if (present.isEmpty()) {
        return listOf(min..max)
    }
    val missing = mutableListOf<LongRange>()
    if (present[0] > min) {
        missing.add(min until present[0])
    }
    var prev: Long = present[0]
    for ((k, i) in present.withIndex()) {
        if (k == 0) continue
        if (i > prev + 1) {
            missing.add(prev+1..i-1)
        }
        prev = i
    }
    if (prev < max) {
        missing.add(prev+1..max)
    }
    return missing
}
