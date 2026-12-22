package com.jwoglom.controlx2.util

import android.content.Context
import android.content.SharedPreferences
import com.jwoglom.controlx2.clientcomm.ClientConnectionState
import com.jwoglom.controlx2.clientcomm.ClientStateStore
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.glucoseNow
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import timber.log.Timber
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

    /**
     * @param timestamp the pump's own clock face, as if it were UTC. That is how clientcomm passes it on. In a zone east
     * of Greenwich it lies hours ahead, and a reading stored with it would look new for just as long.
     */
    override fun updateCgmReading(value: String, timestamp: Instant) {
        cgmReading = Pair(value, pumpTimeToLocalTz(timestamp))
    }

    /** What the pump thought of [cgmReading]: a sensor off its scale sends a state and no useful number. */
    var cgmStatus: EGVStatus?
        get() = prefs().getString("StatePrefs_cgmStatus", null)?.let { name -> EGVStatus.values().firstOrNull { it.name == name } }
        set(value) {
            prefs().edit().putString("StatePrefs_cgmStatus", value?.name).commit()
        }

    /** The last reading this watch has heard of, with its own time: for the watch face, and while nothing newer is there. */
    fun glucose(): GlucoseNow {
        val stored = cgmReading
        return glucoseNow(
            mgdl = stored?.first?.toIntOrNull(), status = cgmStatus.takeIf { stored != null }, highLowIcon = null, arrow = null,
            at = stored?.second, unit = knownGlucoseUnit, statusText = null, session = null,
        )
    }

    /**
     * Keeps what the watch face shows. Both services call it: the one that listens to the phone, and the one that holds
     * the link to the pump itself.
     */
    fun remember(message: Message) {
        when (message) {
            is CurrentBatteryAbstractResponse -> updatePumpBattery("${message.batteryPercent}", Instant.now())
            is ControlIQIOBResponse -> updatePumpIOB("${InsulinUnit.from1000To1(message.pumpDisplayedIOB)}", Instant.now())
            is CurrentEGVGuiDataResponse -> {
                cgmStatus = message.egvStatus
                updateCgmReading("${message.cgmReading}", Dates.fromJan12008EpochSecondsToDate(message.bgReadingTimestampSeconds))
            }
        }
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
}
