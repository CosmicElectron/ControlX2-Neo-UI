package com.jwoglom.controlx2.sync.nightscout.processors

import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.shared.history.CarbLogs
import com.jwoglom.controlx2.shared.history.CarbsEaten
import com.jwoglom.controlx2.shared.history.carbAnswers
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.TimedLog
import com.jwoglom.controlx2.sync.nightscout.UploadHistory
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutApi
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutTreatment
import com.jwoglom.controlx2.sync.nightscout.parseOrNull
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import timber.log.Timber

/**
 * Process carb entries for Nightscout upload
 *
 * The pump writes carbs down as soon as they are confirmed, before the bolus, and never says that the bolus did not come. A site
 * adds up all it gets and is never told to forget one, so an entry waits until its bolus has given insulin, and is not sent when
 * there was none (Carbs.kt).
 *
 * Converts CarbEnteredHistoryLog records to Nightscout "Carb Correction" treatments.
 * Per Nightscout spec, "Carb Correction" is the standard eventType for carb-only entries.
 */
class ProcessCarb(
    nightscoutApi: NightscoutApi,
    historyLogRepo: HistoryLogRepo,
    private val history: UploadHistory
) : BaseProcessor(nightscoutApi, historyLogRepo) {

    override fun processorType() = ProcessorType.CARB

    override fun supportedTypeIds(): Set<Int> {
        return setOfNotNull(
            HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[CarbEnteredHistoryLog::class.java]
        )
    }

    override suspend fun send(logs: List<TimedLog>, config: NightscoutSyncConfig): Outcome {
        if (logs.isEmpty()) return Outcome(0)
        val answers = carbAnswers(
            history.records(CarbLogs, logs.first().seqId..Long.MAX_VALUE).mapNotNull { it.parseOrNull() },
            newest = history.newest()?.parseOrNull(),
        )
        val waiting = mutableSetOf<Long>()
        val eaten = logs.filter { item ->
            val answer = answers[item.seqId] ?: return@filter false
            val isOpen = answer.eaten == CarbsEaten.OPEN || history.isMoreToCome(item.seqId, before = answer.until)
            if (isOpen) waiting += item.seqId
            !isOpen && answer.eaten == CarbsEaten.YES
        }
        return Outcome(process(eaten, config), waiting)
    }

    override suspend fun process(
        logs: List<TimedLog>,
        config: NightscoutSyncConfig
    ): Int {
        if (logs.isEmpty()) {
            return 0
        }

        val treatments = logs.mapNotNull { item ->
            try {
                carbToNightscoutTreatment(item)
            } catch (e: Exception) {
                Timber.e(e, "Failed to convert carb entry seqId=${item.seqId}")
                null
            }
        }

        if (treatments.isEmpty()) {
            Timber.d("${processorName()}: No treatments to upload")
            return 0
        }

        val result = nightscoutApi.uploadTreatments(treatments)
        return result.getOrThrow()
    }

    private fun carbToNightscoutTreatment(item: TimedLog): NightscoutTreatment? {
        val parsed = item.parse()

        if (parsed !is CarbEnteredHistoryLog) {
            Timber.w("Unexpected carb type: ${parsed.javaClass.simpleName}")
            return null
        }

        val carbs = parsed.carbs.toInt()
        if (carbs <= 0) {
            Timber.d("Skipping zero/negative carb entry: $carbs")
            return null
        }

        return NightscoutTreatment.fromTimestamp(
            eventType = "Carb Correction",
            timestamp = item.at,
            seqId = item.seqId,
            carbs = carbs.toDouble(),
            notes = "Carb entry: ${carbs}g"
        )
    }
}
