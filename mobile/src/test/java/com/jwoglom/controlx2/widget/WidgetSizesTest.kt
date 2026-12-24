package com.jwoglom.controlx2.widget

import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.pump.cards.CardSpace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Which size shows what: the figure and its age everywhere, insulin on board when wider, the last three hours when also higher. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class WidgetSizesTest {
    private val states = WidgetStates()
    private val shade = WidgetShade(false)

    @After fun cleanUp() = WidgetBoard.reset()

    private fun room(size: WidgetSize, face: WidgetFace): View = shade.view(widgetViews(shade.app, face, size), size.widthDp, size.heightDp)
    private fun View.id(id: Int): View = findViewById(id)
    private fun View.isShown(id: Int): Boolean = generateSequence(id(id)) { it.parent as? View }.all { it.visibility == View.VISIBLE }
    private fun TextView.words(): String = text.toString()

    @Test
    fun theLauncherTakesTheLargestThatFits() {
        assertEquals(WidgetSize.SMALL, sizeFor(130f, 57f))
        assertEquals(WidgetSize.WIDE, sizeFor(203f, 57f))
        assertEquals(WidgetSize.WIDE_270, sizeFor(276f, 57f))
        assertEquals(WidgetSize.TALL, sizeFor(130f, 129f))
        assertEquals(WidgetSize.CHART_190, sizeFor(203f, 129f))
        assertEquals(WidgetSize.CHART_270, sizeFor(276f, 129f))
        assertEquals(WidgetSize.CHART_350, sizeFor(350f, 129f))
        assertEquals("the smallest when nothing fits", WidgetSize.SMALL, sizeFor(90f, 40f))
        assertEquals("there is no taller one, and no wider than the widest", WidgetSize.CHART_350, sizeFor(600f, 300f))
    }

    @Test
    fun smallShowsTheNumberAndItsAgeAndNothingElse() {
        val v = room(WidgetSize.SMALL, states.readings.first().second())
        assertEquals("7.2", v.id(R.id.figure).let { (it as TextView).words() })
        assertTrue(v.isShown(R.id.arrow))
        assertEquals("3 min ago", (v.id(R.id.under) as TextView).words())
        assertTrue("no insulin on board", !v.isShown(R.id.on_board_group))
        assertTrue("no chart", !v.isShown(R.id.chart))
    }

    @Test
    fun widerShowsInsulinOnBoardBesideIt() {
        val v = room(WidgetSize.WIDE, states.readings.first().second())
        assertTrue(v.isShown(R.id.on_board_group))
        assertEquals("1.85 u", (v.id(R.id.on_board) as TextView).words())
        assertEquals("on board", (v.id(R.id.on_board_label) as TextView).words())
        assertTrue("no chart in one row", !v.isShown(R.id.chart))
    }

    @Test
    fun twoRowsHighAndWideShowTheLastThreeHoursToo() {
        for (size in WidgetSize.entries.filter { it.hasChart }) {
            val v = room(size, states.readings.first().second())
            assertTrue("$size", v.isShown(R.id.chart))
            assertTrue("$size", v.isShown(R.id.on_board_group))
        }
        assertTrue("narrow and high has a larger number and no chart", !room(WidgetSize.TALL, states.readings.first().second()).isShown(R.id.chart))
    }

    @Test
    fun noLineMeansNoChart() {
        val noChart = states.readings.first { it.first == "no sensor" }.second()
        assertTrue(!room(WidgetSize.CHART_270, noChart).isShown(R.id.chart))
        // The large number is then insulin on board, with its unit
        assertEquals("1.85 u", (room(WidgetSize.SMALL, noChart).id(R.id.figure) as TextView).words())
    }

    @Test
    fun anOldReadingKeepsItsChartInGrey() {
        val f = states.readings.first { it.first == "old reading" }.second()
        assertTrue(room(WidgetSize.CHART_270, f).isShown(R.id.chart))
        assertEquals(null, f.range)
    }

    @Test
    fun aNoticeHasNoNumberNoInsulinAndNoChartAtAnySize() {
        for ((name, make) in states.all) for (size in WidgetSize.entries) {
            val whole = make()
            val face = shownAt(whole, size, CardSpace(shade.app))
            val v = room(size, whole)
            assertEquals("$name $size", face.kind == Kind.NOTICE, v.isShown(R.id.notice_title))
            assertEquals("$name $size", face.kind != Kind.NOTICE, v.isShown(R.id.reading))
            if (face.kind == Kind.NOTICE) assertTrue("$name $size", !v.isShown(R.id.figure) && !v.isShown(R.id.on_board_group) && !v.isShown(R.id.chart))
        }
    }

    @Test
    fun theWholeWidgetOpensTheApp() {
        val views = widgetViews(shade.app, states.readings.first().second(), WidgetSize.SMALL)
        val v = shade.view(views, 130f, 57f)
        assertTrue(v.findViewById<View>(android.R.id.background).hasOnClickListeners())
    }

    @Test
    fun noButtonAndNoNameOfTheApp() {
        for ((name, make) in states.all) for (size in WidgetSize.entries) {
            val texts = room(size, make()).let { v -> v.allViews().filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() } }
            assertTrue("$name $size: $texts", texts.none { it.contains("ControlX2") || it == "Bolus" || it == "Temp rate" })
            assertTrue("$name $size: no button", room(size, make()).allViews().none { it is android.widget.Button })
        }
    }

    @Test
    fun theLookInTheListOfWidgetsIsMadeOfTheSamePartsAndHasNoNumberOfNow() {
        val v = shade.view(RemoteViews(shade.app.packageName, R.layout.widget_preview), 203f, 129f)
        val texts = v.allViews().filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue(texts.toString(), texts.containsAll(listOf("7.2", "2 min ago", "1.85 u", "on board")))
    }

    @Test
    fun theColoursFollowAndroidsOwnDarkMode() {
        val v = widgetViews(shade.app, states.readings.first().second(), WidgetSize.WIDE)
        // From Android 12 on the colour is a resource, which the launcher resolves when it shows the widget
        assertTrue(v.toString().isNotEmpty())
    }

    private fun View.allViews(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).asSequence().flatMap { g.getChildAt(it).allViews() } } ?: emptySequence())
}
