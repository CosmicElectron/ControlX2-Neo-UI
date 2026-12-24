package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// A tap on the place of "Review" must never give a bolus, however often it is repeated. So the question looks for a place on the screen, and an
// order of its two buttons, in which "Deliver" lies somewhere else.

/** What is drawn of the question's card: where it stands, and whether "Deliver" is the lower one of the two buttons. */
internal data class QuestionPlace(val y: Int, val isDeliverBelow: Boolean = false)

/**
 * In the middle, unless "Deliver" would come to lie on [taken], the button that was tapped just before. Then as far above it as it takes, or
 * below it. Where the window is too low for either, "Deliver" changes places with "Go back".
 *
 * @param upper where "Deliver" lies in the card as the upper button, [lower] as the lower one
 * @param spare how far the card may stand out of the window. It has empty room around it.
 */
internal fun placeOfQuestion(height: Int, card: Int, upper: IntRange, lower: IntRange, taken: IntRange, gap: Int, spare: Int): QuestionPlace {
    val middle = (height - card) / 2
    val allowed = minOf(middle, -spare)..maxOf(middle, height + spare - card)
    fun covered(y: Int, slot: IntRange) = minOf(y + slot.last, taken.last) - maxOf(y + slot.first, taken.first)
    val places = buildList {
        for (away in listOf(gap, 0)) for (slot in listOf(upper, lower)) {
            for (y in listOf(middle, taken.first - away - slot.last, taken.last + away - slot.first)) {
                if (y in allowed && covered(y, slot) <= -away) return QuestionPlace(y, slot === lower)
                add(QuestionPlace(y.coerceIn(allowed), slot === lower))
            }
        }
    }
    return places.minBy { covered(it.y, if (it.isDeliverBelow) lower else upper) }
}

@Stable
internal class QuestionPlaces {
    var isDeliverBelow by mutableStateOf(false)

    /** Found once for a card of this size. When the card is scrolled its buttons move, and it must not run after them. */
    var found: Pair<List<Int?>, QuestionPlace>? = null
}

private val UpperTop = HorizontalAlignmentLine(::minOf)
private val UpperBottom = HorizontalAlignmentLine(::maxOf)
private val LowerTop = HorizontalAlignmentLine(::minOf)
private val LowerBottom = HorizontalAlignmentLine(::maxOf)
private val DeliverStart = VerticalAlignmentLine(::minOf)
private val DeliverEnd = VerticalAlignmentLine(::maxOf)

/** "Deliver" and "Go back", one above the other in the order that [placedAwayFrom] has found. It learns from here where both orders would put "Deliver". */
@Composable
internal fun DeliverAndBack(places: QuestionPlaces, deliver: @Composable () -> Unit, back: @Composable () -> Unit) {
    Layout(contents = listOf(deliver, back)) { (yes, no), constraints ->
        val one = yes.first().measure(constraints)
        val other = no.first().measure(constraints)
        val between = 8.dp.roundToPx()
        val height = one.height + between + other.height
        val lines = mapOf<AlignmentLine, Int>(UpperTop to 0, UpperBottom to one.height, LowerTop to height - one.height, LowerBottom to height, DeliverStart to 0, DeliverEnd to one.width)
        layout(maxOf(one.width, other.width), height, lines) {
            val isBelow = places.isDeliverBelow
            one.place(0, if (isBelow) height - one.height else 0)
            other.place(0, if (isBelow) 0 else height - other.height)
        }
    }
}

/** Puts the card where "Deliver" keeps out of [taken]: beside it, as on a phone on its side, or else above or below it. */
internal fun Modifier.placedAwayFrom(taken: Rect?, places: QuestionPlaces, spare: Dp = 24.dp) = layout { measurable, constraints ->
    val card = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val height = constraints.maxHeight
    layout(constraints.maxWidth, height) {
        val at = coordinates?.positionInRoot()
        val origin = at?.y
        var place = QuestionPlace((height - card.height) / 2)
        val gap = 8.dp.roundToPx()
        val start = (at?.x ?: 0f) + (constraints.maxWidth - card.width) / 2
        val isBeside = taken != null && card[DeliverStart] != AlignmentLine.Unspecified &&
            (start + card[DeliverStart] - gap >= taken.right || start + card[DeliverEnd] + gap <= taken.left)
        if (taken != null && !isBeside && origin != null && card[UpperTop] != AlignmentLine.Unspecified) {
            val from = (taken.top - origin).toInt()
            val to = (taken.bottom - origin).roundToInt()
            val key = listOf(height, card.height, from, to)
            place = places.found?.takeIf { it.first == key }?.second ?: placeOfQuestion(
                height, card.height, card[UpperTop]..card[UpperBottom], card[LowerTop]..card[LowerBottom], from..to, gap = gap, spare = spare.roundToPx(),
            ).also { places.found = key to it }
        }
        places.isDeliverBelow = place.isDeliverBelow
        card.place((constraints.maxWidth - card.width) / 2, place.y)
    }
}
