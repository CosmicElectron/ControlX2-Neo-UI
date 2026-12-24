package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.put
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusSource
import java.time.Duration
import java.time.Instant

// "Tell me when Control-IQ gives a bolus": a quiet note for each automatic correction. The service asks for the last bolus every five minutes anyway,
// and the pump says in that answer who gave it. Nothing here asks for anything or sends anything.

/** A bolus older than this is history, not news. */
internal val AUTO_BOLUS_NEWS: Duration = Duration.ofMinutes(15)

/** How long the note stays when nobody taps it. */
internal val AUTO_BOLUS_NOTE_LASTS: Duration = Duration.ofHours(2)

/** [units] as the pump delivered them. */
internal data class AutoBolus(val units: Double, val at: Instant, val title: String)

/** Which bolus was told last, kept by the caller beyond a restart of the app. */
internal interface ToldBoluses {
    fun last(): String?
    fun remember(key: String)
}

/**
 * Picks out of the pump's answers about the last bolus the one that Control-IQ gave and that is complete, and says each of them once.
 *
 * @param isOn the switch of the app
 * @param pumpSid whose bolus it is: another pump counts its boluses from its own beginning
 */
internal class AutoBolusNotes(
    private val told: ToldBoluses,
    private val isOn: () -> Boolean,
    private val pumpSid: () -> Int,
    private val now: () -> Instant = Instant::now,
) {
    private val moments = PumpMoments()

    /** The bolus to tell of, or null when there is none, or when it was told already. */
    @Synchronized
    fun onMessage(message: Message): AutoBolus? {
        if (message is TimeSinceResetResponse) {
            moments.clockShows(PumpTime(message, now()))
            return null
        }
        if (message !is LastBolusStatusAbstractResponse || !isOn()) return null
        if (message.bolusSource != BolusSource.CONTROL_IQ_AUTO_BOLUS || message.bolusStatus != BolusStatus.COMPLETE) return null
        if (message.deliveredVolume <= 0 || message.timestamp <= 0) return null
        // Without what its clock shows, the time of a bolus cannot be told from one of hours ago. It is asked again in five minutes.
        if (moments.time == null) return null
        val at = now()
        val moment = moments.put(message, at) ?: return null
        if (ReadingAge.isUnclear(moment, at) || Duration.between(moment, at) > AUTO_BOLUS_NEWS) return null
        val key = "${pumpSid()}:${message.bolusId}:${message.timestamp}"
        if (told.last() == key) return null
        told.remember(key)
        return AutoBolus(message.deliveredVolume / 1000.0, moment, "Control-IQ gave ${twoDecimalPlaces1000Unit(message.deliveredVolume)} u")
    }
}
