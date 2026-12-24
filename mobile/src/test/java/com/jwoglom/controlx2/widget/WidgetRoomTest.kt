package com.jwoglom.controlx2.widget

import android.graphics.Rect
import android.os.Build
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The widget fills the room it has, and nothing that it says is cut off: every state in the rooms of real launchers, with the user's text
 * as large as it goes (1.3 and 2.0 times), on an old and a new Android. All of it is measured on the views as a launcher lays them out.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetRoomTest {
    private val rooms = Room.entries.map { it.size } + SizeF(150f, 84f) + SizeF(149f, 300f) + SizeF(200f, 190f) + SizeF(700f, 560f)

    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).asSequence().flatMap { g.getChildAt(it).all() } } ?: emptySequence())
    private fun View.parents() = generateSequence(parent as? View) { it.parent as? View }
    private fun View.isThere() = visibility == View.VISIBLE && parents().all { it.visibility == View.VISIBLE }
    private fun View.topIn(card: View): Int = top + parents().takeWhile { it !== card }.sumOf { it.top }
    private fun View.leftIn(card: View): Int = left + parents().takeWhile { it !== card }.sumOf { it.left }
    private fun View.texts() = all().filterIsInstance<TextView>().filter { it.text.isNotEmpty() && it.isThere() }

    /** Where the letters of the first line begin and those of the last line end, as they are drawn. */
    private fun TextView.letters(card: View): IntRange {
        fun box(line: Int): Rect = Rect().also {
            val words = text.toString().substring(layout.getLineStart(line), layout.getLineEnd(line)).trim()
            paint.getTextBounds(words, 0, words.length, it)
        }
        val base = topIn(card) + totalPaddingTop
        return base + layout.getLineBaseline(0) + box(0).top..base + layout.getLineBaseline(lineCount - 1) + box(lineCount - 1).bottom
    }

    /** Why this text is not whole, or null. */
    private fun TextView.cut(card: View): String? {
        val layout = layout ?: return "not laid out"
        val last = minOf(layout.lineCount, maxLines) - 1
        if (layout.getEllipsisCount(last) > 0 || layout.getLineEnd(last) < layout.text.length) return "ends early"
        if (layout.lineCount != text.count { it == '\n' } + 1) return "breaks where it was not meant to"
        if ((0..last).any { layout.getLineMax(it) > width - totalPaddingLeft - totalPaddingRight + 1 }) return "too wide"
        // Every parent cuts off what is outside of it, and so does the text's own view
        val letters = letters(card)
        for (box in sequenceOf<View>(this) + parents().takeWhile { it !== card }) {
            val top = box.topIn(card)
            if (needsRoomIn(box) && layout.getLineBottom(last) + totalPaddingTop + topIn(card) > top + box.height + 1) return "no room for the lower ends of letters"
            if (letters.first < top - 1 || letters.last > top + box.height + 1) return "cut off by ${box.javaClass.simpleName}: $letters in $top..${top + box.height}"
        }
        val left = leftIn(card)
        return if (left < 0 || left + width > card.width) "outside of the widget" else null
    }

    /** Words need room for a "p" also when they have none now. Numbers have nothing below their line. */
    private fun TextView.needsRoomIn(box: View) = box !== this && id in listOf(R.id.under, R.id.on_board_label, R.id.stacked_label)

    private fun overlap(card: View): List<String> {
        val texts = card.texts().toList()
        fun TextView.box() = Rect(leftIn(card), letters(card).first, leftIn(card) + width, letters(card).last)
        val chart = card.all().filterIsInstance<ImageView>().last().takeIf { it.isThere() }
        return texts.flatMapIndexed { i, a -> texts.drop(i + 1).filter { Rect.intersects(a.box(), it.box()) }.map { "\"${a.text}\" and \"${it.text}\"" } } +
            texts.filter { chart != null && it.letters(card).last > chart.topIn(card) + chart.paddingTop }.map { "\"${it.text}\" and the chart" }
    }

    private fun check(scales: List<Float>) {
        val states = WidgetStates()
        val wrong = mutableListOf<String>()
        val faces = states.all.map { it.first to it.second() }
        for (scale in scales) {
            val shade = WidgetShade(true, scale)
            shade.set()
            for ((name, face) in faces) for (room in rooms) {
                val card = shade.view(widgetViews(shade.app, face, room), room.width, room.height)
                val where = "Android ${Build.VERSION.SDK_INT}, x$scale, $room, $name"
                for (text in card.texts()) text.cut(card)?.let { wrong += "$where: \"${text.text}\" $it" }
                overlap(card).forEach { wrong += "$where: $it lie over each other" }
                filled(card, room, shade)?.let { wrong += "$where: $it" }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    /**
     * With the last three hours the letters begin where the edge ends, and the picture ends where the edge begins. Without them the
     * content stands in the middle, and reaches to the edges or is as wide as it can be.
     */
    private fun filled(card: View, room: SizeF, shade: WidgetShade): String? {
        val density = shade.app.resources.displayMetrics.density
        val pad = padOf(room) * density
        val figure = card.findViewById<TextView>(R.id.figure)
        if (!figure.isThere()) return null
        val chart = card.findViewById<ImageView>(R.id.chart)
        val texts = card.texts().toList()
        val top = texts.minOf { it.letters(card).first }
        if (chart.isThere()) {
            val bottom = chart.topIn(card) + chart.height
            val picture = chart.height - chart.paddingTop
            return when {
                abs(top - pad) > 2 * density && figure.text != "--" -> "begins at $top, not at $pad"
                abs(card.height - bottom - pad) > 1.5f -> "ends ${card.height - bottom} before the bottom, not $pad"
                picture < CHART_LEAST * density - 1.5f -> "a chart of ${picture / density} dp"
                chart.width < card.width - 2 * pad - 2 -> "the chart is too narrow"
                else -> null
            }
        }
        if (figure.text == "--") return null
        val bottom = texts.maxOf { it.topIn(card) + it.totalPaddingTop + it.layout.getLineBaseline(it.lineCount - 1) }
        val above = top - pad
        val below = card.height - pad - bottom
        val arrow = card.findViewById<View>(R.id.arrow)
        val right = maxOf(texts.maxOf { it.leftIn(card) + it.width }, if (arrow.isThere()) arrow.leftIn(card) + arrow.width else 0)
        val isWide = right > card.width - pad - 0.1f * card.width
        val isLargest = figure.textSize > 63 * density
        return when {
            abs(above - below) > 3 * density -> "not in the middle: $above above, $below below"
            above < -1.5f -> "over the edge by ${-above}"
            above > 3 * density && !isWide && !isLargest -> "room is left: $above above, $below below"
            else -> null
        }
    }

    @Test @Config(sdk = [28], qualifiers = "w411dp-h923dp-420dpi") fun onAnOldAndroid() = check(listOf(1f, 1.3f, 2f))
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi") fun onANewAndroid() = check(listOf(1f, 1.3f, 2f))

    /** The change since the last reading is written where there is room for it, and nothing else moves or shrinks for it. */
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
    fun theChangeTakesNothingFromAnything() {
        val face = WidgetStates().readings.first().second()
        for (scale in listOf(1f, 1.3f, 2f)) {
            val shade = WidgetShade(true, scale)
            shade.set()
            val letters = WidgetLetters(shade.app)
            for (room in rooms) {
                val with = look(face, room, letters)
                val without = look(face.copy(underWithChange = null), room, letters)
                assertEquals("x$scale $room", without, with.copy(under = without.under))
                assertTrue("x$scale $room: ${with.under}", with.under!!.endsWith(without.under!!))
            }
            if (scale > 1f) continue
            for (room in listOf(Room.PIXEL_3X1, Room.PIXEL_4X1, Room.PIXEL_2X2, Room.PIXEL_4X2, Room.PIXEL_4X3)) assertEquals("$room", face.underWithChange, look(face, room.size, letters).under)
        }
    }

    /** The picture is not stretched: it has the pixels of the room it stands in. */
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
    fun theChartIsDrawnInItsOwnSize() {
        val shade = WidgetShade(true)
        shade.set()
        val face = WidgetStates().readings.first().second()
        for (room in Room.entries.map { it.size }) {
            val chart = shade.view(widgetViews(shade.app, face, room), room.width, room.height).findViewById<ImageView>(R.id.chart)
            if (chart.visibility != View.VISIBLE) continue
            val (width, height) = chart.drawable.intrinsicWidth to chart.drawable.intrinsicHeight
            assertTrue("$room: $width for ${chart.width}", abs(width - chart.width) <= 2)
            assertTrue("$room: $height for ${chart.height - chart.paddingTop}", abs(height - (chart.height - chart.paddingTop)) <= 2)
        }
    }

    /** A little more room never makes anything much larger or smaller, but for the places where something comes or goes. Lines are whole pixels high, so a dp may be lost. */
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
    fun itGrowsWithoutJumps() {
        val shade = WidgetShade(true)
        shade.set()
        val letters = WidgetLetters(shade.app)
        val face = WidgetStates().readings.first().second()
        for (width in listOf(140f, 172f, 267f, 362f)) {
            var last: WidgetLook? = null
            for (height in 50..400) {
                val look = look(face, SizeF(width, height.toFloat()), letters)
                last?.takeIf { it.hasChart == look.hasChart && it.isStacked == look.isStacked }?.let {
                    assertTrue("$width x $height: figure ${it.figure} to ${look.figure}", look.figure >= it.figure - 1.5f && look.figure < it.figure + 3f)
                    assertTrue("$width x $height: words ${it.underSize} to ${look.underSize}", abs(look.underSize - it.underSize) < 0.8f)
                    assertTrue("$width x $height: chart ${it.chartHeight} to ${look.chartHeight}", look.chartHeight >= it.chartHeight - 1.5f)
                }
                last = look
            }
        }
    }

    /** The made-up widget in the list of Android, in the room of a Pixel and in the lowest there is. Its letters do not grow. */
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
    fun thePreviewInTheListIsWhole() {
        for (scale in listOf(1f, 2f)) for (room in listOf(SizeF(172f, 104f), SizeF(140f, 80f))) {
            val shade = WidgetShade(true, scale)
            shade.set()
            val card = shade.view(RemoteViews(shade.app.packageName, R.layout.widget_preview), room.width, room.height)
            for (text in card.texts()) assertEquals("$room \"${text.text}\"", null, text.cut(card))
            assertEquals("$room", emptyList<String>(), overlap(card))
            val density = shade.app.resources.displayMetrics.density
            val chart = card.all().filterIsInstance<ImageView>().last()
            assertTrue("$room: ${chart.height / density}", chart.height >= 18 * density)
            assertTrue("$room", abs(card.height - chart.topIn(card) - chart.height - 10 * density) < 2)
            val top = card.texts().minOf { it.letters(card).first } / density
            assertTrue("$room: $top", top in 9f..13f)
        }
    }
}
