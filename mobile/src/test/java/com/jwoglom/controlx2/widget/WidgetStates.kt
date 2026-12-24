package com.jwoglom.controlx2.widget

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.pump.PumpNumbers
import com.jwoglom.controlx2.pump.Trouble
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.ChartBolus
import com.jwoglom.controlx2.pump.cards.PumpLasts
import com.jwoglom.controlx2.pump.PumpNotificationContent
import com.jwoglom.controlx2.pump.pumpNotificationContent
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.READS_HIGH
import com.jwoglom.controlx2.shared.design.READS_LOW
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.snapshots.NotificationShade
import java.time.Instant
import kotlin.math.exp
import kotlin.math.roundToInt

/** Every state the widget knows, made from the same content as the notification of the pump. For pictures and for tests. */
internal class WidgetStates {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    val now: Instant = Instant.ofEpochSecond(Instant.now().epochSecond / 3600 * 3600 + 31 * 60)

    /** Three hours that end at the last reading. */
    private fun day(last: Int, peak: Int = 214, ago: Long = 3, gap: Boolean = false, start: Int = 118): CardChart {
        val end = now.epochSecond / 300 * 300
        val latest = end - ago / 5 * 300
        val readings = (0..36).map { i ->
            val t = i / 36.0
            val hill = (peak - 118) * exp(-((t - 0.36) / 0.17).let { it * it })
            val tail = (last - 118) * (if (t > 0.62) ((t - 0.62) / 0.38).let { it * it * (3 - 2 * it) } else 0.0)
            CgmDataPoint(end - (36 - i) * 300L, (118 + hill + tail + (start - 118) * (1 - t * 3).coerceAtLeast(0.0) + (i * 7 % 5) - 2).toFloat().coerceIn(READS_LOW.toFloat(), READS_HIGH.toFloat()))
        }.filter { it.timestamp <= latest && !(gap && it.timestamp in end - 5400..end - 3300) }
            // The last of them is the reading that stands as the number, and the others lie five minutes apart before it.
            .map { it.copy(timestamp = it.timestamp - latest + now.epochSecond - ago * 60) }
        return CardChart(end - 3 * 3600, end, readings, listOf(ChartBolus(end - 8700, 4.1, false), ChartBolus(end - 3000, 0.62, true)))
    }

    private fun glucose(reading: GlucoseReading, trend: GlucoseTrend?, ago: Long = 3, note: String? = null) =
        GlucoseNow(reading, trend, now.minusSeconds(ago * 60), GlucoseUnit.MMOL, note)

    private fun face(
        glucose: GlucoseNow? = glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY), chart: CardChart? = day(130), connected: Boolean = true,
        numbers: PumpNumbers = PumpNumbers(1.85, 142, 72), heard: Instant? = now.minusSeconds(60), unit: GlucoseUnit = GlucoseUnit.MMOL, trouble: Trouble? = null,
        link: LinkState? = null,
    ): WidgetFace {
        Prefs(app).setPumpModelName("t:slim X2")
        Prefs(app).setGlucoseUnit(unit)
        Prefs(app).setPumpSetupComplete(true)
        val content = pumpNotificationContent(app, connected, numbers, heard, glucose?.copy(unit = unit), chart, now, PumpLasts(), link = link, trouble = trouble)
        last = content
        return widgetFace(content.card, content.chart, content.unit)
    }

    /** The content of the notification that the last of them was made from. Null for the states of the widget alone. */
    var last: PumpNotificationContent? = null
        private set

    fun forget() { last = null }

    private val none: CardChart? = null
    private val occlusion get() = Trouble("Occlusion", "Insulin is blocked and has stopped")

    /** The readings. */
    val readings: List<Pair<String, () -> WidgetFace>> get() = listOf(
        "in range" to { face() },
        "high, rising fast" to { face(glucose(GlucoseReading.Value(238), GlucoseTrend.RISING_FAST, 1), day(238, 170, ago = 1), numbers = PumpNumbers(12.4, 34, 21)) },
        "low, falling" to { face(glucose(GlucoseReading.Value(65), GlucoseTrend.FALLING_SLOWLY, 0), day(64, ago = 0), numbers = PumpNumbers(0.35, 8, 6)) },
        "LOW, below the scale" to { face(glucose(GlucoseReading.BelowScale, GlucoseTrend.FALLING_FAST), day(38)) },
        "HIGH, above the scale" to { face(glucose(GlucoseReading.AboveScale, GlucoseTrend.RISING_FAST), day(400, 400)) },
        "mg/dL" to { face(glucose(GlucoseReading.Value(178), GlucoseTrend.RISING, 1), day(178, ago = 1, start = 178), unit = GlucoseUnit.MGDL) },
        "old reading" to { face(glucose(GlucoseReading.Value(140), GlucoseTrend.STEADY, 27), day(140, ago = 27, gap = true)) },
        "a time that is off" to { face(glucose(GlucoseReading.Value(130), GlucoseTrend.STEADY, -40)) },
        "no steady arrow" to { face(glucose(GlucoseReading.Value(101), null, 4), day(101, ago = 4)) },
        "pump numbers old" to { face(heard = now.minusSeconds(1500)) },
        "no sensor" to { face(null, none) },
        "sensor starts" to { face(glucose(GlucoseReading.None, null, note = "Sensor starting up"), day(130, ago = 95)) },
        "no insulin on board" to { face(numbers = PumpNumbers(null, 142, 72)) },
    )

    /** Words in place of numbers, and the alarms. */
    val notices: List<Pair<String, () -> WidgetFace>> get() = listOf(
        "an alarm" to { face(trouble = occlusion) },
        "an alarm, old reading" to { face(glucose(GlucoseReading.Value(140), GlucoseTrend.STEADY, 27), day(140, ago = 27), trouble = occlusion) },
        "an alarm, no sensor" to { face(null, none, trouble = Trouble("Pump too hot or too cold +1", "Insulin has stopped")) },
        "insulin stopped" to { face(trouble = Trouble("Insulin is stopped")) },
        "out of reach" to { face(glucose(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY, 42), day(130, ago = 42), connected = false, heard = now.minusSeconds(2400)) },
        "looking for the pump" to { face(null, none, connected = false, numbers = PumpNumbers(), heard = null) },
        "just connected" to { face(null, none, numbers = PumpNumbers(), heard = null) },
        "Bluetooth is off" to { face(null, none, connected = false, link = LinkState.BLUETOOTH_OFF, heard = now.minusSeconds(2400)) },
        "pair again" to { face(null, none, connected = false, link = LinkState.CODE_REFUSED, heard = null, numbers = PumpNumbers()) },
        "no reading yet (after a restart)" to { waitingFace() },
        "the app has ended" to { stoppedFace() },
    )

    val all: List<Pair<String, () -> WidgetFace>> get() = readings + notices
}

