package com.jwoglom.controlx2.widget

import com.jwoglom.controlx2.pump.cards.CardSpace
import com.jwoglom.controlx2.pump.cards.lineHeight
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

// What is shown at which size, and how large it is written. RemoteViews cannot measure, and a launcher only tells which of the sizes it
// has picked, so every size is worked out here from its smallest room, with the user's text size. The widget is never smaller than that.

/** The sizes the widget is drawn for. A launcher takes the largest one that fits into the room the widget has. */
internal enum class WidgetSize(
    val widthDp: Float, val heightDp: Float,
    /** Insulin on board stands beside the figure. */
    val hasOnBoard: Boolean,
    /** The last three hours stand under it. */
    val hasChart: Boolean,
    /** Two rows high but narrow: a larger figure, and the words may take two lines. */
    val isTall: Boolean = false,
) {
    SMALL(120f, 52f, hasOnBoard = false, hasChart = false),
    TALL(120f, 100f, hasOnBoard = false, hasChart = false, isTall = true),
    WIDE(190f, 52f, hasOnBoard = true, hasChart = false),
    WIDE_270(270f, 52f, hasOnBoard = true, hasChart = false),

    // Wider ones draw their chart anew, so that its line is not stretched much when the widget is a little wider than the size it was drawn for.
    CHART_190(190f, 120f, hasOnBoard = true, hasChart = true),
    CHART_230(230f, 120f, hasOnBoard = true, hasChart = true),
    CHART_270(270f, 120f, hasOnBoard = true, hasChart = true),
    CHART_310(310f, 120f, hasOnBoard = true, hasChart = true),
    CHART_350(350f, 120f, hasOnBoard = true, hasChart = true);

    val contentWidth: Float get() = widthDp - 2 * PAD_H
    val contentHeight: Float get() = heightDp - 2 * PAD_V
}

/** What a launcher does: the largest size that fits, and the smallest when none does. */
internal fun sizeFor(widthDp: Float, heightDp: Float): WidgetSize =
    WidgetSize.entries.filter { it.widthDp <= widthDp && it.heightDp <= heightDp }.maxWithOrNull(compareBy({ it.widthDp * it.heightDp }, { it.widthDp }))
        ?: WidgetSize.SMALL

internal const val PAD_H = 10f
internal const val PAD_V = 6f
internal const val CHART_HEIGHT = 48f
private const val CHART_GAP = 4f
private const val ARROW = 20f
private const val ARROW_BIG = 30f
private const val ARROW_GAP = 4f
private const val BESIDE_GAP = 10f
private const val UNIT_SHARE = 0.55f

/** Everything that is written, and in what size (in dp, the user's text size included). */
internal data class WidgetLook(
    val size: WidgetSize,
    // The notice
    val title: Float = 0f,
    val line: String? = null,
    val lineSize: Float = 0f,
    // The reading
    val figure: Float = 0f,
    val arrow: Float = 0f,
    val under: String? = null,
    val underSize: Float = 0f,
    val underLines: Int = 1,
    /** The words under the figure are as large as they have to be to be read. */
    val isUnderReadable: Boolean = true,
    val onBoardSize: Float = 0f,
    val onBoardLabel: String? = null,
    val labelSize: Float = 0f,
    /** The words in the place of insulin on board, when there is no sensor. */
    val note: String? = null,
    val hasChart: Boolean = false,
)

private fun CardSpace.fit(text: String, dp: Float, room: Float, isBold: Boolean = false): Float = width(text, dp, isBold).let { if (it <= room) dp else dp * room / it }

/** What is shown of [face] at this size. */
internal fun shownAt(face: WidgetFace, size: WidgetSize, space: CardSpace): WidgetFace =
    face.inPlace?.takeIf { !look(face, size, space).isUnderReadable } ?: face

internal fun look(face: WidgetFace, size: WidgetSize, space: CardSpace): WidgetLook =
    if (face.kind == Kind.NOTICE) noticeLook(face, size, space) else readingLook(face, size, space)

private fun noticeLook(face: WidgetFace, size: WidgetSize, space: CardSpace): WidgetLook {
    val room = size.contentWidth
    val height = size.contentHeight
    val title = face.title.orEmpty()
    val wanted = min(15f * space.fontScale, if (size.isTall || size.hasChart) 19f else 17f)
    val lineWanted = min(12f * space.fontScale, 15.5f)
    val line = face.line?.takeIf { it.isNotEmpty() }
    val lineSize = line?.let { space.fit(it, lineWanted, room).takeIf { s -> s >= MIN_LINE } }
    fun lines(dp: Float) = ceil(space.width(title, dp) * 1.1f / room).toInt().coerceAtLeast(1)
    fun needs(dp: Float, withLine: Boolean) = lineHeight(dp) * lines(dp) + if (withLine) lineHeight(lineSize!!) + 1f else 0f

    var dp = wanted
    while (dp > MIN_TITLE && (lines(dp) > 2 || needs(dp, lineSize != null) > height)) dp *= 0.94f
    if (needs(dp, lineSize != null) <= height && lines(dp) <= 2) return WidgetLook(size, title = dp, line = line.takeIf { lineSize != null }, lineSize = lineSize ?: 0f)
    // Without the line, and then the title as large as it can be
    dp = wanted
    while (dp > MIN_TITLE && (lines(dp) > 2 || needs(dp, false) > height)) dp *= 0.94f
    return WidgetLook(size, title = max(dp, MIN_TITLE))
}

