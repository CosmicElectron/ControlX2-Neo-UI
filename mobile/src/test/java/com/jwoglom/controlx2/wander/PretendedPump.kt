package com.jwoglom.controlx2.wander

import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.request.control.*
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.*
import com.jwoglom.pumpx2.pump.messages.response.control.*
import com.jwoglom.pumpx2.pump.messages.response.controlStream.DetectingCartridgeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.ExitFillTubingModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillTubingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.*
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Random

/**
 * A pump that keeps a state of its own and answers what it is asked, for tests that use the whole app. It knows nothing
 * of the app: messages go in, messages come out. Made-up values.
 *
 * @param seconds the time of the test's clock, for what goes on by itself, such as a bolus
 */
internal class PretendedPump(private val random: Random, private val seconds: () -> Long) {
    // What it has
    var iob = 1850L
    var cartridge = 142
    var battery = 72
    var charging = false
    var glucose = 130
    var glucoseStatus = 1
    var readingAge = 100L
    var maxBolus = 10_000
    var maxBasal = 3_000L
    var mode = 0
    var suspended = false
    var tempRate: Triple<Int, Long, Long>? = null // percent, pump time of its start, seconds
    var alerts: BigInteger = BigInteger.ZERO
    var alarms: BigInteger = BigInteger.ZERO
    var reminders: BigInteger = BigInteger.ZERO
    var cgmAlerts = 0L
    var sleep = SleepSchedule(1, 127, 23 * 60, 7 * 60)
    var globals = PumpGlobalsResponse(1, 500, 2000, 0, 0, 0, 1, 1, 2, 2, 0, 0)
    var weight = 170
    var dailyInsulin = 45
    var controlIq = true
    var clockAhead = 0L
    var loadState = 0
    val profiles = FakeProfilePump()

    // The bolus
    class Running(val id: Int, val volume: Long, val source: Int, val began: Long, val at: Long)
    class Over(val id: Int, val asked: Long, val given: Long, val source: Int, val status: Int, val at: Long)

    var running: Running? = null
    var last = Over(100, 4100, 4100, 8, 3, pumpTime() - 7200)
    private var nextId = 101

    /** The id of a permission that has been given and neither used nor handed back. */
    var permission: Int? = null

