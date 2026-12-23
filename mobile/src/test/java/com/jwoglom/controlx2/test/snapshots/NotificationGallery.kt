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
import com.jwoglom.controlx2.pump.BOLUS_NOTIFICATION_ID
import com.jwoglom.controlx2.pump.BolusNotifier
import com.jwoglom.controlx2.pump.PumpNumbers
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.ChartBolus
import com.jwoglom.controlx2.pump.pumpNotification
import com.jwoglom.controlx2.pump.pumpNotificationContent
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
import com.jwoglom.controlx2.test.snapshots.NotificationShade.Form
import com.jwoglom.controlx2.util.UpdateAnswer
import com.jwoglom.controlx2.util.updateNotification
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import kotlin.math.exp

/**
 * Every notification of the app, as Android's shade draws it: closed, open, and over another app. They are made by the same code as on
 * the phone. The sheets are `src/test/snapshots/gallery/notify-<name>.png`.
 *
 * Record: `./gradlew :mobile:recordRoborazziDebug --tests "*NotificationGallery*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class NotificationGallery {
    private val now: Instant = Instant.ofEpochSecond(Instant.now().epochSecond / 3600 * 3600 + 31 * 60)
    private val app get() = NotificationShade(true).app

    @After
    fun cleanUp() {
        PhoneBolus.approval = null
    }

    // --- The pump -------------------------------------------------------------------------------------------------------------------

    /** Three hours that end at [last]. [gap]: the sensor was silent for a while. */
    private fun day(last: Int, peak: Int = 214, ago: Long = 3, gap: Boolean = false): CardChart {
        val end = now.epochSecond / 300 * 300
        val latest = end - ago / 5 * 300
        val readings = (0..36).map { i ->
            val t = i / 36.0
            val hill = (peak - 118) * exp(-((t - 0.36) / 0.17).let { it * it })
            val tail = (last - 118) * (if (t > 0.62) ((t - 0.62) / 0.38).let { it * it * (3 - 2 * it) } else 0.0)
            CgmDataPoint(end - (36 - i) * 300L, (118 + hill + tail + (i * 7 % 5) - 2).toFloat().coerceIn(READS_LOW.toFloat(), READS_HIGH.toFloat()))
        }.filter { it.timestamp <= latest && !(gap && it.timestamp in end - 5400..end - 3300) }
        return CardChart(end - 3 * 3600, end, readings, listOf(ChartBolus(end - 8700, 4.1, false), ChartBolus(end - 3000, 0.62, true)))
    }

    private fun glucose(reading: GlucoseReading, trend: GlucoseTrend?, ago: Long = 3, note: String? = null) =
        GlucoseNow(reading, trend, now.minusSeconds(ago * 60), GlucoseUnit.MMOL, note)

    private fun pump(
        glucose: GlucoseNow? = glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY), chart: CardChart? = day(130),
        connected: Boolean = true, numbers: PumpNumbers = PumpNumbers(1.85, 142, 72), heard: Instant? = now.minusSeconds(60), mobi: Boolean = false,
    ): () -> Notification = {
        Prefs(app).setPumpModelName(if (mobi) "Tandem Mobi" else "t:slim X2")
        Prefs(app).setGlucoseUnit(GlucoseUnit.MMOL)
        pumpNotification(app, pumpNotificationContent(app, connected, numbers, heard, glucose, chart, now))
    }

    private val noChart: CardChart? = null
    private val pumpStates: List<Pair<String, () -> Notification>> get() = listOf(
        "in range" to pump(),
        "high, rising fast" to pump(glucose(GlucoseReading.Value(238), GlucoseTrend.RISING_FAST, 1), day(238, 170), numbers = PumpNumbers(12.4, 34, 21)),
        "low" to pump(glucose(GlucoseReading.Value(65), GlucoseTrend.FALLING_SLOWLY, 0), day(64), numbers = PumpNumbers(0.35, 8, 6)),
        "below the scale" to pump(glucose(GlucoseReading.BelowScale, GlucoseTrend.FALLING_FAST), day(38)),
        "old reading, gap" to pump(glucose(GlucoseReading.Value(140), GlucoseTrend.STEADY, 27), day(140, ago = 27, gap = true)),
        "sensor starts" to pump(glucose(GlucoseReading.None, null, note = "Sensor starting up"), day(130, ago = 95)),
        "no sensor" to pump(null, noChart),
        "out of reach" to pump(glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY, 42), day(130, ago = 42), connected = false, heard = now.minusSeconds(2400)),
        "looking" to pump(null, noChart, connected = false, numbers = PumpNumbers(), heard = null),
        "just connected" to pump(null, noChart, numbers = PumpNumbers(), heard = null),
        "a Mobi" to pump(mobi = true),
    )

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

    private val bolusStates: List<Pair<String, () -> Notification>> get() = listOf(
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

    private fun question(units: Long, fromWatch: Boolean, byItself: Int = 0): () -> Notification = {
        PhoneBolus.approval = BolusApproval(InitiateBolusRequest(units, 7, 0, 0, 0, 0, 0, 0), fromWatch, byItself, 60, now.minusSeconds(13))
        BolusNotifier(app, now = { now }, isConnected = { true }).run { refresh(); stop() }
        PhoneBolus.approval = null
        last()
    }

    private val questions: List<Pair<String, () -> Notification>> get() = listOf(
        "question of the watch" to question(2000, true), "goes ahead by itself" to question(12350, true, 40), "from the phone" to question(4100, false),
    )

    private fun result(outcome: BolusOutcome) = bolus { BolusStage.Finished(order(4.1), 7, outcome) }
    private val results: List<Pair<String, () -> Notification>> get() = listOf(
        "delivered" to result(BolusOutcome.Delivered(4.1)),
        "stopped from the app" to result(BolusOutcome.StoppedEarly(1.2, BolusStatus.STOPPED_WIRELESS)),
        "cancelled" to result(BolusOutcome.NotGiven(NotGivenReason.CANCELLED)),
        "stopped by an alarm" to result(BolusOutcome.StoppedEarly(1.2, BolusStatus.STOPPED_ALARM)),
        "not known" to result(BolusOutcome.Unknown(false)),
        "refused" to result(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP)),
        "nothing sent" to { showBolusProblem(app, "Too late to approve", "The request had run out, so nothing was sent. Start again if you still need the bolus."); last() },
        "an update" to {
            app.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("u", "u", 3))
            updateNotification(app, "u", UpdateAnswer.Newer("ControlX2 1.0.0, release 4", ""), PendingIntent.getActivity(app, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE))
        },
    )

    // --- The sheets ----------------------------------------------------------------------------------------------------------------

    private fun sheet(name: String, states: List<Pair<String, () -> Notification>>, shade: NotificationShade, forms: List<Form>, perColumn: Int) {
        shade.set()
        val columns = states.chunked(perColumn).map { some ->
            shade.dark to some.flatMap { (label, make) ->
                val n = make()
                forms.map { form -> "$label, ${form.name.lowercase().replace('_', ' ')}" to shade.picture(n, form) }
            }
        }
        NotificationShade.sheet("notify-$name", columns)
    }

    private fun inBoth(name: String, states: List<Pair<String, () -> Notification>>, forms: List<Form>, perColumn: Int) {
        sheet("$name-dark", states, NotificationShade(true), forms, perColumn)
        sheet("$name-light", states, NotificationShade(false), forms, perColumn)
    }

    private val both = listOf(Form.CLOSED, Form.OPEN)
    private val all = listOf(Form.HEADS_UP, Form.CLOSED, Form.OPEN)

    @Test fun pumpCards() = inBoth("pump", pumpStates, both, 2)
    @Test fun bolusCards() = inBoth("bolus", bolusStates, both, 3)
    @Test fun questionCards() = inBoth("question", questions, all, 1)
    @Test fun resultCards() = inBoth("result", results, all, 2)

    /** The cards that matter most, where there is little room. */
    private val few get() = listOf(pumpStates[0], pumpStates[1], pumpStates[4], pumpStates[6], pumpStates[7], pumpStates[10], bolusStates[2], bolusStates[1], bolusStates[7], questions[0], questions[1], results[4])
    private fun narrow(name: String, shade: NotificationShade) = sheet(name, few, shade, all, 2)

    @Test fun small() = narrow("small-phone", NotificationShade(true, widthDp = 360))
    @Test fun large() = narrow("large-text", NotificationShade(true, fontScale = 1.3f))
    @Test fun veryLarge() = narrow("very-large-text", NotificationShade(false, fontScale = 1.6f))
    @Test fun smallAndLarge() = narrow("small-and-large", NotificationShade(false, widthDp = 360, fontScale = 1.6f))

}
