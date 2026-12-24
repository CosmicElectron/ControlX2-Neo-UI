package com.jwoglom.controlx2.pump.cards

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.pump.PumpNumbers
import com.jwoglom.controlx2.pump.Trouble
import com.jwoglom.controlx2.pump.cardChart
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import com.jwoglom.controlx2.shared.design.GlucoseChange
import com.jwoglom.controlx2.shared.design.glucoseChange
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.ForecastLine
import com.jwoglom.controlx2.shared.forecast.Urgency
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.controlx2.testutil.NotificationButtons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** What the cards of the notifications say, and when they stop saying it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text is measured
@Config(sdk = [35])
class NotificationCardsTest {
    private val now: Instant = Instant.parse("2026-12-22T06:32:00Z")
    private fun glucose(reading: GlucoseReading = GlucoseReading.Value(130), minutesAgo: Long? = 3, note: String? = null) =
        GlucoseNow(reading, GlucoseTrend.RISING_SLOWLY, minutesAgo?.let { now.minusSeconds(it * 60) }, GlucoseUnit.MMOL, note)

    private val lasts = PumpLasts(ForecastLine("~14 h", Urgency.SOON), ForecastLine("~3 days"))
    private fun card(
        glucose: GlucoseNow? = glucose(), connected: Boolean = true, numbers: PumpNumbers = PumpNumbers(1.85, 142, 72), heard: Long? = 1, hasReadings: Boolean = true, lasts: PumpLasts = this.lasts,
    ) = pumpCard(connected, numbers, heard?.let { now.minusSeconds(it * 60) }, glucose, hasReadings, now, lasts) { "2:31 pm" }

