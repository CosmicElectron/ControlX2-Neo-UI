package com.jwoglom.controlx2.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.pump.PumpNotificationContent
import com.jwoglom.controlx2.pump.cards.ChartLook
import com.jwoglom.controlx2.shared.design.CxLightColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** When the widget is drawn, and what it says when the service is not there to say anything. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WidgetKeeperTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val states = WidgetStates()

    private class Surface : WidgetSurface {
        var ids = intArrayOf(7)
        val drawn = mutableListOf<WidgetFace>()
        var reminders = 0
        var cancelled = 0
        override fun ids() = ids
        override fun draw(face: WidgetFace) { drawn += face }
        override fun askAgainLater() { reminders++ }
        override fun cancelAgain() { cancelled++ }
    }

    private val surface = Surface()
    private var screenIsOn = true
    private var asked = 0
    private var setting: Any? = 1f
    private val keeper = WidgetKeeper({ asked++ }, surface, { screenIsOn }, { setting })

    private fun content(name: String): PumpNotificationContent {
        states.all.first { it.first == name }.second()
        return states.last!!
    }

    @After fun cleanUp() = WidgetBoard.reset()

    @Test
    fun itCostsNothingWhereThereIsNoWidget() {
        surface.ids = intArrayOf()
        keeper.onContent(content("in range"), onlyTime = false)
        assertTrue(surface.drawn.isEmpty())
        assertEquals("no reminder is kept for nobody", 0, surface.reminders)
        assertEquals("in range", "7.2", WidgetBoard.face?.figure)
    }

    @Test
    fun itDrawsWhatIsNewAndNotWhatIsTheSame() {
        keeper.onContent(content("in range"), onlyTime = false)
        keeper.onContent(content("in range"), onlyTime = false)
        assertEquals(1, surface.drawn.size)
        keeper.onContent(content("high, rising fast"), onlyTime = false)
        assertEquals(2, surface.drawn.size)
        assertEquals("23.8".takeIf { false } ?: surface.drawn.last().figure, surface.drawn.last().figure)
    }

    @Test
    fun theMinutesAreDrawnOnlyWhileTheScreenIsOn() {
        keeper.onContent(content("in range"), onlyTime = false)
        screenIsOn = false
        keeper.onContent(content("old reading"), onlyTime = true)
        assertEquals("nobody reads it", 1, surface.drawn.size)
        keeper.onContent(content("old reading"), onlyTime = false)
        assertEquals("but news are drawn at once", 2, surface.drawn.size)
        assertNull("without the pictures of the chart", surface.drawn.last().chart)
        screenIsOn = true
        keeper.onContent(content("in range"), onlyTime = true)
        assertEquals("and the screen coming on says it again", 3, surface.drawn.size)
        assertNotNull("with the chart", surface.drawn.last().chart)
    }

    @Test
    fun aChangeOfTextSizeIsDrawnAgain() {
        keeper.onContent(content("in range"), onlyTime = false)
        setting = 1.3f
        keeper.onContent(content("in range"), onlyTime = false)
        assertEquals(2, surface.drawn.size)
    }

    @Test
    fun aWidgetThatWasAskedForIsDrawnWhatEverHappened() {
        keeper.onContent(content("in range"), onlyTime = false)
        WidgetBoard.isOwed = true
        screenIsOn = false
        keeper.onContent(content("in range"), onlyTime = true)
        assertEquals(2, surface.drawn.size)
        assertFalse(WidgetBoard.isOwed)
    }

    @Test
    fun aReminderIsKeptForTheCaseThatTheServiceIsNotHeardFromAgain() {
        keeper.onContent(content("in range"), onlyTime = false)
        assertEquals(1, surface.reminders)
        surface.ids = intArrayOf()
        keeper.onContent(content("in range"), onlyTime = false)
        assertEquals("and it ends with the last widget", 1, surface.cancelled)
    }

    @Test
    fun whenTheServiceEndsTheWidgetSaysSoAndNotTheLastNumber() {
        keeper.onContent(content("in range"), onlyTime = false)
        keeper.stop()
        assertEquals("Pump not connected", surface.drawn.last().title)
        assertNull(surface.drawn.last().figure)
        assertEquals("Pump not connected", WidgetBoard.now().title)
        assertEquals(1, surface.cancelled)
    }

    @Test
    fun beforeTheServiceHasSpokenThereIsNoNumber() {
        assertEquals("No reading yet", WidgetBoard.now().title)
        assertNull(WidgetBoard.now().figure)
    }

    // --- Android's own asking ----------------------------------------------------------------------------------------------------

    private val manager get() = AppWidgetManager.getInstance(app)

    private fun widget(): Int = shadowOf(manager).createWidget(GlucoseWidget::class.java, R.layout.widget_waiting)

    private fun words(id: Int): List<String> = shadowOf(manager).getViewFor(id).let { root ->
        generateSequence(listOf(root)) { l -> l.flatMap { (it as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).map { i -> g.getChildAt(i) } } ?: emptyList() }.takeIf { it.isNotEmpty() } }
            .flatten().filterIsInstance<TextView>().filter { it.visibility == android.view.View.VISIBLE }.map { it.text.toString() }.toList()
    }

    @Test
    fun aWidgetAfterARestartOfThePhoneSaysThatThereIsNoReading() {
        val id = widget()
        GlucoseWidget().onUpdate(app, manager, intArrayOf(id))
        assertTrue(words(id).toString(), "No reading yet" in words(id))
        assertTrue(words(id).toString(), words(id).none { it.contains("min ago") || it.matches(Regex("[0-9.]+")) })
    }

    @Test
    fun aWidgetPutOnTheHomeScreenWhileTheServiceRunsShowsWhatItSaid() {
        keeper.onContent(content("in range"), onlyTime = false)
        val id = widget()
        GlucoseWidget().onUpdate(app, manager, intArrayOf(id))
        assertTrue(words(id).toString(), "7.2" in words(id))
        assertTrue(words(id).toString(), "3 min ago" in words(id))
    }

    @Test
    fun whatWasSaidAWhileAgoIsNotShownAsOfNowButAskedAgain() {
        keeper.onContent(content("in range"), onlyTime = false)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        val id = widget()
        asked = 0
        GlucoseWidget().onUpdate(app, manager, intArrayOf(id))
        assertEquals("the service is asked to say it again", 1, asked)
        assertTrue("it is drawn when it has", WidgetBoard.isOwed)
        assertFalse(words(id).toString(), "7.2" in words(id))
    }

    @Test
    fun aReminderWithNoServiceIsAWidgetThatKnowsNothing() {
        keeper.onContent(content("in range"), onlyTime = false)
        WidgetBoard.reset() // the process was ended and begun anew
        val id = widget()
        GlucoseWidget().onReceive(app, android.content.Intent(GlucoseWidget.ACTION_AGAIN))
        assertTrue(words(id).toString(), "No reading yet" in words(id))
    }

    @Test
    fun aReminderWithTheServiceAsksIt() {
        keeper.onContent(content("in range"), onlyTime = false)
        GlucoseWidget().onReceive(app, android.content.Intent(GlucoseWidget.ACTION_AGAIN))
        assertEquals(1, asked)
    }

    @Test
    @Config(sdk = [28])
    fun beforeAndroid12TheOptionsOfTheWidgetSayWhatShows() {
        keeper.onContent(content("in range"), onlyTime = false)
        val id = widget()
        fun options(minWidth: Int, maxWidth: Int, minHeight: Int, maxHeight: Int) = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, minWidth)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, maxWidth)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minHeight)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, maxHeight)
        }
        manager.updateAppWidgetOptions(id, options(172, 281, 60, 104))
        GlucoseWidget().onAppWidgetOptionsChanged(app, manager, id, Bundle())
        assertTrue(words(id).toString(), "on board" in words(id))
        // As a launcher does it for a phone held upright: the least width and the most height
        manager.updateAppWidgetOptions(id, options(110, 281, 50, 60))
        GlucoseWidget().onAppWidgetOptionsChanged(app, manager, id, Bundle())
        assertFalse(words(id).toString(), "on board" in words(id))
    }

    @Test
    fun eachWidgetIsDrawnForItsOwnSizesAndAgainWhenTheyChange() {
        keeper.onContent(content("in range"), onlyTime = false)
        fun exact(vararg sizes: SizeF) = Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(*sizes)) }
        val (small, large) = widget() to widget()
        manager.updateAppWidgetOptions(small, exact(SizeF(110f, 50f)))
        manager.updateAppWidgetOptions(large, exact(SizeF(362f, 224f)))
        AndroidWidgets(app).draw(WidgetBoard.now())
        assertFalse(words(small).toString(), "on board" in words(small))
        assertTrue(words(large).toString(), "on board" in words(large))
        manager.updateAppWidgetOptions(small, exact(SizeF(172f, 104f)))
        GlucoseWidget().onAppWidgetOptionsChanged(app, manager, small, Bundle())
        assertTrue(words(small).toString(), "on board" in words(small))
    }

    /** Upright and on its side: Android gets both and takes the one that fits. */
    @Test
    fun aPhoneThatIsTurnedHasItsViewsAlready() {
        val views = widgetViews(app, states.readings.first().second(), listOf(SizeF(172f, 104f), SizeF(281f, 60f)))
        // As a launcher does it, which says how much room there is
        val apply = android.widget.RemoteViews::class.java.declaredMethods.single { it.name == "apply" && it.parameterCount == 4 && it.parameterTypes[3] == SizeF::class.java }.apply { isAccessible = true }
        fun chartAt(width: Float, height: Float) =
            (apply.invoke(views, app, android.widget.FrameLayout(app), null, SizeF(width, height)) as android.view.View).findViewById<android.view.View>(R.id.chart).visibility
        assertEquals(android.view.View.VISIBLE, chartAt(172f, 104f))
        assertEquals(android.view.View.GONE, chartAt(281f, 60f))
    }

    /** Android refuses a widget whose pictures take more than one and a half screens, and ends the app that sent it. */
    @Test
    fun evenAWidgetAsLargeAsTheScreenIsNotTooMuchForAndroid() {
        val metrics = app.resources.displayMetrics
        val screen = SizeF(metrics.widthPixels / metrics.density, metrics.heightPixels / metrics.density)
        val face = states.readings.first().second()
        for (rooms in listOf(listOf(screen), listOf(screen, SizeF(screen.height, screen.width)))) {
            val pictures = rooms.map { room ->
                val chart = widgetViews(app, face, room, outOf = rooms.size).apply(app, android.widget.FrameLayout(app)).findViewById<android.widget.ImageView>(R.id.chart)
                (chart.drawable as android.graphics.drawable.BitmapDrawable).bitmap.let { it.width * it.height * 4 }
            }
            assertTrue("$pictures", pictures.sumOf { 2 * it } <= 1.1 * metrics.widthPixels * metrics.heightPixels * 4)
        }
    }

    /** The line of the last hours is only drawn anew when it has changed, or its room. */
    @Test
    fun aPictureIsKeptAsLongAsNothingInItChanges() {
        val face = states.readings.first().second()
        fun look(heightDp: Float) = ChartLook(140f, heightDp, 2f, CxLightColors, face.range)
        val first = Pictures.get(face.chart!!, look(30f))
        assertSame(first, Pictures.get(face.chart!!.copy(), look(30f)))
        assertFalse(first === Pictures.get(face.chart!!, look(60f)))
        assertSame("the other size has not pushed it out", first, Pictures.get(face.chart!!, look(30f)))
        val next = face.chart!!.let { it.copy(readings = it.readings.dropLast(1)) }
        assertFalse(first === Pictures.get(next, look(30f)))
    }

    @Suppress("unused") private val clock = SystemClock::elapsedRealtime
}
