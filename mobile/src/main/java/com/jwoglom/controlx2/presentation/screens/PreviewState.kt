package com.jwoglom.controlx2.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.sections.components.BasalDataPoint
import com.jwoglom.controlx2.presentation.screens.sections.components.BolusEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.CarbEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartPreviewData
import com.jwoglom.controlx2.presentation.screens.sections.components.ModeEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.TherapyMode
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.forecast.BolusRecord
import com.jwoglom.controlx2.shared.forecast.HourlyRecord
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Random
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.util.shortTime
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse

/** Fills the store with a calm, connected t:slim X2, for previews and picture tests. Made-up data. */
fun setUpPreviewState(ds: DataStore) {
    val now = Instant.now()
    ds.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_CONNECTED
    ds.pairingCodeMissing.value = false
    ds.linkState.value = null
    ds.setupDeviceName.value = "tslim X2 ***789"
    ds.setupDeviceModel.value = "X2"
    ds.pumpConnected.value = true
    ds.extendedBolus.value = null
    ds.pumpLastConnectionTimestamp.value = now.minusSeconds(120)
    ds.pumpLastMessageTimestamp.value = now.minusSeconds(8)
    ds.glucoseUnitPreference.value = GlucoseUnit.MMOL
    ds.cgmReading.value = 130
    ds.cgmReadingStatus.value = EGVStatus.VALID
    ds.cgmReadingTime.value = now.minusSeconds(130)
    ds.cgmDeltaArrow.value = "⬈"
    ds.cgmHighLowState.value = "IN_RANGE"
    ds.cgmStatusText.value = ""
    ds.cgmSessionState.value = CGMSessionState.ACTIVE
    ds.cgmSensorStarted.value = now.minus(Duration.ofHours(6 * 24 + 5))
    ds.cgmTransmitterStatus.value = "OK"
    ds.batteryPercent.value = 72
    ds.batteryCharging.value = false
    ds.iobUnits.value = 1.85
    ds.cartridgeRemainingUnits.value = 142
    ds.cartridgeRemainingEstimate.value = false
    ds.lastBolus.value = LastBolusStatusResponse(1, 76, 0, 4100, LastBolusStatusAbstractResponse.BolusStatus.COMPLETE.id(), 0, 0, 0, byteArrayOf(0, 0))
    ds.lastBolusAt.value = now.minusSeconds(80 * 60)
    ds.pumpTime.value = null
    ds.tempRateStarted.value = null
    ds.lastBolusStatus.value = "4.10u at ${shortTime(now.minusSeconds(80 * 60))}"
    ds.basalRate.value = "0.85u"
    ds.currentBasal.value = CurrentBasalStatusResponse(850, 850, 0)
    ds.basalStatus.value = BasalStatus.CONTROLIQ_INCREASED
    ds.controlIQMode.value = UserMode.NONE
    ds.controlIQStatus.value = "Increase"
    ds.controlIQEnabled.value = true
    ds.tempRateActive.value = false
    ds.notificationBundle.value = NotificationBundle()
    // The DataStore is a module-level singleton: without this, an error-state preview could leak its error
    // into the ones after it.
    ds.pumpCriticalError.value = null
}

/**
 * Made-up records of the last [days] days, for how long insulin and battery last: breakfast, lunch and a big dinner,
 * a little different every day, and a battery that falls by [drain] percent a day.
 */
fun previewRecords(days: Double = 9.0, drain: Double = 17.0, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): PumpRecords {
    val random = Random(4)
    val end = clockOf(now, zone)
    val hourly = mutableListOf<HourlyRecord>()
    val boluses = mutableListOf<BolusRecord>()
    var clock = end - (days * 86_400).toLong()
    var battery = 96.0
    var day = 0L
    var meals = emptyList<Pair<Long, Double>>()
    while (clock <= end) {
        val seq = clock / 900 * 20
        if (clock / 86_400 != day) {
            day = clock / 86_400
            val appetite = 1 + random.nextGaussian() * 0.16
            meals = listOf(7.6 to 4.2, 12.7 to 5.1, 19.2 to 9.0, 21.5 to 1.4).map { (at, units) ->
                day * 86_400 + ((at + random.nextGaussian() * 0.6) * 3600).toLong() to units * appetite * (1 + random.nextGaussian() * 0.2)
            }
        }
        hourly += HourlyRecord(seq, clock, (clock % 86_400) / 3600.0 * 0.85, 0.85, battery.roundToInt())
        meals.filter { it.first in clock until clock + 900 && it.first < end }
            .forEach { (at, units) -> boluses += BolusRecord(seq + 5, at, seq.toInt(), units) }
        battery -= drain / 96
        if (battery < 15) battery = 96.0
        clock += 900
    }
    return PumpRecords(hourly, boluses)
}

