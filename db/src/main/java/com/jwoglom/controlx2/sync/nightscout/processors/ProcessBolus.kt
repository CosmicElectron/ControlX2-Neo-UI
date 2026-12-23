package com.jwoglom.controlx2.sync.nightscout.processors

import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.shared.history.ExtendedBolus
import com.jwoglom.controlx2.shared.history.extendedBoluses
import com.jwoglom.controlx2.shared.history.isEnded
import com.jwoglom.controlx2.shared.history.isExtended
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.TimedLog
import com.jwoglom.controlx2.sync.nightscout.UploadHistory
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutApi
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutTreatment
import com.jwoglom.controlx2.sync.nightscout.parseOrNull
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Process bolus deliveries for Nightscout upload
 *
 * One bolus is one entry, with what was really given. The pump writes several records about it, see ExtendedBolus.kt.
 *
 * A bolus that is given at once is sent when it has ended. Its first record, with nothing given, is no entry.
 *
 * An extended one is a "Combo Bolus" at the time it began. A site adds up such an entry as `insulin` (the part given at
 * once) and `relative`, units per hour, for `duration` minutes from then on; `enteredinsulin` and the split are only
 * shown. It can run for hours, so it is sent while it runs and again when more was given, and takes the place of the
 * entry before: a site knows an entry of version 1 of its interface by `created_at` and `eventType`, and newer ones
 * also want the same `insulin`, else they keep both (lib/server/treatment-fallback-key.js). So it is sent
 * from when its first part is complete, or when it was stopped before that.
 */
class ProcessBolus(
    nightscoutApi: NightscoutApi,
    historyLogRepo: HistoryLogRepo,
    private val history: UploadHistory
) : BaseProcessor(nightscoutApi, historyLogRepo) {

    override fun processorType() = ProcessorType.BOLUS

    override fun supportedTypeIds(): Set<Int> {
        return setOfNotNull(
            HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[BolusDeliveryHistoryLog::class.java]
        )
    }

    override suspend fun process(logs: List<TimedLog>, config: NightscoutSyncConfig): Int = send(logs, config).uploaded

    override suspend fun send(logs: List<TimedLog>, config: NightscoutSyncConfig): Outcome {
        val records = logs.mapNotNull { item -> (item.parseOrNull() as? BolusDeliveryHistoryLog)?.let { item to it } }
        val (parts, whole) = records.partition { (_, bolus) -> bolus.isExtended }
        val treatments = whole.filter { (_, bolus) -> bolus.isEnded && bolus.deliveredTotal > 0 }.map { (item, bolus) -> buildStandardBolus(item, bolus) }.toMutableList()
        val waiting = mutableSetOf<Long>()

        for (new in parts.groupBy { (_, bolus) -> bolus.bolusID }.values) {
            val newIds = new.map { (item, _) -> item.seqId }
            val items = history.records(listOf(BolusDeliveryHistoryLog::class.java), (newIds.first() - LONGEST_BOLUS_RECORDS).coerceAtLeast(0)..newIds.last() + LONGEST_BOLUS_RECORDS)
            val rows = items.mapNotNull { it.parseOrNull() as? BolusDeliveryHistoryLog }.filter { it.bolusID == new.first().second.bolusID }
            val bolus = extendedBoluses(rows).singleOrNull() ?: continue
            // An older record that came late from the pump. What there is to say was said with the newest.
            if (bolus.last.sequenceNum !in newIds) continue
            val start = bolus.start
            if (start == null && history.isMoreToCome((newIds.first() - LONGEST_BOLUS_RECORDS).coerceAtLeast(0), before = rows.first().sequenceNum)) {
                waiting += newIds
                continue
            }
            if (bolus.given <= 0 || !bolus.isEnded && (start == null || !bolus.isNowPartGiven)) continue
            // Without its start, when it began is told from how much it gave.
            val beganAt = if (start != null) history.whenWas(items.first { it.seqId == start.sequenceNum })
            else new.last().first.at.minus(Duration.ofMinutes(bolus.laterMinutes.toLong()))
            if (beganAt == null) {
                waiting += newIds
                continue
            }
            treatments += buildComboBolus(beganAt, start?.sequenceNum ?: bolus.last.sequenceNum, bolus)
        }

        if (treatments.isEmpty()) {
            Timber.d("${processorName()}: No treatments to upload")
            return Outcome(0, waiting)
        }
        return Outcome(nightscoutApi.uploadTreatments(treatments.sortedBy { it.timestamp }).getOrThrow(), waiting)
    }

    private fun buildStandardBolus(item: TimedLog, bolus: BolusDeliveryHistoryLog): NightscoutTreatment =
        NightscoutTreatment.fromTimestamp(
            eventType = "Bolus",
            timestamp = item.at,
            seqId = item.seqId,
            insulin = bolus.deliveredTotal / 1000.0,
            notes = buildBolusNotes(bolus)
        )

    private fun buildComboBolus(beganAt: Instant, seqId: Long, bolus: ExtendedBolus): NightscoutTreatment {
        val now = bolus.givenNow / 1000.0
        val later = bolus.givenLater / 1000.0
        val minutes = bolus.laterMinutes
        val splitNow = (bolus.givenNow * 100.0 / bolus.given).roundToInt()
        val notes = buildString {
            append(buildBolusNotes(bolus.last))
            append(", combo: ${now}U now + ${later}U over ${minutes}min")
            val asked = bolus.last.requestedNow + bolus.last.requestedLater
            if (!bolus.isEnded) append(", still running")
            else if (bolus.given < asked) append(", stopped before ${asked / 1000.0}U")
        }
        return NightscoutTreatment.fromTimestamp(
            eventType = "Combo Bolus",
            timestamp = beganAt,
            seqId = seqId,
            insulin = now,
            duration = minutes,
            notes = notes,
            enteredInsulin = bolus.given / 1000.0,
            splitNow = splitNow,
            splitExt = 100 - splitNow,
            // Times the minutes this is what was given later, to the thousandth.
            relative = if (minutes > 0) later * 60 / minutes else 0.0
        )
    }

    private fun buildBolusNotes(bolus: BolusDeliveryHistoryLog): String {
        return buildString {
            append("Bolus delivery")

            try {
                val bolusTypes = bolus.bolusTypes
                if (bolusTypes.isNotEmpty()) {
                    append(", types: ${bolusTypes.joinToString(", ") { it.name }}")
                }

                bolus.bolusSource?.let {
                    append(", source: ${it.name}")
                }

                append(", ID: ${bolus.bolusID}")

                if (bolus.requestedNow > 0) {
                    append(", requested: ${bolus.requestedNow / 1000.0}U")
                }

                if (bolus.correction > 0) {
                    append(", correction: ${bolus.correction / 1000.0}U")
                }
            } catch (e: Exception) {
                Timber.e(e, "Error building bolus notes")
            }
        }
    }

    private companion object {
        /** More than the pump writes while its longest extended bolus runs, which is eight hours. */
        const val LONGEST_BOLUS_RECORDS = 5000L
    }
}
