package com.jwoglom.controlx2.test.snapshots

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.pump.AutoBolus
import com.jwoglom.controlx2.pump.BOLUS_NOTIFICATION_ID
import com.jwoglom.controlx2.pump.BolusNotifier
import com.jwoglom.controlx2.pump.GapKind
import com.jwoglom.controlx2.pump.GapWorld
import com.jwoglom.controlx2.pump.PumpNumbers
import com.jwoglom.controlx2.pump.NightWords
import com.jwoglom.controlx2.pump.Trouble
import com.jwoglom.controlx2.pump.bedtimeNotification
import com.jwoglom.controlx2.pump.nightAlarmNotification
import com.jwoglom.controlx2.pump.stoppedNotification
import com.jwoglom.controlx2.pump.controlIqNotification
import com.jwoglom.controlx2.pump.dataGapNotification
import com.jwoglom.controlx2.pump.gapWords
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.ChartBolus
import com.jwoglom.controlx2.pump.cards.PumpLasts
import com.jwoglom.controlx2.pump.pumpNotification
import com.jwoglom.controlx2.pump.pumpNotificationContent
import com.jwoglom.controlx2.pump.rememberThatCardsAreDrawn
import com.jwoglom.controlx2.pump.showBolusProblem
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.READS_HIGH
import com.jwoglom.controlx2.shared.design.READS_LOW
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.ForecastLine
import com.jwoglom.controlx2.shared.forecast.Urgency
import com.jwoglom.controlx2.util.UpdateAnswer
import com.jwoglom.controlx2.util.updateNotification
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.Instant
import kotlin.math.exp

/** Every notification of the app in every state it knows, made by the same code as on the phone. For pictures and for tests. */
class NotificationStates {
    val now: Instant = Instant.ofEpochSecond(Instant.now().epochSecond / 3600 * 3600 + 31 * 60)
    private val app get() = NotificationShade(true).app

    init {
        rememberThatCardsAreDrawn(app)
        Prefs(app).setPumpSetupComplete(true)
    }

    // --- The pump -------------------------------------------------------------------------------------------------------------------

    /** Three hours that end at [last]. [gap]: the sensor was silent for a while. */
    private fun day(last: Int, peak: Int = 214, ago: Long = 3, gap: Boolean = false, start: Int = 118): CardChart {
        val end = now.epochSecond / 300 * 300
        val latest = end - ago / 5 * 300
        val readings = (0..36).map { i ->
            val t = i / 36.0
            val hill = (peak - 118) * exp(-((t - 0.36) / 0.17).let { it * it })
            val tail = (last - 118) * (if (t > 0.62) ((t - 0.62) / 0.38).let { it * it * (3 - 2 * it) } else 0.0)
            CgmDataPoint(end - (36 - i) * 300L, (118 + hill + tail + (start - 118) * (1 - t * 3).coerceAtLeast(0.0) + (i * 7 % 5) - 2).toFloat().coerceIn(READS_LOW.toFloat(), READS_HIGH.toFloat()))
        }.filter { it.timestamp <= latest && !(gap && it.timestamp in end - 5400..end - 3300) }
        return CardChart(end - 3 * 3600, end, readings, listOf(ChartBolus(end - 8700, 4.1, false), ChartBolus(end - 3000, 0.62, true)))
    }

    private fun glucose(reading: GlucoseReading, trend: GlucoseTrend?, ago: Long = 3, note: String? = null) =
        GlucoseNow(reading, trend, now.minusSeconds(ago * 60), GlucoseUnit.MMOL, note)

    /** The chart of [day], where the last two readings are those at [lastMinutesAgo] and five minutes before it, of the values given. */
    private fun dayWith(last: Int, before: Int, lastMinutesAgo: Long = 3): CardChart {
        val chart = day(last)
        val at = now.epochSecond - lastMinutesAgo * 60
        return chart.copy(readings = chart.readings.filter { it.timestamp < at - 600 } + listOf(CgmDataPoint(at - 300, before.toFloat()), CgmDataPoint(at, last.toFloat())))
    }

