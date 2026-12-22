package com.jwoglom.controlx2.sync.nightscout

import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.nightscout.NightscoutProcessorState
import com.jwoglom.controlx2.db.nightscout.NightscoutProcessorStateDao
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDao
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncState
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutApi
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutProfile
import com.jwoglom.controlx2.sync.nightscout.processors.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.time.LocalDateTime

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
    private val config: NightscoutSyncConfig,
    private val pumpSid: Int,
    /** Up to which number the history has been read to the end, see [com.jwoglom.controlx2.db.historylog.HistoryReadTo]. */
    private val historyReadTo: Long = Long.MAX_VALUE,
) {
    // Map processor types to instances
    private val processorMap: Map<ProcessorType, BaseProcessor> = mapOf(
        ProcessorType.CGM_READING to ProcessCGMReading(nightscoutApi, historyLogRepo),
        ProcessorType.BOLUS to ProcessBolus(nightscoutApi, historyLogRepo),
        ProcessorType.BASAL to ProcessBasal(nightscoutApi, historyLogRepo),
        ProcessorType.BASAL_SUSPENSION to ProcessBasalSuspension(nightscoutApi, historyLogRepo),
        ProcessorType.BASAL_RESUME to ProcessBasalResume(nightscoutApi, historyLogRepo),
        ProcessorType.ALARM to ProcessAlarm(nightscoutApi, historyLogRepo),
        ProcessorType.CGM_ALERT to ProcessCGMAlert(nightscoutApi, historyLogRepo),
        ProcessorType.USER_MODE to ProcessUserMode(nightscoutApi, historyLogRepo),
        ProcessorType.CARTRIDGE to ProcessCartridge(nightscoutApi, historyLogRepo),
        ProcessorType.CARB to ProcessCarb(nightscoutApi, historyLogRepo),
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

        var syncState = syncStateDao.getState()

        // First-time setup
        if (syncState == null) {
            syncState = NightscoutSyncState(
                firstEnabledTime = LocalDateTime.now(),
                lookbackHours = config.initialLookbackHours
            )
            syncStateDao.upsert(syncState)
            Timber.i("Initialized Nightscout sync state with ${config.initialLookbackHours}h lookback")
        }

        val enabled = processorOrder.mapNotNull(processorMap::get).filter { it.isEnabled(config) }

        // Sequence numbers only go up, so positions beyond the newest log are those of another pump. Start anew with this one.
        val latestLog = historyLogRepo.getLatest(pumpSid).first()
        var positions = processorStateDao.getAll()
        if (latestLog != null && maxOf(syncState.lastProcessedSeqId, positions.maxOfOrNull { it.lastProcessedSeqId } ?: 0) > latestLog.seqId) {
            Timber.i("The positions are beyond seqId ${latestLog.seqId} of pump $pumpSid, starting anew")
            syncState = syncState.copy(lastProcessedSeqId = 0)
            syncStateDao.upsert(syncState)
            positions = positions.map { it.copy(lastProcessedSeqId = 0) }
            positions.forEach { processorStateDao.upsert(it) }
        }

        // Determine the sequence ID range to process
        val (commonStart, endSeqId) = determineSeqIdRange(syncState)

        // Each processor goes on from its own position. One that failed stays behind the others, so the range starts at the
        // lowest of them. The common position is only for a processor that has none yet.
        val cursors = enabled.associateWith { processor ->
            positions.firstOrNull { it.processorType == processor.processorType().name }?.lastProcessedSeqId
                ?.let { if (syncState.lastProcessedSeqId == 0L) maxOf(it, commonStart - 1) else it }
                ?: (commonStart - 1)
        }
        val startSeqId = minOf(commonStart, (cursors.values.minOrNull() ?: Long.MAX_VALUE - 1) + 1)

        if (startSeqId > endSeqId) {
            Timber.d("No new data to sync (startSeqId=$startSeqId, endSeqId=$endSeqId)")
            return SyncResult.NoData
        }

        // Fetch all history logs in range
        val allLogs = historyLogRepo.getRange(pumpSid, startSeqId, endSeqId).first()

        if (allLogs.isEmpty()) {
            Timber.d("No history logs found in range $startSeqId..$endSeqId")
            return SyncResult.NoData
        }

        Timber.i("Syncing ${allLogs.size} history logs (seqId $startSeqId..$endSeqId)")

        var totalUploaded = 0
        var failure: Exception? = null

        // The history is read newest first, so older records may still be on their way. What is here is sent, but the
        // positions wait before the first gap that is still being filled. What comes after it is sent again next time,
        // which changes nothing on the site.
        val openGap = historyLogRepo.getHolesSince(pumpSid, startSeqId - 1).firstOrNull { it.beforeSeqId - 1 > historyReadTo }
        val latestSeqId = minOf(allLogs.maxOf { it.seqId }, openGap?.afterSeqId ?: Long.MAX_VALUE)
        if (openGap != null) Timber.i("Records after ${openGap.afterSeqId} are still to come, the positions wait there")

        // At the first upload the history may not reach back to the start of the look-back yet. Then no position is kept,
        // and the next run looks for the start again.
        val isStartMissing = syncState.lastProcessedSeqId == 0L && historyReadTo < endSeqId && historyLogRepo.getOldest(pumpSid).first()?.seqId == startSeqId
        suspend fun moveTo(type: ProcessorType, seqId: Long, succeeded: Boolean = true) {
            if (!isStartMissing) savePosition(type, seqId, succeeded)
        }

        // SEQUENTIAL processing (not parallel!) with per-processor cursors
        for (processorType in processorOrder) {
            val processor = processorMap[processorType] ?: continue

            if (processor !in cursors) {
                // It moves along, so that switching it on later does not send everything since it was switched off.
                Timber.d("Processor ${processorType.name} is disabled, skipping")
                moveTo(processorType, maxOf(latestSeqId, syncState.lastProcessedSeqId))
                continue
            }

            // Filter logs for this processor's supported types AND above its cursor
            val processorLastSeqId = cursors.getValue(processor)
            val relevantLogs = allLogs.filter { log ->
                processor.supportedTypeIds().contains(log.typeId) &&
                    log.seqId > processorLastSeqId
            }.sortedBy { it.seqId }

            if (relevantLogs.isEmpty()) {
                Timber.d("No logs for processor ${processorType.name}")
                // Still advance cursor to latest so it doesn't re-scan
                moveTo(processorType, maxOf(latestSeqId, processorLastSeqId))
                continue
            }

            try {
                val uploadedCount = processor.process(relevantLogs, config)
                totalUploaded += uploadedCount

                // Success: advance this processor's cursor
                moveTo(processorType, latestSeqId)

                Timber.i("${processorType.name}: processed ${relevantLogs.size} logs, uploaded $uploadedCount items")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error processing ${processorType.name}")
                failure = failure ?: e
                // Written down even if it had none, because the common position moves on below. It is tried again from here.
                moveTo(processorType, processorLastSeqId, succeeded = false)
            }
        }

        // Update global sync state (used as fallback for new processors)
        if (!isStartMissing) {
            syncStateDao.updateLastProcessed(maxOf(latestSeqId, syncState.lastProcessedSeqId), LocalDateTime.now())
            Timber.i("Updated sync state: lastProcessedSeqId=$latestSeqId")
        }

        // Clear retroactive range if it was set
        if (syncState.retroactiveStartTime != null) {
            syncStateDao.setRetroactiveRange(null, null)
            Timber.i("Cleared retroactive sync range")
        }

        failure?.let { return SyncResult.Failed(it, uploadedCount = totalUploaded) }
        return SyncResult.Success(
            processedCount = allLogs.size,
            uploadedCount = totalUploaded,
            seqIdRange = startSeqId to latestSeqId
        )
    }

    private suspend fun savePosition(type: ProcessorType, seqId: Long, succeeded: Boolean = true) {
        val lastSuccess = if (succeeded) LocalDateTime.now() else processorStateDao.getByType(type.name)?.lastSuccessTime
        processorStateDao.upsert(NightscoutProcessorState(type.name, seqId, lastSuccess))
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

    /**
     * Determine the sequence ID range to process based on sync state
     */
    private suspend fun determineSeqIdRange(syncState: NightscoutSyncState): Pair<Long, Long> {
        // Case 1: Retroactive sync requested
        if (syncState.retroactiveStartTime != null && syncState.retroactiveEndTime != null) {
            return findSeqIdRangeForTimeRange(
                syncState.retroactiveStartTime!!,
                syncState.retroactiveEndTime!!
            )
        }

        // Case 2: Resume from last processed (IGNORES lookbackHours changes!)
        if (syncState.lastProcessedSeqId > 0) {
            val startSeqId = syncState.lastProcessedSeqId + 1
            val latestLog = historyLogRepo.getLatest(pumpSid).first()
            val endSeqId = latestLog?.seqId ?: Long.MAX_VALUE

            Timber.d("Resuming from lastProcessedSeqId=${syncState.lastProcessedSeqId}")
            return startSeqId to endSeqId
        }

        // Case 3: First-time sync - use lookbackHours
        val lookbackTime = LocalDateTime.now().minusHours(syncState.lookbackHours.toLong())
        val logs = historyLogRepo.getAll(pumpSid).first()
        val latestLog = historyLogRepo.getLatest(pumpSid).first()
        val endSeqId = latestLog?.seqId ?: Long.MAX_VALUE
        // Nothing that recent means nothing to send, not everything there is.
        val startSeqId = logs.firstOrNull { it.pumpTimeLocal() >= lookbackTime }?.seqId ?: ((latestLog?.seqId ?: -1L) + 1)

        Timber.d("First-time sync with ${syncState.lookbackHours}h lookback from $lookbackTime")
        return startSeqId to endSeqId
    }

    /**
     * Find sequence ID range for a specific time range
     */
    private suspend fun findSeqIdRangeForTimeRange(
        startTime: LocalDateTime,
        endTime: LocalDateTime
    ): Pair<Long, Long> {
        val logs = historyLogRepo.getAll(pumpSid).first()

        val startSeqId = logs.firstOrNull { it.pumpTimeLocal() >= startTime }?.seqId ?: 0L
        val endSeqId = logs.lastOrNull { it.pumpTimeLocal() <= endTime }?.seqId ?: Long.MAX_VALUE

        Timber.d("Retroactive sync range: seqId $startSeqId..$endSeqId for time $startTime..$endTime")
        return startSeqId to endSeqId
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