/** A made-up afternoon: lunch with a bolus, a rise and its correction, a walk, and an evening snack. */
fun previewDay(now: Long = Instant.now().epochSecond, hours: Int = 24): ChartPreviewData {
    fun ago(h: Double) = now - (h * 3600).toLong()
    val readings = (0..(hours * 12)).map { i ->
        val t = now - i * 300L - 130
        val h = i / 12.0 // hours ago
        fun meal(at: Double, size: Double, width: Double): Double {
            val since = at - h
            return if (since <= 0) 0.0 else size * (since / width) * exp(1 - since / width)
        }
        val base = 104 + 9 * sin(h * 1.3) + 4 * sin(h * 4.1 + 1)
        val value = base + meal(5.1, 118.0, 0.95) - meal(3.1, 62.0, 0.75) + meal(1.2, 44.0, 0.8) + meal(11.5, 90.0, 1.0) + meal(16.0, 60.0, 0.9)
        // The day ends at the reading of the store, 130 and rising slowly, so that the number, its arrow and its change say the same.
        val end = (-14.3 - 136.4 * h) * exp(-h / 0.5)
        CgmDataPoint(t, (value + end).roundToInt().coerceIn(42, 390).toFloat())
    }.reversed()
    return ChartPreviewData(
        cgmDataPoints = readings,
        bolusEvents = listOf(
            BolusEvent(ago(16.1), 3.2f, false, "FOOD"),
            BolusEvent(ago(11.6), 5.4f, false, "FOOD"),
            BolusEvent(ago(5.2), 4.1f, false, "FOOD"),
            BolusEvent(ago(4.0), 0.62f, true, "CORRECTION"),
            BolusEvent(ago(1.25), 1.5f, false, "FOOD"),
        ),
        carbEvents = listOf(CarbEvent(ago(16.1), 32), CarbEvent(ago(11.6), 54), CarbEvent(ago(5.2), 45), CarbEvent(ago(1.25), 15)),
        basalDataPoints = listOf(
            BasalDataPoint(ago(25.0), 0.75f, false, null),
            BasalDataPoint(ago(18.0), 0.85f, false, null),
            BasalDataPoint(ago(9.0), 0.80f, false, null),
            BasalDataPoint(ago(5.6), 0.85f, false, null),
            BasalDataPoint(ago(4.6), 1.35f, false, null),
            BasalDataPoint(ago(3.7), 1.10f, false, null),
            BasalDataPoint(ago(3.1), 0.40f, false, null),
            BasalDataPoint(ago(2.7), 0.0f, false, null),
            BasalDataPoint(ago(2.2), 0.55f, false, null),
            BasalDataPoint(ago(1.7), 0.85f, false, null),
            BasalDataPoint(ago(0.5), 1.05f, false, null),
        ),
        modeEvents = listOf(
            ModeEvent(ago(17.5), TherapyMode.SLEEP, null),
            ModeEvent(ago(13.0), TherapyMode.STANDARD, null),
            ModeEvent(ago(3.4), TherapyMode.EXERCISE, null),
            ModeEvent(ago(2.5), TherapyMode.STANDARD, null),
        ),
        currentTimeSeconds = now,
        pumpRecords = previewRecords(now = Instant.ofEpochSecond(now)),
    )
}

/** The app's theme and background, for previews and picture tests. */
@Composable
fun CxPreview(dark: Boolean = true, content: @Composable () -> Unit) {
    ControlX2Theme(darkTheme = dark) {
        Box(Modifier.fillMaxSize().background(Cx.colors.background)) { content() }
    }
}

/** The whole app after setup, with every action wired to nothing. */
@Composable
internal fun LandingForPreview(
    section: LandingSection = LandingSection.DASHBOARD,
    sheet: BottomScaffoldState = BottomScaffoldState.NONE,
    chart: ChartPreviewData? = null,
    bolus: BolusSession = PhoneBolus.session,
) {
    Landing(
        sendMessage = { _, _ -> },
        sendPumpCommands = { _, _ -> },
        sectionState = section,
        _bottomScaffoldState = sheet,
        chartPreview = chart,
        bolus = bolus,
    )
}

@Preview
@Composable
internal fun LandingDefaultPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LandingForPreview(chart = previewDay())
}

@Preview
@Composable
fun BolusPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LandingForPreview(sheet = BottomScaffoldState.BOLUS_WINDOW)
}

@Preview
@Composable
fun TempRatePreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LandingForPreview(section = LandingSection.ACTIONS, sheet = BottomScaffoldState.TEMP_RATE_WINDOW)
}

@Preview
@Composable
internal fun LandingDebugPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LandingForPreview(section = LandingSection.DEBUG)
}

@Preview
@Composable
internal fun LandingSettingsPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LandingForPreview(section = LandingSection.SETTINGS)
}
