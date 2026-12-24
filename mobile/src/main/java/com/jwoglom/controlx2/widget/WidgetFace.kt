package com.jwoglom.controlx2.widget

import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.PumpCard
import com.jwoglom.controlx2.pump.standstill
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.GlucoseUnit

// What the widget says, as plain data, before anything is drawn. It is made from the same PumpCard as the pump's notification, with the
// rules of its closed form, so that the two can never disagree: a headline comes before everything, an alarm stands in red, an old
// reading is grey, no sensor makes insulin on board the large number.

/** How a line of words is coloured. */
internal enum class Tone {
    /** As quiet words are. */
    MUTED,

    /** Amber: what stands there is not of this moment. */
    OLD,

    /** Red: an alarm of the pump. */
    ALARM,

    /** The pump is out of reach, or no link is tried. */
    WARNING,

    /** Nothing is wrong, and the pump has little to say yet. */
    ACCENT,
}

internal enum class Kind {
    /** Glucose, with its arrow. */
    READING,

    /** No sensor: insulin on board is the large number. */
    ON_BOARD,

    /** Words in place of numbers. */
    NOTICE,
}

internal data class WidgetFace(
    val kind: Kind,
    /** The large text: "7.2", "LOW", "1.85", "--". Not in a notice. */
    val figure: String? = null,
    /** "u", written smaller beside [figure]. */
    val figureUnit: String? = null,
    /** The zone of the figure. Null: not of this moment, so grey. Only for [Kind.READING]. */
    val range: GlucoseRange? = null,
    val trend: GlucoseTrend? = null,
    /** What can stand under the figure, the one that tells most first. The first of them that fits is written. */
    val under: List<String> = emptyList(),
    /** The same with the change since the reading before it, "+0.3 · 3 min ago". Only where it takes nothing from anything else. */
    val underWithChange: String? = null,
    val underTone: Tone = Tone.MUTED,
    /** The insulin on board beside the figure, when there is room: "1.85". */
    val onBoard: String? = null,
    /** What stands under it, the longest first. */
    val onBoardLabels: List<String> = emptyList(),
    /** Insulin on board is as of an earlier time, so it is grey. */
    val onBoardIsOld: Boolean = false,
    /** In place of insulin on board where there is none to show: why there is no glucose. */
    val besideNote: String? = null,
    val title: String? = null,
    val line: String? = null,
    val tone: Tone = Tone.MUTED,
    /** The last three hours, for a large widget. Null when there is no line to draw. */
    val chart: CardChart? = null,
    /** There is a line, and it is drawn when the screen comes on. Until then its room stays empty, so that nothing moves. */
    val isChartLater: Boolean = false,
    /** What stands in place of all of it at a size that has no room for [under]: an old number is never without its age. */
    val inPlace: WidgetFace? = null,
    val unit: GlucoseUnit = GlucoseUnit.MGDL,
    /** All of it in words, for TalkBack. */
    val spoken: String = "",
) {
    val hasChart: Boolean get() = chart != null || isChartLater

    /** The same without the picture of the last three hours, for a screen that is off. */
    fun withoutPicture(): WidgetFace = copy(chart = null, isChartLater = hasChart)
}

private fun notice(title: String, line: String?, tone: Tone) = WidgetFace(Kind.NOTICE, title = title, line = line, tone = tone, spoken = listOfNotNull(title, line).joinToString(". "))

/** What there is to show before the service has said anything: after a restart of the phone, or when the app has just begun. */
internal fun waitingFace() = notice("No reading yet", "Open the app", Tone.MUTED)

/** The link to the pump ended with the service. */
internal fun stoppedFace(): WidgetFace = standstill(LinkState.STOPPED)!!.let { notice(it.title, it.text, Tone.WARNING) }

internal fun widgetFace(card: PumpCard, chart: CardChart?, unit: GlucoseUnit): WidgetFace {
    val glucose = card.glucose
    val trouble = card.trouble
    val headline = card.headline
    // As in the closed notification: an alarm, or a headline, stands in place of the numbers.
    if (trouble != null && (headline != null || glucose == null)) return notice(trouble.title, trouble.line, Tone.ALARM)
    if (headline != null) return notice(headline, card.subline, if (card.isConnected) Tone.ACCENT else Tone.WARNING)

    val onBoard = card.onBoard
    // Insulin on board does not stand still, so an old number says when it was so.
    val at = card.numbersFrom?.let { " at $it" }.orEmpty()
    val spokenOnBoard = onBoard?.let { "$it units of insulin on board" + (card.numbersFrom?.let { from -> " at $from" } ?: "") }

    if (glucose == null) {
        return WidgetFace(
            Kind.ON_BOARD,
            figure = onBoard ?: "--", figureUnit = "u".takeIf { onBoard != null },
            under = if (onBoard == null) listOf("Insulin on board not known") else listOf("insulin on board$at", "insulin on board", "on board"),
            onBoardIsOld = card.areNumbersOld,
            besideNote = card.note,
            unit = unit,
            spoken = listOfNotNull(spokenOnBoard ?: "Insulin on board not known", card.note).joinToString(". "),
        )
    }

    val (under, tone) = when {
        trouble != null -> listOf(if (glucose.isCurrent) trouble.title else "${trouble.title}, ${glucose.age ?: glucose.state}") to Tone.ALARM
        glucose.isCurrent -> listOf(glucose.age ?: glucose.state) to Tone.MUTED
        glucose.isUnclear -> listOf(glucose.state) to Tone.OLD
        else -> listOfNotNull(listOfNotNull(glucose.state, glucose.age).joinToString(", "), glucose.age) to if (glucose.isStale) Tone.OLD else Tone.MUTED
    }
    val spoken = listOfNotNull(glucose.spoken, trouble?.let { listOfNotNull(it.title, it.line).joinToString(", ") }, spokenOnBoard).joinToString(". ")
    return WidgetFace(
        Kind.READING,
        figure = glucose.text,
        range = glucose.range,
        trend = glucose.trend,
        under = under,
        underWithChange = glucose.under.takeIf { glucose.change != null && glucose.age != null && glucose.isCurrent && trouble == null },
        underTone = tone,
        onBoard = onBoard,
        onBoardLabels = if (onBoard == null) emptyList() else listOf("on board$at", "on board").distinct(),
        onBoardIsOld = card.areNumbersOld,
        chart = chart?.takeIf { it.readings.size > 1 },
        inPlace = trouble?.takeIf { !glucose.isCurrent }?.let { notice(it.title, it.line, Tone.ALARM).copy(spoken = spoken) },
        unit = unit,
        spoken = spoken,
    )
}