private const val MIN_TITLE = 11f
private const val MIN_LINE = 10f
private const val MIN_UNDER = 10.5f

private fun readingLook(face: WidgetFace, size: WidgetSize, space: CardSpace): WidgetLook {
    val fs = space.fontScale
    val width = size.contentWidth
    val hasChart = size.hasChart && face.chart != null
    val textHeight = size.contentHeight - if (hasChart) CHART_HEIGHT + CHART_GAP else 0f
    val figure = face.figure.orEmpty()
    val isOnBoard = face.kind == Kind.ON_BOARD

    val wantedFigure = min((if (size.isTall) 40f else if (size.hasChart) 30f else 28f) * fs, if (size.isTall) 48f else if (size.hasChart) 36f else 34f)
    val wantedUnder = min((if (size.isTall) 13f else 12f) * fs, if (size.isTall) 17f else 15.5f)
    val arrowSize = if (face.trend == null) 0f else if (size.isTall) ARROW_BIG else ARROW
    val arrowWidth = if (arrowSize > 0f) arrowSize + ARROW_GAP else 0f

    // Beside the figure: insulin on board, or in its place, with no sensor, why there is none.
    // They stand at the right of the same row, so they are no higher than what the row has
    val besideWanted = min(20f * min(fs, 1.2f), 24f)
    val labelWanted = 11f * min(fs, 1.3f)
    val besideScale = min(1f, textHeight / (lineHeight(besideWanted) + lineHeight(labelWanted)))
    val besideSize = besideWanted * besideScale
    val labelSize = max(labelWanted * besideScale, MIN_UNDER_FLOOR)
    var onBoardLabel: String? = null
    var note: String? = null
    var besideWidth = 0f
    if (size.hasOnBoard && face.onBoard != null) {
        onBoardLabel = face.onBoardLabels.firstOrNull { space.width(it, labelSize, isBold = false) <= width * 0.42f } ?: face.onBoardLabels.lastOrNull()
        besideWidth = max(space.figureWidth(face.onBoard, "u", besideSize), onBoardLabel?.let { space.width(it, labelSize, isBold = false) } ?: 0f)
    } else if (size.hasOnBoard && face.besideNote != null && space.width(face.besideNote, labelSize, isBold = false) <= width * 0.4f) {
        note = face.besideNote
        besideWidth = space.width(note, labelSize, isBold = false)
    }
    val room = width - if (besideWidth > 0f) besideWidth + BESIDE_GAP else 0f

    // The figure takes what the beside leaves and what its height allows
    fun figureWidth(dp: Float) = if (isOnBoard && face.figureUnit != null) space.figureWidth(figure, face.figureUnit, dp, UNIT_SHARE) else space.width(figure, dp, family = "google-sans")
    var figureSize = wantedFigure
    val figureRoom = room - arrowWidth
    if (figureWidth(figureSize) > figureRoom) figureSize *= figureRoom / figureWidth(figureSize)

    // What stands under it: the first of the ways to say it that fits at a readable size. The last one is made to fit, in two lines where there is room.
    val maxLines = if (size.isTall || hasChart) 2 else 1
    var under: String? = null
    var underSize = 0f
    var underLines = 1
    var isUnderReadable = true
    for ((i, candidate) in face.under.withIndex()) {
        val oneLine = space.fit(candidate, wantedUnder, room)
        val twoLines = space.fit(candidate, wantedUnder, room * 2f / 1.1f)
        val isLast = i == face.under.lastIndex
        when {
            oneLine >= MIN_UNDER -> { under = candidate; underSize = oneLine }
            maxLines == 2 && twoLines >= MIN_UNDER -> { under = candidate; underSize = twoLines; underLines = 2 }
            isLast -> { under = candidate; underSize = max(if (maxLines == 2) twoLines else oneLine, MIN_UNDER_FLOOR); underLines = maxLines; isUnderReadable = false }
        }
        if (under != null) break
    }

    // All of it in the height there is. Its height is that of the lines, and of the arrow if that is higher.
    fun height(figureDp: Float, underDp: Float) = max(lineHeight(figureDp), arrowSize) + (if (under != null) lineHeight(underDp) * underLines else 0f)
    val need = height(figureSize, underSize)
    if (need > textHeight) {
        val k = textHeight / need
        figureSize *= k
        underSize *= k
        // The arrow does not shrink, so the figure may have to give a little more
        while (height(figureSize, underSize) > textHeight && figureSize > MIN_FIGURE) { figureSize *= 0.96f; underSize *= 0.98f }
    }
    // In two lines it breaks where the words do: "Old reading" and "27 min ago"
    if (underLines == 2) under = under?.replace(", ", "\n")
    return WidgetLook(
        size, figure = figureSize, arrow = arrowSize, under = under, underSize = underSize, underLines = underLines, isUnderReadable = isUnderReadable,
        onBoardSize = besideSize, onBoardLabel = onBoardLabel, labelSize = labelSize, note = note, hasChart = hasChart,
    )
}

private const val MIN_FIGURE = 16f
private const val MIN_UNDER_FLOOR = 9f
