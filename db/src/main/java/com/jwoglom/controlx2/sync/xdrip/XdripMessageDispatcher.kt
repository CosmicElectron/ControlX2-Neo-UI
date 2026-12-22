package com.jwoglom.controlx2.sync.xdrip

import android.content.Context
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.controlx2.sync.xdrip.models.XdripDeviceStatusSnapshot
import com.jwoglom.controlx2.sync.xdrip.models.XdripSgvPayload
import com.jwoglom.controlx2.sync.xdrip.models.XdripTimedValue
import com.jwoglom.controlx2.sync.xdrip.models.XdripTreatmentPayload
import com.jwoglom.controlx2.sync.xdrip.models.xdripStatusLine
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolexCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusType
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogStreamResponse
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong

/**
 * Turns the pump's answers into what xDrip+ takes.
 *
 * A bolus goes out once, when it has ended, with the insulin that was really given. xDrip+ knows an entry only by its time
 * (anything within 1.5 seconds is the same one), keeps the first amount it gets, and cannot be told to change or remove
 * it. So nothing is said about a bolus that was only asked for or is still running.
 */
class XdripMessageDispatcher(
    private val broadcaster: XdripBroadcaster,
    private val configProvider: () -> XdripSyncConfig,
    private val nowProvider: () -> Instant = { Instant.now() },
    private val glucoseUnitProvider: () -> GlucoseUnit = { GlucoseUnit.MGDL },
    private val pumpSidProvider: () -> Int = { -1 },
    sentStore: XdripSentStore = MemoryStore(),
) {
    // The host apps keep these in the "WearX2" preferences (mobile Prefs.prefs() and wear WearPrefs.prefs()).
    constructor(context: Context) : this(
        broadcaster = XdripBroadcastSender(context),
        configProvider = { XdripSyncConfig.load(hostPrefs(context)) },
        glucoseUnitProvider = { GlucoseUnit.fromName(hostPrefs(context).getString("glucose-unit", null)) ?: GlucoseUnit.MGDL },
        pumpSidProvider = { hostPrefs(context).getInt("current-pump-sid", -1) },
        sentStore = object : XdripSentStore {
            override fun load() = hostPrefs(context).getString(PREF_SENT, null)
            override fun save(text: String) {
                hostPrefs(context).edit().putString(PREF_SENT, text).commit()
            }
        },
    )

    private val sent by lazy { XdripSent(sentStore) }
    private val snapshot = XdripDeviceStatusSnapshot()
    private var pumpTime: PumpTime? = null

    /** What names a time of the pump and came before the pump said what its clock shows. A bolus cannot be moved later. */
    private val held = mutableListOf<Message>()

    @Synchronized
    fun onReceiveMessage(message: Message) {
        val now = nowProvider()
        if (message is TimeSinceResetResponse) pumpTime = PumpTime(message, now)

        val config = configProvider()
        if (!config.enabled) {
            held.clear()
            sent.stopBoluses()
            return
        }
        sent.usePump(pumpSidProvider())
        if (config.sendTreatments) sent.startBoluses(now) else sent.stopBoluses()

        if (pumpTime == null) {
            if (message is CurrentEGVGuiDataResponse) held.removeAll { it is CurrentEGVGuiDataResponse }
            if (message is CurrentEGVGuiDataResponse || endedBoluses(message).isNotEmpty()) {
                held += message
                return
            }
        }
        if (pumpTime != null) {
            held.forEach { handle(it, config, now) }
            held.clear()
        }
        handle(message, config, now)
    }

    private fun handle(message: Message, config: XdripSyncConfig, now: Instant) {
        endedBoluses(message).forEach { sendBolus(it, now) }
        if (message is CurrentEGVGuiDataResponse && config.sendCgmSgv) sendReading(message, now)
        if (updateSnapshot(message, now)) sendPumpStatus(config, now)
    }

    /** The bolus the pump gave last, and those its history brings from a time without a connection. */
    private fun endedBoluses(message: Message): List<EndedBolus> = when (message) {
        is LastBolusStatusAbstractResponse ->
            if (message.bolusId <= 0 || message.timestamp <= 0) emptyList()
            else listOf(EndedBolus(message.bolusId, BolusType.EXTENDED in message.bolusType, message.deliveredVolume, message.timestampInstant))

        is HistoryLogStreamResponse -> message.historyLogs.mapNotNull {
            when (it) {
                is BolusCompletedHistoryLog -> EndedBolus(it.bolusId, false, (it.insulinDelivered * 1000.0).roundToLong(), it.pumpTimeSecInstant)
                is BolexCompletedHistoryLog -> EndedBolus(it.bolusId, true, (it.insulinDelivered * 1000.0).roundToLong(), it.pumpTimeSecInstant)
                else -> null
            }
        }

        else -> emptyList()
    }

    private fun sendBolus(bolus: EndedBolus, now: Instant) {
        if (bolus.milliUnits <= 0) return
        val endedAt = realTime(bolus.pumpTime, now)
        if (!sent.isNew(bolus, endedAt, now)) return
        broadcaster.sendTreatments(
            XdripTreatmentPayload.bolus(bolus.id, bolus.milliUnits, bolus.isLaterPart, endedAt).toJsonArrayString()
        )
        sent.add(bolus, endedAt, now)
    }

    private fun sendReading(message: CurrentEGVGuiDataResponse, now: Instant) {
        val seconds = message.bgReadingTimestampSeconds
        val mgdl = xdripGlucose(message) ?: return
        if (seconds <= 0 || !sent.isNewReading(seconds)) return
        broadcaster.sendSgv(XdripSgvPayload.fromValue(mgdl, message.trendRate, readAt(message, now)).toJsonArrayString())
        sent.addReading(seconds)
    }

    /** The number xDrip+ understands. Below and above the sensor's scale it writes LOW up to 39 and HIGH from 400. */
    private fun xdripGlucose(message: CurrentEGVGuiDataResponse): Int? = when (message.egvStatus) {
        EGVStatus.VALID -> message.cgmReading.takeIf { it > 0 }
        EGVStatus.LOW -> XdripSgvPayload.LOW
        EGVStatus.HIGH -> XdripSgvPayload.HIGH
        else -> null
    }

    private fun readAt(message: CurrentEGVGuiDataResponse, now: Instant): Instant =
        realTime(Dates.fromJan12008EpochSecondsToDate(message.bgReadingTimestampSeconds), now)

    /** Nothing the pump tells of has yet to happen, so a later time only means that the pump's clock was moved. */
    private fun realTime(pumpClock: Instant, now: Instant): Instant = pumpTime.real(pumpClock).coerceAtMost(now)

    /** @return whether the message had anything about the pump's state */
    private fun updateSnapshot(message: Message, now: Instant): Boolean {
        when (message) {
            is CurrentBatteryAbstractResponse -> snapshot.applyBatteryResponse(message, now)
            is ControlIQIOBResponse -> snapshot.applyIobResponse(message, now)
            is InsulinStatusResponse -> snapshot.applyReservoirResponse(message, now)
            is CurrentBasalStatusResponse -> snapshot.applyBasalResponse(message, now)
            is CurrentEGVGuiDataResponse -> snapshot.sgvMgdl = xdripGlucose(message)
                ?.takeIf { message.bgReadingTimestampSeconds > 0 }
                ?.let { XdripTimedValue(it, readAt(message, now)) }
            else -> return false
        }
        return true
    }

    private fun sendPumpStatus(config: XdripSyncConfig, now: Instant) {
        // xDrip+ stamps what it gets with the time it arrives, so an old value would look new there.
        val known = snapshot.notOlderThan(now.minus(FRESH_FOR))
        if (config.sendPumpDeviceStatus && known != XdripDeviceStatusSnapshot()) {
            broadcaster.sendDeviceStatus(known.toPayload(createdAt = now).toJsonString(), config.pumpDeviceStatusMinimumIntervalSeconds)
        }
        if (config.sendStatusLine) xdripStatusLine(known, glucoseUnitProvider())?.let {
            broadcaster.sendExternalStatusline(it, config.statusLineMinimumIntervalSeconds)
        }
    }

    private class MemoryStore : XdripSentStore {
        private val text = AtomicReference<String?>()
        override fun load(): String? = text.get()
        override fun save(text: String) = this.text.set(text)
    }

    private companion object {
        const val PREF_SENT = "xdrip_sent"

        /** The app asks the pump for its state every 5 minutes. After three misses a value is no longer passed on. */
        val FRESH_FOR: Duration = Duration.ofMinutes(15)

        fun hostPrefs(context: Context) = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
    }
}