    // --- The pump ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun aReadingOfNowHasItsColourAndItsWords() {
        val g = card().glucose!!
        assertEquals("7.2", g.text)
        assertEquals(GlucoseRange.IN_RANGE, g.range)
        assertEquals(listOf("In range", "rising slowly", "3 min ago"), listOf(g.state, g.direction, g.age))
        assertEquals("Glucose 7.2 mmol/L, in range, rising slowly, 3 min ago", g.spoken)
    }

    private val up = glucoseChange(124, 130, GlucoseUnit.MMOL)
    private fun cardWith(glucose: GlucoseNow, change: GlucoseChange?) = pumpCard(true, PumpNumbers(1.85, 142, 72), now.minusSeconds(60), glucose, true, now, lasts, change = change) { "2:31 pm" }

    @Test
    fun theChangeStandsBeforeTheAgeInTheSmallLine() {
        val g = cardWith(glucose(), up).glucose!!
        assertEquals("+0.3", g.change?.text)
        assertEquals("+0.3 \u00b7 3 min ago", g.under)
        assertEquals("3 min ago", g.withoutChange.under)
        assertEquals("Glucose 7.2 mmol/L, in range, rising slowly, up 0.3 since the last reading, 3 min ago", g.spoken)
    }

    @Test
    fun noChangeIsShownForAReadingThatIsOld() {
        val g = cardWith(glucose(minutesAgo = 20), up).glucose!!
        assertNull(g.change)
        assertFalse("${g.under}", "+" in g.under.orEmpty())
        assertFalse(g.spoken, "since the last" in g.spoken)
    }

    @Test
    fun noChangeIsShownWhenThePumpIsOutOfReach() {
        val g = pumpCard(false, PumpNumbers(1.85, 142, 72), now.minusSeconds(60), glucose(), true, now, lasts, change = up) { "2:31 pm" }.glucose
        assertTrue(g == null || g.change == null)
    }

    @Test
    fun theOpenCardPutsTheChangeInTheSmallLineAndStaysAsLow() {
        val plain = open(cardWith(glucose(), null))
        val with = open(cardWith(glucose(), up))
        assertEquals(listOf("7.2", "+0.3 \u00b7 3 min ago"), textsOf(with).take(2))
        assertEquals(textsOf(plain).drop(2), textsOf(with).drop(2))
        assertEquals(heightDp(plain), heightDp(with), 0.5f)
    }

    @Test
    fun theChangeIsReadAloudOnTheOpenCard() {
        val spoken = views(open(cardWith(glucose(), up))).mapNotNull { it.contentDescription?.toString() }
        assertTrue("$spoken", spoken.any { "up 0.3 since the last reading" in it })
    }

    @Test
    fun anOldReadingNeverPassesForOneOfNow() {
        val g = card(glucose(minutesAgo = 20)).glucose!!
        assertNull("no colour", g.range)
        assertFalse(g.isCurrent)
        assertNull("where it was going is over", g.direction)
        assertEquals("Old reading", g.state)
        assertEquals("20 min ago", g.age)
        assertEquals("a time the pump did not give", "Time unclear", card(glucose(minutesAgo = null)).glucose!!.state)
        assertEquals("a time that has not come", "Time unclear", card(glucose(minutesAgo = -60)).glucose!!.state)
    }

    @Test
    fun outOfReachItSaysSoFirstAndNoNumberIsOfNow() {
        val c = card(connected = false, heard = 4)
        assertEquals("Pump out of reach", c.headline)
        assertEquals("Last heard at 2:31 pm", c.subline)
        assertTrue(c.areNumbersOld)
        assertFalse("although it is only three minutes old", c.glucose!!.isCurrent)
        assertEquals("Last reading", c.glucose!!.state)
        assertEquals("Looking for the pump", card(null, connected = false, numbers = PumpNumbers(), heard = null).headline)
    }

    @Test
    fun aPumpThatIsSilentForLongIsNotTakenAtItsOldWord() {
        assertFalse(card(heard = 10).areNumbersOld)
        assertTrue("connected, but it has not said for a while what is on board", card(heard = 12).areNumbersOld)
    }

    @Test
    fun withoutASensorItIsAboutInsulin() {
        assertNull(card(null).glucose)
        assertEquals("1.85", card(null).onBoard)
        assertEquals("Sensor failed", card(glucose(GlucoseReading.None, note = "Sensor failed"), hasReadings = false).note)
        assertNull("someone without a sensor does not miss it", card(glucose(GlucoseReading.None, note = "No sensor reading"), hasReadings = false).note)
        assertEquals("No sensor reading", card(glucose(GlucoseReading.None, note = "No sensor reading")).note)
    }

    @Test
    fun belowTheScaleIsTheMostUrgentAndNotNothing() {
        val g = card(glucose(GlucoseReading.BelowScale)).glucose!!
        assertEquals("LOW", g.text)
        assertEquals(GlucoseRange.URGENT_LOW, g.range)
    }

    @Test
    fun whatRunsOutSaysSoInWords() {
        assertEquals(Stock("142", "u", "insulin left", Stock.Level.FINE), insulinStock(142))
        assertEquals(Stock("49", "u", "insulin low", Stock.Level.LOW), insulinStock(49))
        assertEquals(Stock("19", "u", "insulin low", Stock.Level.VERY_LOW), insulinStock(19))
        assertEquals("Empty", insulinStock(0)!!.text)
        assertEquals(Stock("24", "%", "battery low", Stock.Level.LOW), batteryStock(24))
        assertNull(batteryStock(null))
    }

    // --- The chart --------------------------------------------------------------------------------------------------------------------

    private fun point(minutesAgo: Long, value: Float = 120f) = CgmDataPoint(now.epochSecond - minutesAgo * 60, value)

    @Test
    fun theChartEndsWithTheReadingTheCardShows() {
        val history = CardChart(0, 0, listOf(point(500), point(20), point(8)), listOf(ChartBolus(now.epochSecond - 3600, 1.0, false), ChartBolus(now.epochSecond - 5 * 3600, 2.0, false)))
        val chart = cardChart(history, point(3, 130f), now)!!
        assertEquals("the history is a little behind", listOf(point(20), point(8), point(3, 130f)), chart.readings)
        assertEquals(1, chart.boluses.size)
        assertEquals("known already", 3, cardChart(history.copy(readings = history.readings + point(3)), CgmDataPoint(point(3).timestamp + 20, 120f), now)!!.readings.size)
        assertTrue(chart.end <= now.epochSecond)
        assertNull("without readings there is no chart", cardChart(history.copy(readings = listOf(point(500))), null, now))
    }

    // --- The bolus --------------------------------------------------------------------------------------------------------------------

    private val order = BolusOrder(BolusParameters(4.1, 0, 0), BolusCalcUnits.fromUser(4.1), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
    private fun running(secondsAgo: Long, phase: BolusPhase = BolusPhase.DELIVERING) = BolusStage.Running(order, 7, phase, now.minusSeconds(secondsAgo))
    private fun card(stage: BolusStage, connected: Boolean = true, knowsPace: Boolean = true) = bolusCard(stage, connected, now, knowsPace, "Stop") { "7:31 am" }

    @Test
    fun theDropFillsOnlyWithAnHonestGuess() {
        val c = card(running(66))!!
        assertTrue("${c.share}", c.share!! in 450..550) // 4.1 units take about 133 seconds
        assertEquals("as on the bolus page", listOf("Delivering", "About 1 min left, since 7:31 am", "About 1 min left", "About 1 min"), listOf(c.state) + c.details)
        assertEquals("the level of the bolus page", 120 + c.share!! * 4 / 5, c.drop.level)
        assertNull("the pace of this pump is not known", card(running(66), knowsPace = false)!!.share)
        assertNull("longer than usual", card(running(200))!!.share)
        assertEquals("Delivering since 7:31 am", card(running(200))!!.short.first())
        assertEquals("half full, as nobody knows", 500, card(running(66), knowsPace = false)!!.drop.level)
        assertEquals("it stays where it was", 870, bolusCard(running(200), true, now, true, "Stop", before = 870) { "" }!!.drop.level)
        assertNull("nobody knows what the pump does", card(running(66), connected = false)!!.share)
        assertNull(card(running(5, BolusPhase.PREPARING))!!.share)
    }

    @Test
    fun aStopWithoutAnAnswerIsSerious() {
        assertFalse(card(BolusStage.Stopping(order, 7, now.minusSeconds(2)))!!.isSerious)
        val c = card(BolusStage.Stopping(order, 7, now.minusSeconds(9)))!!
        assertTrue(c.isSerious)
        assertEquals("No answer from the pump", c.advice!!.title)
        val refused = card(running(20).copy(stopRefused = true))!!
        assertNull("nobody is to wait", refused.share)
    }

    /** A red drop is blood. */
    @Test
    fun theDropIsNeverRed() {
        val stopping = BolusStage.Stopping(order, 7, now.minusSeconds(9))
        for (stage in listOf(running(20), running(20).copy(stopRefused = true), stopping, stopping.copy(answered = false))) {
            val drop = card(stage)!!.drop
            assertEquals("$stage", Liquid.INSULIN, drop.liquid)
            assertTrue("the pump may well go on", drop.isDripping)
        }
        assertEquals(DropLook(500, Liquid.NOTHING), card(stopping.copy(answered = true))!!.drop)
        val stopped = BolusOutcome.StoppedEarly(1.025, BolusStatus.STOPPED_ALARM)
        assertEquals("what the pump says it gave", DropLook(250, Liquid.CUT_SHORT), stopped.drop(4.1))
        assertEquals("Given before it stopped", stopped.meaning())
        assertEquals("Stopped, nothing delivered", stopped.copy(units = 0.0).meaning())
    }

    @Test
    fun theLiquidStandsAsHighAsItSays() {
        for (level in listOf(0, 250, 500, 1000)) {
            val picture = drawDrop(DropLook(level, Liquid.INSULIN), 100f, 1f, CxDarkColors)
            val full = (0 until picture.height).count { android.graphics.Color.alpha(picture.getPixel(picture.width / 2, it)) > 200 }
            assertEquals("$level", level / 1000f * 96, full.toFloat(), 6f)
        }
    }

    @Test
    fun theBolusButtonOnlyCallsOutWhenThatIsAGoodIdea() {
        assertTrue(card().invitesBolus)
        assertTrue("no sensor", card(null).invitesBolus)
        assertFalse("low", card(glucose(GlucoseReading.Value(65))).invitesBolus)
        assertFalse("urgent low", card(glucose(GlucoseReading.BelowScale)).invitesBolus)
        assertFalse("nobody knows how high it is now", card(glucose(minutesAgo = 20)).invitesBolus)
        assertFalse("out of reach", card(connected = false).invitesBolus)
        assertFalse("an alarm waits", card().copy(trouble = occlusion).invitesBolus)
    }

    private val occlusion = Trouble("Occlusion", "Insulin is blocked and has stopped")

    /** At every width and in every size of text, and it takes nothing away that says how old a number is. */
    @Test
    fun anAlarmStandsBeforeEverythingElse() {
        val tap = NotificationButtons(app, Notification())
        for (width in listOf(411, 360)) for (scale in listOf(1f, 1.3f, 1.6f)) {
            RuntimeEnvironment.setQualifiers("w${width}dp-h923dp-420dpi")
            RuntimeEnvironment.setFontScale(scale)
            val where = "$width dp x$scale"
            val now = tap.textsOf(pumpClosed(app, card().copy(trouble = occlusion)))
            assertTrue("$where: $now", "Occlusion" in now && "7.2" in now)
            val old = tap.textsOf(pumpClosed(app, card(glucose(minutesAgo = 27), numbers = PumpNumbers(1.85, 8, 6)).copy(trouble = occlusion)))
            assertTrue("$where: $old", "Occlusion" in old && old.any { "27 min ago" in it })
            val none = tap.textsOf(pumpClosed(app, card(null).copy(trouble = occlusion)))
            assertTrue("$where: $none", "Occlusion" in none && occlusion.line in none)
            val open = textsOf(open(card().copy(trouble = occlusion)))
            assertEquals("$where: $open", listOf("Occlusion", occlusion.line), open.take(2))
        }
    }

    @Test
    fun outOfReachNobodyKnowsWhetherTheAlarmIsStillThere() {
        fun card(connected: Boolean) = pumpCard(connected, PumpNumbers(1.85, 142, 72), now, glucose(), hasReadings = true, now, trouble = occlusion) { "7:31 am" }
        assertEquals(occlusion, card(true).trouble)
        assertNull(card(false).trouble)
    }

    /** What is nearly used up is worth more than a caption, at every width and in every size of text. */
    @Test
    fun aWarningIsNeverPushedOffTheClosedCard() {
        val tap = NotificationButtons(app, Notification())
        for (width in listOf(411, 360)) for (scale in listOf(1f, 1.15f, 1.3f, 1.6f)) {
            RuntimeEnvironment.setQualifiers("w${width}dp-h923dp-420dpi")
            RuntimeEnvironment.setFontScale(scale)
            val low = PumpNumbers(12.4, 8, 6)
            for (c in listOf(card(numbers = low), card(glucose(GlucoseReading.Value(238)), numbers = low), card(glucose(minutesAgo = 27), numbers = low), card(null, numbers = low))) {
                val drawn = tap.textsOf(pumpClosed(app, c))
                assertTrue("$width dp x$scale: $drawn", drawn.any { "8 u left" in it })
            }
            val battery = tap.textsOf(pumpClosed(app, card(numbers = PumpNumbers(1.85, 142, 6))))
            assertTrue("$width dp x$scale: $battery", battery.any { "6 %" in it })
            assertTrue("old numbers still say so: ", tap.textsOf(pumpClosed(app, card(glucose(minutesAgo = 27), numbers = low))).any { "27 min ago" in it })
        }
    }

    // --- The open card is for a glance ---------------------------------------------------------------------------------------------------

    private val tap get() = PendingIntent.getActivity(app, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE)
    private val hours get() = CardChart(now.epochSecond - 10800, now.epochSecond, (0..36L).map { point(it * 5, 60f + it * 6) }, listOf(ChartBolus(now.epochSecond - 3600, 1.0, false)))
    private fun open(card: PumpCard, chart: CardChart? = hours, tempRate: Boolean = false) = pumpOpen(app, card, chart, GlucoseUnit.MMOL, PumpCardActions(tap, tap.takeIf { tempRate }))
    private fun textsOf(views: RemoteViews) = NotificationButtons(app, Notification()).textsOf(views)

    private fun views(views: RemoteViews): List<View> {
        val drawn = views.apply(app, FrameLayout(app))
        fun all(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } } ?: emptyList())
        return all(drawn)
    }

    private fun heightDp(views: RemoteViews): Float {
        val density = app.resources.displayMetrics.density
        val drawn = views.apply(app, FrameLayout(app))
        drawn.measure(View.MeasureSpec.makeMeasureSpec((311 * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        return drawn.measuredHeight / density
    }

    /** Asked for by the user: numbers with how long they last, no sentences, and not half a screen. */
    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
    fun theOpenCardSaysLittleAndStaysLow() {
        assertEquals(listOf("7.2", "3 min ago", "1.85 u", "on board", "142 u", "~14 h", "72 %", "~3 days", "Bolus"), textsOf(open(card())))
        val heights = mapOf(
            "the pump" to open(card()), "a Mobi" to open(card(), tempRate = true), "out of reach" to open(card(connected = false)),
            "a bolus" to bolusOpen(app, card(running(60))!!, tap), "the question" to questionOpen(app, QuestionCard(4.1, fromWatch = true, goesAheadByItself = false, endsAt = 60_000), tap, tap),
        ).mapValues { heightDp(it.value) }
        val most = mapOf("the pump" to 122f, "a Mobi" to 146f, "out of reach" to 166f, "a bolus" to 74f, "the question" to 124f)
        for ((name, height) in heights) assertTrue("$heights", height > 40f && height <= most.getValue(name))
    }

    /** What the colours and the icons say is heard in words. */
    @Test
    fun whatIsNotWrittenIsSpoken() {
        val spoken = views(open(card())).mapNotNull { it.contentDescription?.toString() }
        val wanted = listOf(
            "Glucose 7.2 mmol/L, in range, rising slowly, 3 min ago", "Glucose of the last 3 hours, lowest 3.3, highest 15.3", "1.85 units of insulin on board",
            "142 u, insulin left, about 14 h", "72 %, battery, about 3 days",
        )
        assertTrue("$spoken", spoken.containsAll(wanted))
        val without = views(open(card(glucose(GlucoseReading.None, note = "Sensor failed")))).mapNotNull { it.contentDescription?.toString() }
        assertTrue("$without", "1.85 units of insulin on board. Sensor failed" in without)
    }

    @Test
    fun anEndThatIsNearHasTheColourOfAWarning() {
        fun color(text: String, views: RemoteViews) = views(views).filterIsInstance<TextView>().first { it.text.toString() == text }.currentTextColor
        val get = colors(isNight = false)
        assertEquals(get(R.color.nt_high), Color(color("~14 h", open(card()))))
        assertEquals(get(R.color.nt_text_secondary), Color(color("~3 days", open(card()))))
        val tonight = card(lasts = PumpLasts(ForecastLine("~3 h", Urgency.TONIGHT), null))
        assertEquals(get(R.color.nt_danger), Color(color("~3 h", open(tonight))))
        val low = card(numbers = PumpNumbers(1.85, 142, 6), lasts = PumpLasts())
        assertEquals("without an estimate it says so in words", get(R.color.nt_danger), Color(color("battery low", open(low))))
    }

    @Test
    fun noEstimateFromNumbersThatAreOld() {
        for (c in listOf(card(connected = false), card(heard = 20))) assertTrue("${textsOf(open(c))}", textsOf(open(c)).none { "~" in it })
        assertTrue("and then it says of when they are", "on board at 2:31 pm" in textsOf(open(card(heard = 20))))
    }

    @Test
    fun beforeAnythingIsKnownThereIsNothingToPress() {
        val looking = card(null, connected = false, numbers = PumpNumbers(), heard = null, hasReadings = false, lasts = PumpLasts())
        assertEquals(listOf("Looking for the pump", "Keep the phone near it"), textsOf(open(looking, chart = null, tempRate = true)))
    }

    // --- The colours -----------------------------------------------------------------------------------------------------------------

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private fun colors(isNight: Boolean): (Int) -> Color {
        val c = app.createConfigurationContext(Configuration(app.resources.configuration).apply { uiMode = if (isNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO })
        return { Color(c.getColor(it)) }
    }

    @Test
    fun theColoursAreThoseOfTheApp() {
        for ((isNight, cx) in listOf(true to CxDarkColors, false to CxLightColors)) {
            val get = colors(isNight)
            val same = mapOf(
                R.color.nt_text to cx.text, R.color.nt_text_secondary to cx.textSecondary, R.color.nt_text_muted to cx.textMuted,
                R.color.nt_accent to cx.accent, R.color.nt_on_accent to cx.onAccent,
                R.color.nt_urgent_low to cx.glucoseUrgentLow, R.color.nt_low to cx.glucoseLow, R.color.nt_in_range to cx.glucoseInRange,
                R.color.nt_high to cx.glucoseHigh, R.color.nt_very_high to cx.glucoseVeryHigh, R.color.nt_drop_amber to Color(Liquid.CUT_SHORT.color(cx)),
                R.color.nt_danger to cx.danger, R.color.nt_on_danger to cx.onDanger, R.color.nt_on_danger_soft to cx.onDangerSoft,
            )
            for ((id, color) in same) assertEquals("${app.resources.getResourceEntryName(id)} night=$isNight", color, get(id))
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val (x, y) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sortedDescending()
        return x / y
    }

    @Test
    fun everythingReadsOnAndroidsCard() {
        for ((isNight, cards) in listOf(true to listOf(0xFF2A2B2F, 0xFF1F2023), false to listOf(0xFFFFFFFF, 0xFFF3F3FA))) {
            val get = colors(isNight)
            fun check(text: Int, soft: Int?, least: Double = 4.5) = cards.forEach { card ->
                val back = if (soft == null) Color(card) else get(soft).compositeOver(Color(card))
                val c = contrast(get(text), back)
                assertTrue("${app.resources.getResourceEntryName(text)} on ${soft?.let(app.resources::getResourceEntryName)} night=$isNight: $c", c >= least)
            }
            for (text in listOf(R.color.nt_text, R.color.nt_text_secondary, R.color.nt_text_muted, R.color.nt_accent, R.color.nt_urgent_low, R.color.nt_low, R.color.nt_in_range, R.color.nt_high, R.color.nt_very_high, R.color.nt_danger)) check(text, null)
            check(R.color.nt_text_secondary, R.color.nt_tile)
            check(R.color.nt_text, R.color.nt_tile)
            check(R.color.nt_text, R.color.nt_danger_soft)
            check(R.color.nt_text, R.color.nt_high_soft)
            check(R.color.nt_on_danger_soft, R.color.nt_danger_soft)
            check(R.color.nt_on_accent, R.color.nt_accent)
            check(R.color.nt_on_danger, R.color.nt_danger)
            // Large figures and headings in a capsule or a panel of their own colour
            for ((text, soft) in listOf(
                R.color.nt_accent to R.color.nt_accent_soft, R.color.nt_urgent_low to R.color.nt_urgent_low_soft, R.color.nt_low to R.color.nt_low_soft, R.color.nt_in_range to R.color.nt_in_range_soft,
                R.color.nt_high to R.color.nt_high_soft, R.color.nt_very_high to R.color.nt_very_high_soft, R.color.nt_text_muted to R.color.nt_old_soft, R.color.nt_danger to R.color.nt_danger_soft,
            )) check(text, soft, 3.0)
        }
    }

    // --- Drawing -------------------------------------------------------------------------------------------------------------------------

    private fun drawAll(): List<List<String>> {
        val tap = PendingIntent.getActivity(app, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE)
        val chart = CardChart(now.epochSecond - 10800, now.epochSecond, (0..36L).map { point(it * 5, 60f + it * 6) }, listOf(ChartBolus(now.epochSecond - 3600, 1.0, false)))
        val question = QuestionCard(4.1, fromWatch = true, goesAheadByItself = false, endsAt = 60_000)
        val drawer = NotificationButtons(app, Notification())
        return listOf(
            pumpClosed(app, card()), pumpOpen(app, card(), chart, GlucoseUnit.MMOL, PumpCardActions(tap, tap)), pumpOpen(app, card(connected = false), chart, GlucoseUnit.MGDL, PumpCardActions(tap, null)),
            pumpClosed(app, card(null)), pumpOpen(app, card(null), null, GlucoseUnit.MMOL, PumpCardActions(null, null)),
            bolusClosed(app, card(running(60))!!, tap), bolusOpen(app, card(running(60), connected = false)!!, tap),
            questionClosed(app, question, tap, tap), questionHeadsUp(app, question, tap, tap), questionOpen(app, question, tap, tap),
            messageViews(app, MessageLook.LOOK_AT_PUMP, "Look at the pump", "It has not said what came of it.", MessageForm.HEADS_UP),
        ).map(drawer::textsOf)
    }

    /** RemoteViews refuses what the views of another version do not allow, and it does so only when Android draws the card. */
    @Test
    @Config(sdk = [28])
    fun everyCardIsDrawnOnAnOldAndroid() = drawAll().forEach { assertTrue("$it", it.isNotEmpty()) }

    @Test
    fun theCardsShowTheirWords() {
        val drawn = drawAll()
        assertTrue("${drawn[0]}", "7.2" in drawn[0] && "1.85 u on board" in drawn[0])
        assertTrue("${drawn[2]}", drawn[2].containsAll(listOf("Pump out of reach", "Last heard at 2:31 pm", "3 min ago", "on board")))
        assertTrue("without a temp rate there is none", "Temp rate" in drawn[1] && "Temp rate" !in drawn[2])
        assertTrue("${drawn[6]}", drawn[6].containsAll(listOf("4.10", "units", "The pump is out of reach", "Stop")))
        assertTrue("${drawn[8]}", drawn[8].containsAll(listOf("4.10 units", "From your watch, expires without an answer", "Reject", "Approve 4.10 u")))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h700dp")
    fun inVeryLargeTextTheDoseTheStateAndTheButtonAreStillThere() {
        RuntimeEnvironment.setFontScale(2f)
        val drawn = drawAll()
        assertEquals(listOf("4.10 u", "About 1 min left", "Stop"), drawn[5])
        assertTrue("${drawn[0]}", drawn[0].containsAll(listOf("7.2", "1.85 u", "on board")))
    }
}
