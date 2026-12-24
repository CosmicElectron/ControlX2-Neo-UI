package com.jwoglom.controlx2.sync.nightscout

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.nightscout.NightscoutProcessorStateDao
import com.jwoglom.controlx2.db.nightscout.NightscoutSent
import com.jwoglom.controlx2.db.nightscout.NightscoutSentDao
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDao
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncState
import com.jwoglom.controlx2.db.nightscout.SentNumbers
import com.jwoglom.controlx2.shared.cgm.CgmReadingHistoryLogs
import com.jwoglom.controlx2.shared.cgm.sentAgain
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutApi
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutProfile
import com.jwoglom.controlx2.sync.nightscout.processors.*
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Main coordinator for Nightscout sync operations
 *
 * Orchestrates sequential processing of pump data through specialized processors,
 * following the tconnectsync architecture pattern.
 */
class NightscoutSyncCoordinator(
    private val historyLogRepo: HistoryLogRepo,
    private val nightscoutApi: NightscoutApi,
    private val syncStateDao: NightscoutSyncStateDao,
    private val processorStateDao: NightscoutProcessorStateDao,
    private val sentDao: NightscoutSentDao,
    private val config: NightscoutSyncConfig,
    private val pumpSid: Int,
    /** Up to which number the history has been read to the end, see [com.jwoglom.controlx2.db.historylog.HistoryReadTo]. */
    private val historyReadTo: Long = Long.MAX_VALUE,
) {
    private val history = UploadHistory(historyLogRepo, pumpSid, historyReadTo)

    // Map processor types to instances
    private val processorMap: Map<ProcessorType, BaseProcessor> = mapOf(
        ProcessorType.CGM_READING to ProcessCGMReading(nightscoutApi, historyLogRepo, history),
        ProcessorType.BOLUS to ProcessBolus(nightscoutApi, historyLogRepo, history),
        ProcessorType.BASAL to ProcessBasal(nightscoutApi, historyLogRepo),
        ProcessorType.BASAL_SUSPENSION to ProcessBasalSuspension(nightscoutApi, historyLogRepo),
        ProcessorType.BASAL_RESUME to ProcessBasalResume(nightscoutApi, historyLogRepo),
        ProcessorType.ALARM to ProcessAlarm(nightscoutApi, historyLogRepo),
        ProcessorType.CGM_ALERT to ProcessCGMAlert(nightscoutApi, historyLogRepo),
        ProcessorType.USER_MODE to ProcessUserMode(nightscoutApi, historyLogRepo),
        ProcessorType.CARTRIDGE to ProcessCartridge(nightscoutApi, historyLogRepo),
        ProcessorType.CARB to ProcessCarb(nightscoutApi, historyLogRepo, history),
        ProcessorType.DEVICE_STATUS to ProcessDeviceStatus(nightscoutApi, historyLogRepo)
    )

    // Processors in processing order (following tconnectsync)
    private val processorOrder = listOf(
        ProcessorType.CGM_READING,
        ProcessorType.BOLUS,
        ProcessorType.BASAL,
        ProcessorType.BASAL_SUSPENSION,
        ProcessorType.BASAL_RESUME,
        ProcessorType.ALARM,
        ProcessorType.CGM_ALERT,
        ProcessorType.USER_MODE,
        ProcessorType.CARTRIDGE,
        ProcessorType.CARB,
        ProcessorType.DEVICE_STATUS
    )

    /**
     * Sync all enabled processors
     */
    suspend fun syncAll(): SyncResult {
        // Reset one-shot timestamp sample logging for this sync run.
        NightscoutTimestampPolicy.resetSampleLoggingForSyncRun()
        if (!config.enabled) {
            Timber.d("Nightscout sync is disabled")
            return SyncResult.Disabled
        }

        if (!config.isValid()) {
            Timber.e("Nightscout configuration is invalid")
            return SyncResult.InvalidConfig
        }

        val syncState = syncStateDao.getState() ?: NightscoutSyncState(
            firstEnabledTime = LocalDateTime.now(),
            lookbackHours = config.initialLookbackHours
        ).also { syncStateDao.upsert(it) }

        val newest = historyLogRepo.getLatest(pumpSid).first() ?: return SyncResult.NoData
        val (on, off) = whatWasSent(syncState, newest.seqId).entries.partition { processorMap.getValue(it.key).isEnabled(config) }
        // A kind that is switched off moves along, so that switching it on later does not send everything since then.
        save(off.associate { (type, it) -> type to it.copy(numbers = it.numbers.upTo(newest.seqId)) })
        if (on.isEmpty()) return SyncResult.NoData

        val within = syncState.retroactiveRange()
        val found = findUnsent(on.map { it.value }, within)
        // What is older than the look-back is settled for every kind.
        val sent = on.associate { (type, it) -> type to it.copy(numbers = it.numbers.plus(found.tooOld).upTo(found.tooOldUpTo)) }
        save(sent)

        if (found.logs.isEmpty()) {
            Timber.d("No new data to sync up to seqId=${newest.seqId}")
            return SyncResult.NoData
        }
        val seqIds = found.logs.map { it.seqId }
        Timber.i("Syncing ${found.logs.size} history logs (seqId ${seqIds.first()}..${seqIds.last()})")

        var totalUploaded = 0
        var failure: Exception? = null

        // SEQUENTIAL processing (not parallel!). Each kind keeps for itself what it has sent, so one that fails is tried again alone.
        for ((processorType, state) in sent) {
            val processor = processorMap.getValue(processorType)
            val relevantLogs = found.logs.filter { log ->
                processor.supportedTypeIds().contains(log.typeId) && log.seqId !in state.numbers
            }

            try {
                var waiting = emptySet<Long>()
                if (relevantLogs.isNotEmpty()) {
                    val outcome = processor.send(relevantLogs, config)
                    waiting = outcome.waiting
                    totalUploaded += outcome.uploaded
                    Timber.i("${processorType.name}: processed ${relevantLogs.size} logs, uploaded ${outcome.uploaded} items, ${waiting.size} wait")
                }
                var numbers = state.numbers.plus(seqIds.filter { it !in waiting })
                // The pump is never asked for what is so old, so gaps from there need not be kept in mind.
                if (!found.isAnyUnclear && within == null) numbers = numbers.upTo(newest.seqId - NOT_READ_ANY_MORE)
                save(mapOf(processorType to state.copy(numbers = numbers)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error processing ${processorType.name}")
                // Nothing is written down, so the same records are tried again next time.
                failure = failure ?: e
            }
        }

        syncStateDao.updateLastProcessed(seqIds.last(), LocalDateTime.now())

        // Clear retroactive range if it was set
        if (syncState.retroactiveStartTime != null) {
            syncStateDao.setRetroactiveRange(null, null)
            Timber.i("Cleared retroactive sync range")
        }

        failure?.let { return SyncResult.Failed(it, uploadedCount = totalUploaded) }
        return SyncResult.Success(
            processedCount = found.logs.size,
            uploadedCount = totalUploaded,
            seqIdRange = seqIds.first() to seqIds.last()
        )
    }

    // --- What was sent ----------------------------------------------------------------------------------------------------

    private data class Sent(val numbers: SentNumbers, val sendFrom: Instant?)

    /** What each kind of data has sent of this pump. A pump that is new here starts with the look-back of the settings. */
    private suspend fun whatWasSent(syncState: NightscoutSyncState, newestSeqId: Long): Map<ProcessorType, Sent> {
        if (sentDao.count() == 0) takeOverOldPositions(syncState, newestSeqId)
        val rows = sentDao.getAll(pumpSid).associate { it.processorType to Sent(SentNumbers.of(it.numbers), it.sendFrom.takeIf { t -> t > 0 }?.let(Instant::ofEpochMilli)) }
        if (rows.isEmpty()) {
            Timber.i("Pump $pumpSid is new here, starting with a look-back of ${syncState.lookbackHours}h")
            val start = Sent(SentNumbers(), Instant.now().minus(Duration.ofHours(syncState.lookbackHours.toLong())))
            return processorOrder.associateWith { start }.also { save(it) }
        }
        val furthest = rows.values.maxBy { it.numbers.upTo } // for a kind that a later version of the app has added
        return processorOrder.associateWith { rows[it.name] ?: furthest }
    }

    private suspend fun save(sent: Map<ProcessorType, Sent>) =
        sentDao.upsert(sent.map { (type, it) -> NightscoutSent(pumpSid, type.name, it.numbers.toText(), it.sendFrom?.toEpochMilli() ?: 0) })

    /**
     * Before, there was one position for each kind of data and it did not say of which pump. Everything up to it is done.
     *
     * The version before this one also sent what came after a gap and kept the position in front of it. What was here when that
     * last went well has been sent, and must not go out again: its time may have been another one.
     */
    private suspend fun takeOverOldPositions(syncState: NightscoutSyncState, newestSeqId: Long) {
        val old = processorStateDao.getAll().associateBy { it.processorType }
        val newestOld = maxOf(syncState.lastProcessedSeqId, old.values.maxOfOrNull { it.lastProcessedSeqId } ?: 0)
        if (newestOld <= 0) return
        // A position was always a record of the pump it belongs to. When that record is gone, numbers only go up.
        val pumps = historyLogRepo.getPumpsWith(newestOld)
        val owner = if (pumpSid in pumps || (pumps.isEmpty() && newestOld <= newestSeqId)) pumpSid else pumps.firstOrNull() ?: return
        Timber.i("Taking over the positions of before (up to $newestOld) for pump $owner")
        sentDao.upsert(processorOrder.map { type ->
            val position = old[type.name]?.lastProcessedSeqId ?: syncState.lastProcessedSeqId
            val after = old[type.name]?.lastSuccessTime?.let { historyLogRepo.getIdsAddedUntil(owner, position + 1, it) }.orEmpty()
            val behindGap = if (after.firstOrNull() == position + 1) emptyList() else after
            NightscoutSent(owner, type.name, SentNumbers(position).plus(behindGap).toText())
        })
    }

    // --- What is to be sent -----------------------------------------------------------------------------------------------

    /**
     * @param isAnyUnclear whether the time of a record is not sure yet, so that it has to wait
     * @param tooOld records from before the look-back
     * @param tooOldUpTo up to here all are from before it, also those still to come
     */
    private class Unsent(val logs: List<TimedLog>, val isAnyUnclear: Boolean, val tooOld: List<Long>, val tooOldUpTo: Long)

    /** What is here and has not been sent, in the order of its numbers. The history is read newest first, so older records can still come after it. */
    private suspend fun findUnsent(sent: List<Sent>, within: ClosedRange<Instant>?): Unsent {
        val lowest = sent.minOf { it.numbers.upTo } + 1
        val seqIds = historyLogRepo.getAllIds(pumpSid, lowest, Long.MAX_VALUE).filter { id -> sent.any { id !in it.numbers } }
        val times = historyLogRepo.recordTimes(pumpSid, historyReadTo, fromSeqId = lowest)
        val from = sent.mapNotNull { it.sendFrom }.maxOrNull()
        val logs = ArrayDeque<TimedLog>()
        val tooOld = ArrayDeque<Long>()
        var tooOldUpTo = -1L
        var isAnyUnclear = false
        for (part in seqIds.chunked(PART).asReversed()) {
            val wanted = part.toHashSet()
            val oldBefore = tooOld.size
            for (item in historyLogRepo.getRange(pumpSid, part.first(), part.last()).first().asReversed()) {
                if (item.seqId !in wanted) continue
                val at = times.of(item.seqId, item.pumpTimeSec)?.let { item.happenedAt(writtenAt = it) }
                when {
                    at == null -> isAnyUnclear = true
                    within != null -> if (at in within) logs.addFirst(TimedLog(item, at))
                    from != null && at < from -> tooOld.addFirst(item.seqId)
                    else -> logs.addFirst(TimedLog(item, at))
                }
            }
            // One record with an odd time says nothing about the others. A whole part of them does.
            if (part.size == PART && tooOld.size - oldBefore == PART) {
                tooOldUpTo = part.last()
                break
            }
        }
        if (isAnyUnclear) Timber.i("Some records wait until it is sure when they happened")
        return Unsent(logs, isAnyUnclear, tooOld, tooOldUpTo)
    }

    /** The hours that a sensor sends again after a gap belong to when they were, also for the look-back. */
    private fun HistoryLogItem.happenedAt(writtenAt: Instant): Instant =
        if (typeId in readingTypes) writtenAt.minusSeconds(parseOrNull()?.sentAgain()?.lateBy ?: 0) else writtenAt

    private fun NightscoutSyncState.retroactiveRange(): ClosedRange<Instant>? {
        val zone = ZoneId.systemDefault()
        return (retroactiveStartTime ?: return null).atZone(zone).toInstant()..(retroactiveEndTime ?: return null).atZone(zone).toInstant()
    }

    /**
     * Upload a pump profile to Nightscout.
     *
     * Profiles are not history-log-based — they represent the current pump configuration.
     * Call this on pump connect or when a profile change is detected.
     */
    suspend fun uploadProfile(profile: NightscoutProfile): Boolean {
        if (!config.enabled || !config.isValid()) {
            Timber.d("Nightscout sync disabled or invalid, skipping profile upload")
            return false
        }

        return try {
            val result = nightscoutApi.uploadProfile(profile)
            if (result.isSuccess && result.getOrNull() == true) {
                Timber.i("Uploaded profile to Nightscout")
                true
            } else {
                Timber.e("Profile upload failed: ${result.exceptionOrNull()}")
                false
            }
        } catch (e: Exception) {
            Timber.e(e, "Error uploading profile")
            false
        }
    }

    /**
     * Perform retroactive sync for a specific time range
     */
    suspend fun syncRetroactive(startTime: LocalDateTime, endTime: LocalDateTime): SyncResult {
        Timber.i("Starting retroactive sync: $startTime to $endTime")
        syncStateDao.setRetroactiveRange(startTime, endTime)
        return syncAll()
    }

    private companion object {
        /** Far more than the newest records the app asks the pump for. */
        const val NOT_READ_ANY_MORE = 20_000L

        val readingTypes = CgmReadingHistoryLogs.mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }.toSet()

        /** So many records are read at once. */
        const val PART = 500
    }
}

/**
 * Result of a sync operation
 */
sealed class SyncResult {
    object Disabled : SyncResult()
    object InvalidConfig : SyncResult()
    object NoData : SyncResult()
    data class Success(
        val processedCount: Int,
        val uploadedCount: Int,
        val seqIdRange: Pair<Long, Long>
    ) : SyncResult()

    /** At least one kind of data did not get through. It is tried again next time. [cause] is the first failure. */
    data class Failed(val cause: Exception, val uploadedCount: Int) : SyncResult()
}