    fun pumpTime(at: Instant = Instant.now()): Long =
        LocalDateTime.ofInstant(at, ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH + clockAhead

    fun startOwnBolus(volume: Long, source: Int = 1) {
        if (running != null) return
        running = Running(nextId++, volume, source, seconds(), pumpTime())
    }

    fun endBolus(share: Double = 1.0, status: Int = if (share == 1.0) 3 else 0) {
        val r = running ?: return
        val given = (r.volume * share).toLong()
        last = Over(r.id, r.volume, given, r.source, status, pumpTime())
        iob += given
        cartridge = (cartridge - given / 1000).toInt().coerceAtLeast(0)
        running = null
    }

    /** A bolus goes on by itself: 20 seconds for one of a unit. */
    fun live() {
        running?.let { if (seconds() - it.began > 4 + it.volume / 50) endBolus() }
        tempRate?.let { if (pumpTime() > it.second + it.third) tempRate = null }
    }

    private val basal get() = if (suspended) 0L else 850L * (tempRate?.first ?: 100) / 100

    /** What it says to [m]. Null when it does not know the question. [refuses]: it says no to a change. */
    fun answer(m: Message, refuses: Boolean = false): List<Message>? {
        live()
        val no = if (refuses) 1 else 0
        fun taken(answer: Message, change: () -> Unit): List<Message> {
            if (!refuses) change()
            return listOf(answer)
        }
        return when (m) {
            is ApiVersionRequest -> listOf(ApiVersionResponse(2, 5))
            is TimeSinceResetRequest -> listOf(TimeSinceResetResponse(pumpTime(), 500_000))
            is CurrentBatteryV1Request -> listOf(CurrentBatteryV1Response(battery, battery))
            is CurrentBatteryV2Request -> listOf(CurrentBatteryV2Response(battery, battery, if (charging) 1 else 0, 0, 0, 0, 0))
            is ControlIQIOBRequest -> listOf(ControlIQIOBResponse(iob, 3600, iob, iob, 1))
            is InsulinStatusRequest -> listOf(InsulinStatusResponse(cartridge, if (cartridge >= 60) 1 else 0, 20))
            is CurrentBasalStatusRequest -> listOf(CurrentBasalStatusResponse(850, basal, if (tempRate != null) 2 else 0))
            is TempRateRequest -> listOf(tempRate?.let { TempRateResponse(true, it.first, it.second, it.third) } ?: TempRateResponse(false, 0, 0, 0))
            is CurrentEGVGuiDataRequest -> listOf(CurrentEGVGuiDataResponse(pumpTime() - readingAge, glucose, glucoseStatus, 2))
            is CGMStatusRequest -> listOf(CGMStatusResponse(1, 0, pumpTime() - 6 * 86_400, 2))
            is ControlIQInfoV1Request -> listOf(ControlIQInfoV1Response(controlIq, weight, 1, dailyInsulin, mode, 0, 0, 0, 1))
            is ControlIQInfoV2Request -> listOf(ControlIQInfoV2Response(controlIq, weight, 1, dailyInsulin, mode, 0, 0, 0, 1, 0, 0, 0))
            is ControlIQSleepScheduleRequest -> SleepSchedule(0, 0, 0, 0).let { listOf(ControlIQSleepScheduleResponse(sleep, it, it, it)) }
            is GlobalMaxBolusSettingsRequest -> listOf(GlobalMaxBolusSettingsResponse(maxBolus, 10_000))
            is BasalLimitSettingsRequest -> listOf(BasalLimitSettingsResponse(maxBasal, 3_000))
            is PumpGlobalsRequest -> listOf(globals)
            is GetSavedG7PairingCodeRequest -> listOf(GetSavedG7PairingCodeResponse(1234))
            is LoadStatusRequest -> listOf(LoadStatusResponse(loadState != 0, loadState, 1))
            is HistoryLogStatusRequest -> listOf(HistoryLogStatusResponse(5000, 1, 5000))
            is AlertStatusRequest -> listOf(AlertStatusResponse(alerts))
            is AlarmStatusRequest -> listOf(AlarmStatusResponse(alarms))
            is ReminderStatusRequest -> listOf(ReminderStatusResponse(reminders))
            is HighestAamRequest -> listOf(HighestAamResponse(0, 0, ByteArray(3)))
            is CGMAlertStatusRequest -> listOf(CGMAlertStatusResponse(cgmAlerts))
            is HomeScreenMirrorRequest -> listOf(
                HomeScreenMirrorResponse(
                    3, 200, 200, 200, if (running == null) 200 else 0,
                    when { suspended -> 4; tempRate?.first == 0 -> 3; tempRate != null -> 2; else -> 6 },
                    if (controlIq) 2 else 200, cartridge >= 60, true,
                )
            )

            is LastBolusStatusRequest -> last.run { listOf(LastBolusStatusResponse(1, id, at, given, status, source, 1, 0, byteArrayOf(0, 0))) }
            is LastBolusStatusV2Request -> last.run { listOf(LastBolusStatusV2Response(1, id, at, given, status, source, 1, 0, asked)) }
            is CurrentBolusStatusRequest -> listOf(
                running?.run { CurrentBolusStatusResponse(if (seconds() - began < 3) 2 else 1, id, at, volume, source, 1) } ?: CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0)
            )
            is LastBGRequest -> listOf(LastBGResponse(pumpTime() - 4000, 118, 1))
            is BolusCalcDataSnapshotRequest -> listOf(
                BolusCalcDataSnapshotResponse(false, 0, iob, cartridge, 110, 54, true, 12_000, maxBolus, 0, false, false, true)
            )

            is BolusPermissionRequest -> when {
                refuses || running != null || suspended -> listOf(BolusPermissionResponse(1, 0, 1))
                else -> listOf(BolusPermissionResponse(0, nextId, 0).also { permission = nextId++ })
            }
            is BolusPermissionReleaseRequest -> {
                permission = null
                listOf(BolusPermissionReleaseResponse(0))
            }
            is InitiateBolusRequest -> when {
                refuses || running != null || permission != m.bolusID -> listOf(InitiateBolusResponse(1, m.bolusID, 1)).also { permission = null }
                else -> {
                    permission = null
                    running = Running(m.bolusID, m.totalVolume, 8, seconds(), pumpTime())
                    listOf(InitiateBolusResponse(0, m.bolusID, 0))
                }
            }
            is CancelBolusRequest -> {
                val stops = running?.id == m.bolusId && !refuses
                if (stops) endBolus(0.4, 4)
                listOf(CancelBolusResponse(if (stops) 0 else 1, m.bolusId, if (stops) 0 else 2))
            }

            is SuspendPumpingRequest -> taken(SuspendPumpingResponse(no)) { suspended = true; tempRate = null }
            is ResumePumpingRequest -> taken(ResumePumpingResponse(no)) { suspended = false }
            is SetTempRateRequest -> taken(SetTempRateResponse(byteArrayOf(no.toByte(), 7, 0, 0))) { tempRate = Triple(m.percent, pumpTime(), m.minutes * 60L) }
            is StopTempRateRequest -> taken(StopTempRateResponse(no, 7)) { tempRate = null }
            is SetModesRequest -> taken(SetModesResponse(no)) {
                mode = when (m.command) {
                    SetModesRequest.ModeCommand.SLEEP_MODE_ON -> 1
                    SetModesRequest.ModeCommand.EXERCISE_MODE_ON -> 2
                    else -> 0
                }
            }
            is SetMaxBolusLimitRequest -> taken(SetMaxBolusLimitResponse(no)) { maxBolus = m.maxBolusMilliunits }
            is SetMaxBasalLimitRequest -> taken(SetMaxBasalLimitResponse(no)) { maxBasal = m.maxHourlyBasalMilliunits }
            is ChangeControlIQSettingsRequest -> taken(ChangeControlIQSettingsResponse(byteArrayOf(no.toByte(), 0, 0))) {
                controlIq = m.isEnabled; weight = m.weightLbs; dailyInsulin = m.totalDailyInsulinUnits
            }
            is SetSleepScheduleRequest -> taken(SetSleepScheduleResponse(no)) { sleep = m.sleepSchedule }
            is ChangeTimeDateRequest -> taken(ChangeTimeDateResponse(no)) { clockAhead += m.tandemEpochTime - pumpTime() }
            is DismissNotificationRequest -> taken(DismissNotificationResponse(no)) { alerts = BigInteger.ZERO; alarms = BigInteger.ZERO; reminders = BigInteger.ZERO }
            is SetQuickBolusSettingsRequest -> listOf(SetQuickBolusSettingsResponse(byteArrayOf(no.toByte())))
            is PlaySoundRequest -> listOf(PlaySoundResponse(byteArrayOf(no.toByte())))
            is SetActiveIDPRequest -> taken(SetActiveIDPResponse(no)) { profiles.activate(m.idpId) }

            is EnterChangeCartridgeModeRequest -> if (refuses) listOf(EnterChangeCartridgeModeResponse(1)) else {
                loadState = 1
                listOf(EnterChangeCartridgeModeResponse(0), EnterChangeCartridgeModeStateStreamResponse(1), EnterChangeCartridgeModeStateStreamResponse(2))
            }
            is ExitChangeCartridgeModeRequest -> if (refuses) listOf(ExitChangeCartridgeModeResponse(1)) else {
                cartridge = 200
                listOf(ExitChangeCartridgeModeResponse(0)) + listOf(0, 40, 100).map { DetectingCartridgeStateStreamResponse(it) }
            }
            is EnterFillTubingModeRequest -> listOf(EnterFillTubingModeResponse(no), FillTubingStateStreamResponse(byteArrayOf(1)), FillTubingStateStreamResponse(byteArrayOf(0)))
            is ExitFillTubingModeRequest -> listOf(ExitFillTubingModeResponse(no), ExitFillTubingModeStateStreamResponse(0))
            is FillCannulaRequest -> if (refuses) listOf(FillCannulaResponse(1)) else {
                loadState = 0
                listOf(FillCannulaResponse(0), FillCannulaStateStreamResponse(2))
            }

            else -> profiles.answer(m)?.let(::listOf) ?: plain(m, no)?.let(::listOf)
        }
    }

