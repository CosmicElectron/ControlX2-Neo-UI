package com.jwoglom.controlx2.util

import android.content.Context
import android.content.SharedPreferences
import com.jwoglom.controlx2.clientcomm.ClientConnectionState
import com.jwoglom.controlx2.clientcomm.ClientStateStore
import com.jwoglom.controlx2.presentation.ui.chart.GlucoseTrace
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.glucoseNow
import com.jwoglom.controlx2.presentation.ui.home.isArrowOf
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.READING_TIME
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.sentTime
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ApiVersionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import timber.log.Timber
import java.time.Duration
import java.time.Instant

/**
 * Wear-side [ClientStateStore] implementation. Persists pump runtime state
 * (`pumpBattery`, `pumpIOB`, `cgmReading`, `glucoseUnit`) plus the `device-role`
 * selection that determines whether the watch runs as PUMP_HOST or CLIENT.
 *
 * For pump-host configuration keys mirrored from [com.jwoglom.controlx2.Prefs]
 * (`service-enabled`, `pumpfinder-*`, `pump-setup-complete`, etc.), use
 * [com.jwoglom.controlx2.WearPrefs] instead. Both classes back the same `"WearX2"`
 * SharedPreferences file but use disjoint key sets.
 */
class StatePrefs(val context: Context) : ClientStateStore {
    var connected: Pair<String, Instant>?
        get() = get("connected")
        set(value) {
            set("connected", value)
        }

    override var connectionState: ClientConnectionState
        get() {
            val name = connected?.first
            return try {
                if (name != null) ClientConnectionState.valueOf(name) else ClientConnectionState.UNKNOWN
            } catch (_: IllegalArgumentException) {
                ClientConnectionState.UNKNOWN
            }
        }
        set(value) {
            connected = Pair(value.name, Instant.now())
        }

    var pumpBattery: Pair<String, Instant>?
        get() = get("pumpBattery")
        set(value) {
            set("pumpBattery", value)
        }

    override fun updatePumpBattery(value: String, timestamp: Instant) {
        pumpBattery = Pair(value, timestamp)
    }

    var pumpIOB: Pair<String, Instant>?
        get() = get("pumpIOB")
        set(value) {
            set("pumpIOB", value)
        }

    override fun updatePumpIOB(value: String, timestamp: Instant) {
        pumpIOB = Pair(value, timestamp)
    }

    var cgmReading: Pair<String, Instant>?
        get() = get("cgmReading")
        set(value) {
            set("cgmReading", value)
        }

    /** @param timestamp a reading of the pump's clock, as the pump sends it. That is how clientcomm passes it on. */
    override fun updateCgmReading(value: String, timestamp: Instant) = synchronized(lock) {
        storeReading(value, timestamp.takeIf { it > NO_TIME }, Instant.now())
    }

    private fun storeReading(value: String, sent: Instant?, now: Instant) {
        val moments = moments()
        val isNew = sent == null || sent.toEpochMilli() != prefs().getLong(READING_SENT, 0)
        val at = moments.put(READING_TIME, sent, now)
        // The arrow that came just before it, or none yet. That of the reading before is not about this one.
        if (isNew) keepArrow(lastArrow?.takeIf { isArrowOf(it.second, at, now) }?.first)
        prefs().edit().putLong(READING_SENT, sent?.toEpochMilli() ?: 0).putLong(READING_HEARD, moments.heard(READING_TIME)?.toEpochMilli() ?: 0).commit()
        cgmReading = Pair(value, at ?: NO_MOMENT)
    }

    // --- The arrow ----------------------------------------------------------------------------------------------------------

    /** The last arrow the pump has shown, "" for none, whichever reading it was about. */
    private var lastArrow: Pair<String, Instant>?
        get() = get("arrow")
        set(value) = set("arrow", value)

    /** The arrow of [cgmReading]: "" when the pump shows none, null when it has not been heard yet. */
    private val readingArrow: String? get() = prefs().getString(READING_ARROW, null)

    private fun keepArrow(arrow: String?) {
        prefs().edit().putString(READING_ARROW, arrow).commit()
    }

    /** @return whether the last reading has another arrow now */
    private fun takeArrow(message: HomeScreenMirrorResponse, now: Instant): Boolean {
        val arrow = message.cgmTrendIcon?.arrow().orEmpty()
        lastArrow = Pair(arrow, now)
        // That there is none any more counts at any time. The old one would stand there until the reading is old.
        if (arrow == readingArrow || (arrow.isNotEmpty() && !isArrowOf(now, glucose().at, readingHeard))) return false
        keepArrow(arrow)
        return true
    }