    private val days = PumpLasts(ForecastLine("~4 days"), ForecastLine("~3 days"))

    /** As when little is left of both. */
    private val hours = PumpLasts(ForecastLine("~14 h", Urgency.SOON), ForecastLine("~20 h", Urgency.SOON))
    private val nearlyNothing = PumpLasts(ForecastLine("~3 h", Urgency.TONIGHT), ForecastLine("charge now", Urgency.TONIGHT))

    private fun pump(
        glucose: GlucoseNow? = glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY), chart: CardChart? = day(130),
        connected: Boolean = true, numbers: PumpNumbers = PumpNumbers(1.85, 142, 72), heard: Instant? = now.minusSeconds(60), mobi: Boolean = false, unit: GlucoseUnit = GlucoseUnit.MMOL,
        lasts: PumpLasts = if (connected) days else PumpLasts(), trouble: Trouble? = null,
    ): () -> Notification = {
        Prefs(app).setPumpModelName(if (mobi) "Tandem Mobi" else "t:slim X2")
        Prefs(app).setGlucoseUnit(unit)
        pumpNotification(app, pumpNotificationContent(app, connected, numbers, heard, glucose?.copy(unit = unit), chart, now, lasts, trouble = trouble))
    }

    private val noChart: CardChart? = null
    val pumpStates: List<Pair<String, () -> Notification>> get() = listOf(
        "in range" to pump(),
        "high, rising fast" to pump(glucose(GlucoseReading.Value(238), GlucoseTrend.RISING_FAST, 1), day(238, 170), numbers = PumpNumbers(12.4, 34, 21), lasts = hours),
        "low" to pump(glucose(GlucoseReading.Value(65), GlucoseTrend.FALLING_SLOWLY, 0), day(64), numbers = PumpNumbers(0.35, 8, 6), lasts = nearlyNothing),
        "below the scale" to pump(glucose(GlucoseReading.BelowScale, GlucoseTrend.FALLING_FAST), day(38), lasts = PumpLasts()),
        "old reading, gap" to pump(glucose(GlucoseReading.Value(140), GlucoseTrend.STEADY, 27), day(140, ago = 27, gap = true)),
        "sensor starts" to pump(glucose(GlucoseReading.None, null, note = "Sensor starting up"), day(130, ago = 95)),
        "no sensor" to pump(null, noChart, lasts = PumpLasts(battery = ForecastLine("~1.5 days"))),
        "out of reach" to pump(glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY, 42), day(130, ago = 42), connected = false, heard = now.minusSeconds(2400)),
        "looking" to pump(null, noChart, connected = false, numbers = PumpNumbers(), heard = null),
        "just connected" to pump(null, noChart, numbers = PumpNumbers(), heard = null, lasts = PumpLasts()),
        "a Mobi" to pump(mobi = true),
        "a Mobi out of reach" to pump(glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY, 25), day(130, ago = 25), connected = false, heard = now.minusSeconds(1500), mobi = true),
        "old reading, little left" to pump(glucose(GlucoseReading.Value(140), GlucoseTrend.STEADY, 27), day(140, ago = 27), numbers = PumpNumbers(1.85, 8, 6), lasts = PumpLasts()),
        "high at the start, mg/dL" to pump(glucose(GlucoseReading.Value(178), GlucoseTrend.RISING, 1), day(178, start = 178), numbers = PumpNumbers(12.4, 8, 72), unit = GlucoseUnit.MGDL, lasts = PumpLasts(ForecastLine("~5 h", Urgency.TONIGHT), days.battery)),
        "silent for a while" to pump(heard = now.minusSeconds(1500)),
        "a time that is off" to pump(glucose(GlucoseReading.Value(130), GlucoseTrend.STEADY, -40)),
        "an empty cartridge" to pump(glucose(GlucoseReading.Value(268), GlucoseTrend.RISING, 2), day(268), numbers = PumpNumbers(0.0, 0, 55), lasts = PumpLasts(battery = ForecastLine("2+ weeks"))),
        "an alarm" to pump(trouble = occlusion),
        "insulin stopped" to pump(trouble = Trouble("Insulin is stopped")),
        "an alarm, old reading" to pump(glucose(GlucoseReading.Value(140), GlucoseTrend.STEADY, 27), day(140, ago = 27), trouble = occlusion),
        "an alarm, no sensor" to pump(null, noChart, trouble = Trouble("Pump too hot or too cold +1", "Insulin has stopped")),
        "with the change" to pump(glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY), dayWith(130, 124)),
        "falling, mg/dL" to pump(glucose(GlucoseReading.Value(142), GlucoseTrend.FALLING, 2), dayWith(142, 151, 2), unit = GlucoseUnit.MGDL),
    )
    private val occlusion get() = Trouble("Occlusion", "Insulin is blocked and has stopped")

    // --- The bolus -----------------------------------------------------------------------------------------------------------------

    private fun order(units: Double) = BolusOrder(BolusParameters(units, 0, 0), BolusCalcUnits.fromUser(units), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
    private fun last(): Notification = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(BOLUS_NOTIFICATION_ID)

    private fun bolus(connected: Boolean = true, model: String = "t:slim X2", stage: () -> BolusStage): () -> Notification = {
        Prefs(app).setPumpModelName(model)
        BolusNotifier(app, now = { now }, isConnected = { connected }).run { onStage(stage()); stop() }
        last()
    }

    private fun running(units: Double = 4.1, phase: BolusPhase = BolusPhase.DELIVERING, ago: Long = 52, refused: Boolean = false) =
        BolusStage.Running(order(units), 7, phase, now.minusSeconds(ago), refused)

    val bolusStates: List<Pair<String, () -> Notification>> get() = listOf(
        "sending" to bolus { BolusStage.Sending(order(4.1), 7, needsApproval = false, approved = true, since = now) },
        "getting ready" to bolus { running(phase = BolusPhase.PREPARING) },
        "delivering" to bolus { running() },
        "delivering, a Mobi" to bolus(model = "Tandem Mobi") { running(12.35) },
        "checking" to bolus { running(phase = BolusPhase.CHECKING) },
        "stopping" to bolus { BolusStage.Stopping(order(4.1), 7, now) },
        "not stopped" to bolus { running(refused = true) },
        "no answer" to bolus { BolusStage.Stopping(order(4.1), 7, now.minusSeconds(20)) },
        "out of reach" to bolus(connected = false) { running() },
    )

    private fun question(units: Long, fromWatch: Boolean, byItself: Int = 0, ago: Long = 13): () -> Notification = {
        PhoneBolus.approval = BolusApproval(InitiateBolusRequest(units, 7, 0, 0, 0, 0, 0, 0), fromWatch, byItself, if (byItself > 0) byItself + 30 else 60, now.minusSeconds(ago))
        BolusNotifier(app, now = { now }, isConnected = { true }).run { refresh(); stop() }
        PhoneBolus.approval = null
        last()
    }

    val questions: List<Pair<String, () -> Notification>> get() = listOf(
        "question of the watch" to question(2000, true), "goes ahead by itself" to question(12350, true, 40), "its time is up" to question(12350, true, 40, ago = 41),
        "from the phone" to question(4100, false),
    )

    private fun result(outcome: BolusOutcome, isWatched: Boolean = true): () -> Notification = {
        BolusNotifier(app, now = { now }, isConnected = { true }).run {
            if (isWatched) onStage(running())
            onStage(BolusStage.Finished(order(4.1), 7, outcome))
            stop()
        }
        last()
    }
    val results: List<Pair<String, () -> Notification>> get() = listOf(
        "delivered" to result(BolusOutcome.Delivered(4.1)),
        "delivered while away" to result(BolusOutcome.Delivered(12.35), isWatched = false),
        "stopped from the app" to result(BolusOutcome.StoppedEarly(1.2, BolusStatus.STOPPED_WIRELESS)),
        "cancelled" to result(BolusOutcome.NotGiven(NotGivenReason.CANCELLED)),
        "stopped by an alarm" to result(BolusOutcome.StoppedEarly(1.2, BolusStatus.STOPPED_ALARM)),
        "not known" to result(BolusOutcome.Unknown(false)),
        "stopped, how much is not known" to result(BolusOutcome.Unknown(true)),
        "outdated" to result(BolusOutcome.NotGiven(NotGivenReason.OUTDATED)),
        "refused" to result(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP)),
        "nothing sent" to { showBolusProblem(app, "Too late to approve", "The request had run out, so nothing was sent. Start again if you still need the bolus.", "Nothing was sent. Start again if needed."); last() },
        "an update" to {
            app.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("u", "u", 3))
            updateNotification(app, "u", UpdateAnswer.Newer("ControlX2 1.0.0, release 4", ""), PendingIntent.getActivity(app, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE))
        },
    )

    private fun gap(kind: GapKind, bluetoothOn: Boolean = true, controlIqOn: Boolean? = null, inTheWay: String? = null) =
        gapWords(kind, "12:51 am", GapWorld(isWatching = true, isConnected = kind == GapKind.READINGS, bluetoothOn = bluetoothOn, inTheWay = inTheWay), controlIqOn)

    /** The alerts for the night: the alarm, the notice by day, and the check at bedtime. */
    val nights: List<Pair<String, () -> Notification>> get() {
        fun alarm(title: String, text: String) = { nightAlarmNotification(app, NightWords(title, text), isSilent = true, asCard = true) }
        fun bedtime(title: String, text: String) = { bedtimeNotification(app, NightWords(title, text), Duration.ofHours(9), asCard = true) }
        return listOf(
            "alarm, the pump may be off" to alarm("The pump may be off", "Battery was 4 % at 1:40 am. Charge it now."),
            "alarm, insulin is stopped" to alarm("No insulin for 20 minutes", "Cartridge empty, since 2:58 am. Look at the pump."),
            "alarm, was stopped" to alarm("Insulin was stopped", "As last heard at 2:58 am. Look at the pump."),
            "by day" to { stoppedNotification(app, NightWords("No insulin for 20 minutes", "Since 2:41 pm. Start it again on the pump."), asCard = true) },
            "in the morning" to { stoppedNotification(app, NightWords("The pump may be off", "Battery was 4 % at 1:40 am. Charge it now."), asCard = true) },
            "bedtime, battery" to bedtime("Charge the pump before you sleep", "22 %, lasts until about 3 am"),
            "bedtime, cartridge" to bedtime("Change the cartridge before you sleep", "31 u, lasts until about 4 am"),
            "bedtime, both" to bedtime("Charge the pump, change the cartridge", "22 %, lasts until about 3 am. 31 u, lasts until about 4 am."),
            "plain, alarm" to { nightAlarmNotification(app, NightWords("The pump may be off", "Battery was 4 % at 1:40 am. Charge it now."), isSilent = true, asCard = false) },
        )
    }

    /** The two notices of the phone: that data has stopped, and that Control-IQ gave a bolus. */
    val notices: List<Pair<String, () -> Notification>> get() = listOf(
        "no contact" to { dataGapNotification(app, gap(GapKind.PUMP), asCard = true) },
        "no contact, Bluetooth off" to { dataGapNotification(app, gap(GapKind.PUMP, bluetoothOn = false), asCard = true) },
        "no contact, Tandem's app is there" to { dataGapNotification(app, gap(GapKind.PUMP, inTheWay = "t:connect"), asCard = true) },
        "no readings" to { dataGapNotification(app, gap(GapKind.READINGS), asCard = true) },
        "no readings, Control-IQ on" to { dataGapNotification(app, gap(GapKind.READINGS, controlIqOn = true), asCard = true) },
        "Control-IQ gave" to { controlIqNotification(app, AutoBolus(0.62, now, "Control-IQ gave 0.62 u"), clock = { "3:05 pm" }, asCard = true) },
        "Control-IQ gave, a larger one" to { controlIqNotification(app, AutoBolus(1.35, now, "Control-IQ gave 1.35 u"), clock = { "11:40 pm" }, asCard = true) },
    )
}