    /** For everything else: the answer's class with [status] in every number. A yes or no is all most answers have. */
    private fun plain(m: Message, status: Int): Message? = m.responseClass.constructors
        .filter { c -> c.parameterCount > 0 && c.parameterTypes.all { it == Int::class.java || it == Long::class.java || it == Boolean::class.java } }
        .minByOrNull { it.parameterCount }
        ?.let { c ->
            c.newInstance(*c.parameterTypes.mapIndexed { i, t ->
                val value = if (i == 0) status else 0
                when (t) { Int::class.java -> value; Long::class.java -> value.toLong(); else -> value != 0 }
            }.toTypedArray()) as Message
        }

    /** Something happens on the pump that nobody did in the app. Says what. */
    fun surprise(): String = when (random.nextInt(14)) {
        0 -> "alarm".also { alarms = BigInteger.ONE.shiftLeft(listOf(0, 2, 3, 8, 10, 18).random(random)) }
        1 -> "alert".also { alerts = alerts.setBit(random.nextInt(40)) }
        2 -> "reminder".also { reminders = BigInteger.ONE.shiftLeft(random.nextInt(14)) }
        3, 4 -> "alarms cleared".also { alerts = BigInteger.ZERO; alarms = BigInteger.ZERO; reminders = BigInteger.ZERO; cgmAlerts = 0 }
        5 -> "a bolus of its own".also { startOwnBolus(500L + random.nextInt(4000)) }
        6 -> "the bolus is stopped on it".also { endBolus(0.3) }
        7 -> "the maximum bolus changes".also { maxBolus = listOf(1_000, 10_000, 25_000).random(random) }
        8 -> "the reading changes".also { glucose = listOf(39, 65, 130, 210, 401).random(random); glucoseStatus = when (glucose) { 39 -> 2; 401 -> 3; else -> 1 }; readingAge = listOf(10L, 200L, 1500L).random(random) }
        9 -> "no reading".also { glucoseStatus = listOf(0, 1, 4).random(random) }
        10 -> "insulin is stopped or started".also { suspended = !suspended }
        11 -> "another profile".also { profiles.activate(random.nextInt(2)) }
        12 -> "cartridge and battery change".also { cartridge = listOf(0, 3, 45, 142, 300).random(random); battery = listOf(3, 25, 72, 100).random(random); charging = random.nextBoolean() }
        else -> "a temp rate".also { tempRate = if (tempRate == null) Triple(listOf(0, 50, 180).random(random), pumpTime() - 300, 3600) else null }
    }

    private fun <T> List<T>.random(r: Random): T = this[r.nextInt(size)]
}