    private val readingHeard: Instant? get() = prefs().getLong(READING_HEARD, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    /** A reading has just come, and its arrow is still on the way. */
    fun awaitsArrow(within: Duration, now: Instant = Instant.now()): Boolean =
        readingArrow == null && glucose().isOfNow(now) && readingHeard?.let { Duration.between(it, now) < within } == true

    // --- The pump's clock ---------------------------------------------------------------------------------------------------

    /** What the pump's clock showed when it was last asked. Null when this watch has never heard it. */
    val pumpTime: PumpTime?
        get() {
            val shown = prefs().getLong(CLOCK_SHOWN, 0)
            val at = prefs().getLong(CLOCK_AT, 0)
            return if (at <= 0) null else PumpTime(Instant.ofEpochMilli(shown), Instant.ofEpochMilli(at))
        }

    /** When the pump last said that its clock still shows that. */
    val pumpTimeConfirmed: Instant?
        get() = prefs().getLong(CLOCK_CONFIRMED, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    /** The clock and the last reading as they were kept, so that a later word of the pump about its clock can put the reading right. */
    private fun moments() = PumpMoments(pumpTime, pumpTimeConfirmed).apply {
        val sent = prefs().getLong(READING_SENT, 0)
        val heard = prefs().getLong(READING_HEARD, 0)
        val real = cgmReading?.second ?: return@apply
        if (sent > 0 && heard > 0 && real > NO_MOMENT) restore(READING_TIME, Instant.ofEpochMilli(sent), Instant.ofEpochMilli(heard), real)
    }

    /** @return whether the last reading has another time now */
    private fun takePumpTime(message: TimeSinceResetResponse, now: Instant): Boolean {
        val before = pumpTime
        val reading = cgmReading
        val moments = moments()
        val clock = PumpTime(message, now)
        moments.clockShows(clock)
        val time = moments.time ?: return false
        prefs().edit()
            .putLong(CLOCK_SHOWN, time.shown.toEpochMilli()).putLong(CLOCK_AT, time.at.toEpochMilli())
            .putLong(CLOCK_CONFIRMED, moments.confirmed.toEpochMilli()).commit()
        // The readings of the chart were kept as if the clock were right.
        if (before == null) GlucoseTrace.shift(context, Duration.between(pumpTimeToLocalTz(clock.shown), clock.at))
        val at = moments[READING_TIME] ?: return false
        if (reading == null || at == reading.second) return false
        if (before != null) GlucoseTrace.move(context, reading.second, at)
        cgmReading = reading.copy(second = at)
        reading.first.toIntOrNull()?.let { GlucoseTrace.record(context, at, it, cgmStatus, now) }
        return true
    }

    /** The pump that all of this is about. */
    val pumpName: String? get() = prefs().getString(PUMP_NAME, null)

    /**
     * Which pump this is about, by the name it has in Bluetooth.
     * @return true when it is another one than before. What was kept of that one is gone then.
     */
    fun pumpIs(name: String): Boolean = synchronized(lock) {
        val before = pumpName
        if (name.isBlank() || name == before) return false
        prefs().edit().putString(PUMP_NAME, name).commit()
        if (before == null) return false
        prefs().edit().apply {
            for (key in listOf("cgmReading", "pumpBattery", "pumpIOB", "cgmStatus", "pumpApi", "arrow")) remove("StatePrefs_$key")
            for (key in listOf(CLOCK_SHOWN, CLOCK_AT, CLOCK_CONFIRMED, READING_SENT, READING_HEARD, READING_ARROW)) remove(key)
        }.commit()
        GlucoseTrace.forget(context)
        return true
    }

    /**
     * The version the pump speaks, as it said. The library in this process only hears it when the watch holds the link
     * itself, and otherwise answers with a guess.
     */
    var pumpApi: ApiVersion?
        get() = prefs().getString("StatePrefs_pumpApi", null)?.let { runCatching { ApiVersion.deserialize(it) }.getOrNull() }
        set(value) {
            if (value != pumpApi) prefs().edit().putString("StatePrefs_pumpApi", value?.serialize()).commit()
        }

    /** What the pump thought of [cgmReading]: a sensor off its scale sends a state and no useful number. */
    var cgmStatus: EGVStatus?
        get() = prefs().getString("StatePrefs_cgmStatus", null)?.let { name -> EGVStatus.values().firstOrNull { it.name == name } }
        set(value) {
            prefs().edit().putString("StatePrefs_cgmStatus", value?.name).commit()
        }

    /** The last reading this watch has heard of, with its own time: for the watch face, and while nothing newer is there. */
    fun glucose(): GlucoseNow = synchronized(lock) { // else the number of one reading could stand there with the arrow of another
        val stored = cgmReading
        glucoseNow(
            mgdl = stored?.first?.toIntOrNull(), status = cgmStatus.takeIf { stored != null }, highLowIcon = null, arrow = readingArrow,
            at = stored?.second?.takeIf { it > NO_MOMENT }, unit = knownGlucoseUnit, statusText = null, session = null,
        )
    }

    /**
     * Keeps what the watch face shows. Both services call it: the one that listens to the phone, and the one that holds
     * the link to the pump itself.
     *
     * @return true when the pump's word about its clock has put the time of the last reading right, or when its arrow has
     * come, so that the watch face has to be drawn again
     */
    fun remember(message: Message, now: Instant = Instant.now()): Boolean = synchronized(lock) {
        when (message) {
            is CurrentBatteryAbstractResponse -> updatePumpBattery("${message.batteryPercent}", now)
            is ControlIQIOBResponse -> updatePumpIOB("${InsulinUnit.from1000To1(message.pumpDisplayedIOB)}", now)
            is CurrentEGVGuiDataResponse -> {
                cgmStatus = message.egvStatus
                storeReading("${message.cgmReading}", message.sentTime(), now)
                GlucoseTrace.record(context, glucose().at, message.cgmReading, message.egvStatus, now)
            }
            is HomeScreenMirrorResponse -> return takeArrow(message, now)
            is TimeSinceResetResponse -> return takePumpTime(message, now)
            is ApiVersionResponse -> {
                pumpApi = message.apiVersion
                PumpState.setPumpAPIVersion(message.apiVersion)
            }
        }
        return false
    }

    /**
     * The watch face is about to be asked to draw the glucose again. Android wants that no more than every five minutes on
     * average, and the pump sends the same reading many times over.
     *
     * @return false when nothing is different from the last time, and that was not long ago
     */
    fun isNewOnTheFace(now: Instant = Instant.now()): Boolean = synchronized(lock) {
        val g = glucose()
        val looks = listOf(g.text, g.at?.toEpochMilli(), g.trend, g.unit).joinToString("|")
        val before = get("faceAsked")
        val since = before?.let { Duration.between(it.second, now) }
        if (before?.first == looks && since != null && !since.isNegative && since < SAME_FACE_FOR) return false
        set("faceAsked", Pair(looks, now))
        return true
    }

    /** When this watch last heard a figure from the pump. Null when it never has. */
    val lastHeard: Instant?
        get() = listOfNotNull(pumpBattery?.second, pumpIOB?.second).maxOrNull()

    /** Which pump it is, as far as the watch has been told. Null before the first connection. */
    var pumpModel: KnownDeviceModel?
        get() = prefs().getString("StatePrefs_pumpModel", null)?.let { name -> KnownDeviceModel.values().firstOrNull { it.name == name } }
        set(value) {
            if (value != pumpModel) prefs().edit().putString("StatePrefs_pumpModel", value?.name).apply()
        }

    /** The unit the user has chosen on the phone, or null when the phone has not said so yet. */
    val knownGlucoseUnit: GlucoseUnit?
        get() = GlucoseUnit.fromName(prefs().getString("StatePrefs_glucoseUnit", null))
            ?: GlucoseUnit.fromName(prefs().getString("glucose-unit", null)) // WearPrefs, for a watch that holds the pump link itself

    var glucoseUnit: GlucoseUnit
        get() = knownGlucoseUnit ?: GlucoseUnit.MGDL
        set(value) {
            Timber.d("StatePrefs set glucoseUnit=$value")
            prefs().edit().putString("StatePrefs_glucoseUnit", value.name).apply()
        }

    override fun updateGlucoseUnit(unit: GlucoseUnit) {
        glucoseUnit = unit
    }

    private fun get(key: String): Pair<String, Instant>? {
        val s = prefs().getString("StatePrefs_${key}", "")
        val parts = s?.split(";;", limit = 2)
        if (parts == null || parts.size != 2) {
            return null
        }
        Timber.d("StatePrefs get $key=$parts")
        return Pair(parts[0], Instant.ofEpochMilli(parts[1].toLong()))
    }

    private fun set(key: String, pair: Pair<String, Instant>?) {
        pair?.let {
            Timber.d("StatePrefs set $key=$pair")
            val ok = prefs().edit().putString("StatePrefs_${key}", "${pair.first};;${pair.second.toEpochMilli()}").commit()
            Timber.d("StatePrefs reply $key=$pair: $ok")
        }
    }

    /**
     * The role of this device: PUMP_HOST (manages BT pump connection) or CLIENT (thin client).
     * Default: CLIENT for watch (backward compatibility).
     */
    fun deviceRole(): DeviceRole {
        val name = prefs().getString("device-role", null)
        return try {
            if (name != null) DeviceRole.valueOf(name) else DeviceRole.CLIENT
        } catch (_: IllegalArgumentException) {
            DeviceRole.CLIENT
        }
    }

    fun setDeviceRole(role: DeviceRole) {
        prefs().edit().putString("device-role", role.name).commit()
    }

    private fun prefs(): SharedPreferences {
        return context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
    }

    private companion object {
        val SAME_FACE_FOR: Duration = Duration.ofMinutes(4)

        /** The services and the activity write here, on threads of their own. */
        val lock = Any()

        const val CLOCK_SHOWN = "StatePrefs_pumpClockShown"
        const val CLOCK_AT = "StatePrefs_pumpClockAt"
        const val CLOCK_CONFIRMED = "StatePrefs_pumpClockConfirmed"
        const val READING_SENT = "StatePrefs_cgmReadingSent"
        const val READING_HEARD = "StatePrefs_cgmReadingHeard"
        const val READING_ARROW = "StatePrefs_cgmReadingArrow"
        const val PUMP_NAME = "StatePrefs_pumpName"

        /** In the place of the time of a reading for which the pump gave none. */
        val NO_MOMENT: Instant = Instant.EPOCH

        /** The pump counts from here, so this is what a time of zero looks like. */
        val NO_TIME: Instant = Dates.fromJan12008EpochSecondsToDate(0)
    }
}
