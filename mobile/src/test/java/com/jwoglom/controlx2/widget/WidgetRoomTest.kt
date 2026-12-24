package com.jwoglom.controlx2.widget

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Nothing that the widget says is cut off: every state in every size, in the smallest room each size is drawn for, with the user's text
 * as large as it goes (1.3 and 2.0 times), on an old and a new Android.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetRoomTest {
    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).asSequence().flatMap { g.getChildAt(it).all() } } ?: emptySequence())
    private fun View.parents() = generateSequence(parent as? View) { it.parent as? View }

    /** Why this text is not whole, or null. */
    private fun TextView.cut(card: View): String? {
        val layout = layout ?: return "not laid out"
        val last = minOf(layout.lineCount, maxLines) - 1
        if (layout.getEllipsisCount(last) > 0 || layout.getLineEnd(last) < layout.text.length) return "ends early"
        if ((0..last).any { layout.getLineMax(it) > width - totalPaddingLeft - totalPaddingRight + 1 }) return "too wide"
        var top = totalPaddingTop + layout.getLineBaseline(0) - (textSize * 0.7f).toInt()
        var bottom = totalPaddingTop + layout.getLineBaseline(last)
        var left = 0
        var view: View = this
        for (parent in parents()) {
            top += view.top
            bottom += view.top
            left += view.left
            if (top < 0 || bottom > parent.height || left < 0 || left + 1 > parent.width) return "outside of the widget"
            if (parent === card) break
            view = parent
        }
        return null
    }

    private fun check(android: String, scales: List<Float>) {
        val states = WidgetStates()
        val cut = mutableListOf<String>()
        val faces = states.all.map { it.first to it.second() }
        for (scale in scales) {
            val shade = WidgetShade(true, scale)
            shade.set()
            for ((name, face) in faces) for (size in WidgetSize.entries) {
                val card = shade.view(widgetViews(shade.app, face, size), size.widthDp, size.heightDp)
                for (text in card.all().filterIsInstance<TextView>().filter { t -> t.text.isNotEmpty() && t.visibility == View.VISIBLE && t.parents().all { it.visibility == View.VISIBLE } }) {
                    text.cut(card)?.let { cut += "$android, x$scale, $size, $name: \"${text.text}\" $it" }
                }
            }
        }
        assertEquals("", cut.joinToString("\n"))
    }

    @Test @Config(sdk = [28], qualifiers = "w411dp-h923dp-420dpi") fun onAnOldAndroid() = check("Android 9", listOf(1f, 1.3f, 2f))
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi") fun onANewAndroid() = check("Android 15", listOf(1f, 1.3f, 2f))
}
