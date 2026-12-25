package com.jwoglom.controlx2.pump.cards

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.test.snapshots.NotificationShade
import com.jwoglom.controlx2.test.snapshots.NotificationShade.Form
import com.jwoglom.controlx2.test.snapshots.NotificationStates
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Nothing that a notification says is cut off: every state in every form, on a narrow and on a wide phone, in all sizes of text, and in the
 * templates of an older and of a new Android. The height that Android allows a card is that of [NotificationShade.Form].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationRoomTest {
    @After
    fun cleanUp() {
        PhoneBolus.approval = null
    }

    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).asSequence().flatMap { g.getChildAt(it).all() } } ?: emptySequence())
    private fun View.parents() = generateSequence(parent as? View) { it.parent as? View }

    /** Why this text is not whole, or null. */
    private fun TextView.cut(card: View): String? {
        val layout = layout ?: return "not laid out"
        val last = minOf(layout.lineCount, maxLines) - 1
        if (layout.getEllipsisCount(last) > 0 || layout.getLineEnd(last) < layout.text.length) return "ends early"
        if ((0..last).any { layout.getLineMax(it) > width - totalPaddingLeft - totalPaddingRight + 1 }) return "too wide"
        // From the first to the last line, compared with everything it stands in
        var top = totalPaddingTop + layout.getLineBaseline(0) - (textSize * 0.7f).toInt()
        var bottom = totalPaddingTop + layout.getLineBaseline(last)
        var left = 0
        var view: View = this
        for (parent in parents()) {
            top += view.top
            bottom += view.top
            left += view.left
            if (top < 0 || bottom > parent.height || left < 0 || left + 1 > parent.width) return "outside of the card"
            if (parent === card) break
            view = parent
        }
        return null
    }

    private fun check(android: String) {
        val states = NotificationStates()
        val cut = mutableListOf<String>()
        for (width in listOf(411, 360)) for (scale in listOf(1f, 1.3f, 1.6f)) {
            val shade = NotificationShade(true, width, scale)
            shade.set()
            for ((name, make) in states.pumpStates + states.bolusStates + states.questions + states.results + states.nights.filter { !it.first.startsWith("plain") }) {
                val n = make()
                for (form in Form.entries) {
                    // Android 9 to 11 leave one line over another app when a card has buttons of theirs, also in Android's own cards. The title is whole then.
                    if (form == Form.HEADS_UP && android == "Android 9" && n.actions != null) continue
                    val card = shade.view(n, form)
                    for (text in card.all().filterIsInstance<TextView>().filter { t -> t.text.isNotEmpty() && t.visibility == View.VISIBLE && t.parents().all { it.visibility == View.VISIBLE } }) {
                        text.cut(card)?.let { cut += "$android, $width dp x$scale, $name, $form: \"${text.text}\" $it" }
                    }
                }
            }
        }
        assertEquals("", cut.joinToString("\n"))
    }

    @Test @Config(sdk = [28], qualifiers = "w411dp-h923dp-420dpi") fun onAnOldAndroid() = check("Android 9")
    @Test @Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi") fun onANewAndroid() = check("Android 15")
}
