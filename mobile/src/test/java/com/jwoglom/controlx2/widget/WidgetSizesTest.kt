package com.jwoglom.controlx2.widget

import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Which sizes a widget has, and which of them shows what: the figure and its age everywhere, insulin on board when wider, the last three hours when also higher. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class WidgetSizesTest {
    private val states = WidgetStates()
    private val shade = WidgetShade(false)

    @After fun cleanUp() = WidgetBoard.reset()

    private fun view(room: Room, face: WidgetFace): View = shade.view(widgetViews(shade.app, face, room.size), room.widthDp, room.heightDp)
    private fun View.id(id: Int): View = findViewById(id)
    private fun View.isShown(id: Int): Boolean = generateSequence(id(id)) { it.parent as? View }.all { it.visibility == View.VISIBLE }
    private fun View.words(id: Int): String = findViewById<TextView>(id).text.toString()
    private val inRange get() = states.readings.first().second()

    // --- Which sizes a widget has -----------------------------------------------------------------------------------------------

    private fun options(minWidth: Int, maxWidth: Int, minHeight: Int, maxHeight: Int, exact: List<SizeF>? = null) = Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, minWidth)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, maxWidth)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minHeight)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, maxHeight)
        if (exact != null) putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, ArrayList(exact))
    }

    @Test
    fun itIsDrawnForExactlyTheSizesItHas() {
        val sizes = listOf(SizeF(171.8f, 104.4f), SizeF(281f, 60f))
        assertEquals(sizes, roomsOf(options(171, 281, 60, 104, sizes)))
        assertEquals("the same twice is one", 1, roomsOf(options(171, 171, 104, 104, listOf(sizes[0], sizes[0]))).size)
    }

    @Test
    fun aLauncherWithoutAListGivesTheLeastAndTheMost() {
        for (options in listOf(options(172, 281, 60, 104), options(172, 281, 60, 104, emptyList()))) {
            assertEquals("upright and on its side", listOf(SizeF(172f, 104f), SizeF(281f, 60f)), roomsOf(options))
        }
    }

    @Test
    @Config(sdk = [28])
    fun beforeAndroid12TheLeastWidthGoesWithTheMostHeight() = assertEquals(listOf(SizeF(172f, 104f), SizeF(281f, 60f)), roomsOf(options(172, 281, 60, 104)))

    @Test
    fun aLauncherThatSaysNothingGetsTheUsualSize() {
        for (options in listOf(null, Bundle(), options(0, 0, 0, 0), options(0, 0, 0, 0, listOf(SizeF(0f, 0f))))) assertEquals(listOf(SizeF(172f, 104f)), roomsOf(options))
    }

    // --- What is shown in them ---------------------------------------------------------------------------------------------------

    @Test
    fun theSmallestUsualSizeOfAPixelHasEverything() {
        val v = view(Room.PIXEL_2X1, inRange)
        assertEquals("7.2", v.words(R.id.figure))
        assertTrue(v.isShown(R.id.arrow))
        assertEquals("3 min ago", v.words(R.id.under))
        assertEquals("1.85 u", v.words(R.id.on_board))
        assertEquals("on board", v.words(R.id.on_board_label))
        assertTrue(v.isShown(R.id.on_board) && v.isShown(R.id.on_board_label) && v.isShown(R.id.chart))
    }

    @Test
    fun aLowRowHasInsulinOnBoardWhenItIsWideEnoughAndNoChart() {
        for (room in listOf(Room.SAMSUNG_2X1, Room.SAMSUNG_4X1, Room.SIDEWAYS_2X1)) {
            assertTrue("$room", view(room, inRange).isShown(R.id.on_board))
            assertTrue("$room", !view(room, inRange).isShown(R.id.chart))
        }
        assertTrue(!view(Room.SMALLEST, inRange).isShown(R.id.on_board))
    }

    @Test
    fun aNarrowOneShowsTheNumberAndItsAgeAndNothingElse() {
        for (room in listOf(Room.SMALLEST, Room.FIVE_COLUMNS)) {
            val v = view(room, inRange)
            assertEquals("7.2", v.words(R.id.figure))
            assertTrue("$room", v.isShown(R.id.arrow) && v.isShown(R.id.under))
            assertTrue("$room", listOf(R.id.on_board, R.id.on_board_label, R.id.stacked, R.id.chart).none { v.isShown(it) })
        }
    }

    @Test
    fun aHighAndNarrowOneHasInsulinOnBoardInItsOwnRow() {
        for (room in listOf(Room.PIXEL_2X2, Room.SAMSUNG_2X2)) {
            val v = view(room, inRange)
            assertEquals("1.85 u", v.words(R.id.stacked_on_board))
            assertTrue("$room", listOf(R.id.stacked_on_board, R.id.stacked_label, R.id.chart).all { v.isShown(it) })
            assertTrue("$room", !v.isShown(R.id.on_board) && !v.isShown(R.id.on_board_label))
        }
    }

    @Test
    fun everythingGrowsWithTheHeight() {
        val letters = WidgetLetters(shade.app)
        val looks = listOf(Room.PIXEL_4X1, Room.PIXEL_4X2, Room.PIXEL_4X3).map { look(inRange, it.size, letters) }
        val large = looks[1]
        assertTrue("$large", large.figure in 58f..64f && large.onBoardSize in 30f..34f && large.underSize in 16f..17f)
        assertTrue("about half of the height: ${large.chartHeight}", large.chartHeight in 95f..125f)
        for ((small, larger) in looks.zipWithNext()) {
            assertTrue(small.figure <= larger.figure && small.onBoardSize <= larger.onBoardSize && small.underSize <= larger.underSize && small.arrow <= larger.arrow)
            assertTrue(small.chartHeight < larger.chartHeight && small.pad <= larger.pad)
        }
    }

    @Test
    fun noLineMeansNoChartAndLargerText() {
        val v = view(Room.PIXEL_4X2, states.readings.first { it.first == "no sensor" }.second())
        assertTrue(!v.isShown(R.id.chart))
        // The large number is then insulin on board, with its unit
        assertEquals("1.85 u", v.words(R.id.figure))
        val letters = WidgetLetters(shade.app)
        assertTrue(look(inRange.copy(chart = null), Room.PIXEL_4X1.size, letters).figure > look(inRange, Room.PIXEL_4X1.size, letters).figure)
    }

    /** With the screen off the picture is not drawn, and nothing may move when it comes back. */
    @Test
    fun aPictureThatIsDrawnLaterKeepsItsRoom() {
        val letters = WidgetLetters(shade.app)
        for (room in Room.entries) assertEquals(look(inRange, room.size, letters), look(inRange.withoutPicture(), room.size, letters))
        val v = view(Room.PIXEL_4X2, inRange.withoutPicture())
        assertTrue(v.isShown(R.id.chart))
        assertEquals("and it is empty", null, v.findViewById<ImageView>(R.id.chart).drawable)
        assertTrue("there is none to come", !states.readings.first { it.first == "no sensor" }.second().withoutPicture().hasChart)
    }

    @Test
    fun anOldReadingKeepsItsChartInGrey() {
        val f = states.readings.first { it.first == "old reading" }.second()
        assertTrue(view(Room.PIXEL_2X1, f).isShown(R.id.chart))
        assertEquals(null, f.range)
    }

    /** An old number is never without its age, in any room and at any size of the text. */
    @Test
    fun anOldReadingHasItsAgeEverywhere() {
        val f = states.readings.first { it.first == "old reading" }.second()
        for (scale in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (room in Room.entries) assertTrue("$room x$scale", "27 min ago" in view(room, f).words(R.id.under))
        }
    }

    @Test
    fun aNoticeHasNoNumberNoInsulinAndNoChartAtAnySize() {
        for ((name, make) in states.all) for (room in Room.entries) {
            val whole = make()
            val face = shownAt(whole, room.size, WidgetLetters(shade.app))
            val v = view(room, whole)
            assertEquals("$name $room", face.kind == Kind.NOTICE, v.isShown(R.id.notice_title))
            assertEquals("$name $room", face.kind != Kind.NOTICE, v.isShown(R.id.reading))
            if (face.kind == Kind.NOTICE) assertTrue("$name $room", listOf(R.id.figure, R.id.on_board, R.id.stacked_on_board, R.id.chart).none { v.isShown(it) })
        }
    }

    // --- All of them -------------------------------------------------------------------------------------------------------------

    @Test
    fun theWholeWidgetOpensTheApp() {
        val views = widgetViews(shade.app, inRange, roomsOf(null))
        val v = shade.view(views, 172f, 104f)
        assertTrue(v.findViewById<View>(android.R.id.background).hasOnClickListeners())
    }

    @Test
    fun noButtonAndNoNameOfTheApp() {
        for ((name, make) in states.all) for (room in Room.entries) {
            val texts = view(room, make()).let { v -> v.allViews().filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() } }
            assertTrue("$name $room: $texts", texts.none { it.contains("ControlX2") || it == "Bolus" || it == "Temp rate" })
            assertTrue("$name $room: no button", view(room, make()).allViews().none { it is android.widget.Button })
        }
    }

    @Test
    fun theLookInTheListOfWidgetsIsMadeOfTheSamePartsAndHasNoNumberOfNow() {
        val v = shade.view(RemoteViews(shade.app.packageName, R.layout.widget_preview), 172f, 104f)
        val texts = v.allViews().filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue(texts.toString(), texts.containsAll(listOf("7.2", "2 min ago", "1.85 u", "on board")))
    }

    private fun View.allViews(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).asSequence().flatMap { g.getChildAt(it).allViews() } } ?: emptySequence())
}