/** The room that real launchers give a widget, measured on a phone or worked out from the grid of its launcher. */
internal enum class Room(val cells: String, val widthDp: Float, val heightDp: Float) {
    PIXEL_2X1("Pixel 2 x 1", 172f, 104f), PIXEL_3X1("Pixel 3 x 1", 267f, 104f), PIXEL_4X1("Pixel 4 x 1", 362f, 104f),
    PIXEL_2X2("Pixel 2 x 2", 172f, 224f), PIXEL_4X2("Pixel 4 x 2", 362f, 224f), PIXEL_4X3("Pixel 4 x 3", 362f, 344f),
    SAMSUNG_2X1("Samsung 2 x 1", 160f, 78f), SAMSUNG_4X1("Samsung 4 x 1", 328f, 78f), SAMSUNG_2X2("Samsung 2 x 2", 160f, 170f), SAMSUNG_4X2("Samsung 4 x 2", 328f, 170f),
    FIVE_COLUMNS("five columns, 2 x 1", 132f, 88f), SMALLEST("the smallest", 110f, 50f),
    SIDEWAYS_2X1("on its side, 2 x 1", 281f, 60f), SIDEWAYS_4X1("on its side, 4 x 1", 580f, 60f), SIDEWAYS_4X2("on its side, 4 x 2", 580f, 136f);

    val size: SizeF get() = SizeF(widthDp, heightDp)
}

/** The widget as a launcher draws it: in the room it has, on a backdrop. */
internal class WidgetShade(val dark: Boolean, val fontScale: Float = 1f) {
    private val shade = NotificationShade(dark, 411, fontScale)
    val app: Application get() = shade.app

    fun set() = shade.set()

    fun view(views: RemoteViews, widthDp: Float, heightDp: Float): FrameLayout {
        val density = app.resources.displayMetrics.density
        val parent = FrameLayout(app)
        parent.addView(views.apply(app, parent))
        parent.measure(View.MeasureSpec.makeMeasureSpec((widthDp * density).roundToInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((heightDp * density).roundToInt(), View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return parent
    }

    fun picture(face: WidgetFace, room: Room): Bitmap = picture(widgetViews(app, face, room.size), room.widthDp, room.heightDp)

    /** @param ground what is behind it, the wallpaper of a phone or nothing */
    fun picture(views: RemoteViews, widthDp: Float, heightDp: Float, ground: Int = if (dark) 0xFF1D2B3D.toInt() else 0xFFC9D6EA.toInt(), marginDp: Int = 6): Bitmap {
        val view = view(views, widthDp, heightDp)
        val margin = (marginDp * app.resources.displayMetrics.density).roundToInt()
        val bitmap = Bitmap.createBitmap(view.width + 2 * margin, view.height + 2 * margin, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(ground)
        canvas.translate(margin.toFloat(), margin.toFloat())
        view.draw(canvas)
        return bitmap
    }
}
