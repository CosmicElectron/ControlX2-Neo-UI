package com.jwoglom.controlx2.test.snapshots

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import kotlin.math.hypot

/** A written thing on a round screen, and how far from the edge of the circle its nearest corner is. */
data class EdgeSpot(val text: String, val gapDp: Float)

/**
 * Where written things come nearer to the round edge than [marginDp].
 *
 * Only what is wholly on the screen counts: a row of a list that the edge cuts off is meant to be cut. The clock follows the edge
 * on purpose. A box is a little wider than its glyphs, so the corner is the strict measure.
 */
fun ComposeContentTestRule.edgeSpots(marginDp: Float, density: Float): List<EdgeSpot> {
    val root = onRoot(useUnmergedTree = true).fetchSemanticsNode()
    val box = root.boundsInRoot
    val radius = minOf(box.width, box.height) / 2f
    val cx = box.left + box.width / 2f
    val cy = box.top + box.height / 2f
    val found = mutableListOf<EdgeSpot>()
    fun walk(n: SemanticsNode) {
        val words = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
        val b = n.boundsInRoot
        val whole = b.left >= box.left && b.right <= box.right && b.top >= box.top && b.bottom <= box.bottom
        if (words != null && words.isNotBlank() && whole && b.width > 0 && !words.matches(Regex("\\d{1,2}:\\d\\d"))) {
            val far = listOf(b.left to b.top, b.right to b.top, b.left to b.bottom, b.right to b.bottom).maxOf { (x, y) -> hypot(x - cx, y - cy) }
            val gap = (radius - far) / density
            if (gap < marginDp) found += EdgeSpot(words, gap)
        }
        n.children.forEach(::walk)
    }
    walk(root)
    return found
}
