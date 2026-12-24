package com.jwoglom.controlx2.widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.SizeF
import kotlin.math.max
import kotlin.math.min

// What is shown in a room of so many dp, and how large. RemoteViews cannot measure, so all of it is worked out here, for exactly the sizes
// a widget has, with the letters of this phone and the user's text size. Everything grows with the room and nothing has steps, but for what
// comes and goes: insulin on board and the last three hours.

/** The room of a widget of 2 x 1 on a Pixel. It is what a widget is drawn for while the launcher has not said how large it is. */
internal val USUAL_ROOM = SizeF(172f, 104f)

/** Everything that is written, and in what size (all in dp, the user's text size included). */
internal data class WidgetLook(
    /** From the edge of the card to what stands in it. */
    val pad: Float,
    // The notice
    val title: String? = null,
    val titleSize: Float = 0f,
    val line: String? = null,
    val lineSize: Float = 0f,
    // The reading
    val figure: Float = 0f,
    val arrow: Float = 0f,
    val under: String? = null,
    val underSize: Float = 0f,
    /** Between the figure and what stands under it. */
    val underGap: Float = 0f,
    /** The words under the figure are as large as they have to be to be read. */
    val isUnderReadable: Boolean = true,
    /** Insulin on board has its own row under the words: the widget is high and narrow. */
    val isStacked: Boolean = false,
    /** The size of insulin on board. 0: it is not there. */
    val onBoardSize: Float = 0f,
    val onBoardGap: Float = 0f,
    val onBoardLabel: String? = null,
    /** Of the words beside insulin on board in a row of its own. In the row of the words they are as large as those. */
    val labelSize: Float = 0f,
    /** The words in the place of insulin on board, when there is no sensor. */
    val note: String? = null,
    /** The room of the last three hours. 0: they are not there. */
    val chartWidth: Float = 0f,
    val chartHeight: Float = 0f,
    val chartGap: Float = 0f,
) {
    val hasChart: Boolean get() = chartHeight > 0f
}

/**
 * The letters of this phone. A line of text has air above and below its letters, which at the size of the figure is as much as the whole
 * edge of the card. It is measured here and taken away in the views, so that a digit begins where the card's edge ends.
 */
internal class WidgetLetters(context: Context) {
    enum class Font(val family: String, val style: Int, val sample: String) {
        FIGURE("google-sans", Typeface.BOLD, "08H"), TITLE("google-sans-text", Typeface.BOLD, "Odl"), WORDS("google-sans-text", Typeface.NORMAL, "Odl")
    }

    /** [above] is the air over the letters, [body] from their top to the line they stand on, [below] what the line has under that. */
    data class Shape(val above: Float, val body: Float, val below: Float) {
        val line: Float get() = above + body + below
    }

    val fontScale: Float = context.resources.configuration.fontScale
    val density: Float = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun set(font: Font, dp: Float) {
        paint.typeface = Typeface.create(font.family, font.style)
        paint.fontFeatureSettings = if (font == Font.FIGURE) "tnum" else null
        paint.textSize = dp * density // at the size it is drawn in, because small letters are rounded to whole pixels
    }

    /** How wide the widest line of [text] is at a size of [dp]. */
    fun width(text: String, dp: Float, font: Font = Font.WORDS): Float {
        set(font, dp)
        return text.split('\n').maxOf { paint.measureText(it) } / density * 1.03f // the launcher rounds up, line by line
    }

    /** The same for a number and its smaller unit. */
    fun width(number: String, unit: String?, share: Float, dp: Float): Float =
        width(number, dp, Font.FIGURE) + if (unit != null) width(" $unit", dp * share, Font.FIGURE) else 0f

    fun shape(font: Font, dp: Float): Shape {
        set(font, dp)
        val metrics = paint.fontMetricsInt
        val letters = Rect().also { paint.getTextBounds(font.sample, 0, font.sample.length, it) }
        // A pixel is left at both ends for soft edges
        val above = (letters.top - 1 - metrics.ascent).coerceAtLeast(0)
        val body = letters.bottom.coerceAtLeast(0) + 1 - metrics.ascent - above
        return Shape(above / density, body / density, (metrics.descent - metrics.ascent - above - body).coerceAtLeast(0) / density)
    }
}

/** [low] at a height of [from], [high] at [to], and evenly between them. */
private fun grow(height: Float, from: Float, to: Float, low: Float, high: Float): Float = low + (high - low) * ((height - from) / (to - from)).coerceIn(0f, 1f)

/** The round corners need more room on a large card than on a small one. */
internal fun padOf(room: SizeF): Float = grow(min(room.width, room.height), 50f, 224f, 10f, 18f)

internal const val UNIT_SHARE = 0.68f
internal const val FIGURE_UNIT_SHARE = 0.55f
internal const val CHART_FROM_WIDTH = 150f
internal const val CHART_FROM_HEIGHT = 84f
internal const val CHART_LEAST = 26f
private const val ON_BOARD_FROM_WIDTH = 158f

/** From here on the largest figure has room for insulin on board beside it. */
private const val BESIDE_FROM_WIDTH = 230f

/** Of the figure. Its picture has a little air at its edges. */
private const val ARROW_SHARE = 0.66f
internal const val ARROW_GAP = 4f
internal const val LABEL_GAP = 6f
private const val BESIDE_GAP = 12f
private const val MIN_TITLE = 11f
private const val MIN_WORDS = 10.5f
private const val MIN_FIGURE = 14f

/** What is shown of [face] in this room. */
internal fun shownAt(face: WidgetFace, room: SizeF, letters: WidgetLetters): WidgetFace =
    face.inPlace?.takeIf { !look(face, room, letters).isUnderReadable } ?: face

internal fun look(face: WidgetFace, room: SizeF, letters: WidgetLetters): WidgetLook =
    if (face.kind == Kind.NOTICE) noticeLook(face, room, letters)
    else {
        val plain = readingLook(face, room, letters)
        // The change is an extra. It is written where everything else stays as it is without it, to the letter and to the dp.
        face.underWithChange?.let { readingLook(face.copy(under = listOf(it)), room, letters) }?.takeIf { it.copy(under = plain.under) == plain && it.under == face.underWithChange } ?: plain
    }

/** [text] in two lines of about the same length: at its comma if it has one, else between two words. */
private fun inTwoLines(text: String, letters: WidgetLetters, font: WidgetLetters.Font): String? {
    if (", " in text) return text.replaceFirst(", ", "\n")
    return text.indices.filter { text[it] == ' ' }.map { text.replaceRange(it, it + 1, "\n") }.minByOrNull { letters.width(it, 20f, font) }
}

/** The size at which [text] fits into [width], at most [dp]. */
private fun WidgetLetters.fit(text: String, dp: Float, width: Float, font: WidgetLetters.Font = WidgetLetters.Font.WORDS): Float =
    width(text, dp, font).let { if (it <= width) dp else dp * max(width, 0f) / it * 0.99f }

private fun noticeLook(face: WidgetFace, room: SizeF, letters: WidgetLetters): WidgetLook {
    val pad = padOf(room)
    val width = room.width - 2 * pad
    val height = room.height - 2 * pad
    val scale = min(letters.fontScale, 1.3f)
    val wanted = (if (room.height < 104f) grow(room.height, 50f, 104f, 15f, 20f) else grow(room.height, 104f, 224f, 20f, 27f)) * scale
    val font = WidgetLetters.Font.TITLE
    val title = face.title.orEmpty()
    val line = face.line?.takeIf { it.isNotEmpty() }
    fun height(text: String, dp: Float, font: WidgetLetters.Font) = letters.shape(font, dp).line * text.split('\n').size

    /** The title as large as it can be in one line, or in two where that makes it clearly larger. */
    fun titleAt(dp: Float): Pair<String, Float> {
        val one = title to letters.fit(title, dp, width, font)
        val two = inTwoLines(title, letters, font)?.let { it to letters.fit(it, dp, width, font) }
        return if (two != null && one.second < 0.8f * dp && two.second > one.second * 1.1f) two else one
    }

    fun lineAt(dp: Float): Pair<String, Float>? {
        if (line == null) return null
        val one = line to letters.fit(line, dp, width)
        if (one.second >= max(MIN_WORDS, 0.85f * dp)) return one
        val two = inTwoLines(line, letters, WidgetLetters.Font.WORDS)?.let { it to letters.fit(it, dp, width) }
        return listOfNotNull(two, one).firstOrNull { it.second >= MIN_WORDS }
    }

    var dp = wanted
    while (dp > max(MIN_TITLE, wanted * 0.7f)) {
        val (words, size) = titleAt(dp)
        for (lineSize in listOf(dp * 0.72f, dp * 0.6f, MIN_WORDS).filter { it >= MIN_WORDS }) {
            val (under, underSize) = lineAt(lineSize) ?: continue
            if (height(words, size, font) + height(under, underSize, WidgetLetters.Font.WORDS) + 2f <= height) {
                return WidgetLook(pad, title = words, titleSize = size, line = under, lineSize = underSize)
            }
        }
        dp *= 0.95f
    }
    // Without the line, and then the title as large as it can be
    dp = wanted
    while (dp > MIN_TITLE && titleAt(dp).let { (words, size) -> height(words, size, font) } > height) dp *= 0.95f
    return titleAt(max(dp, MIN_TITLE)).let { (words, size) -> WidgetLook(pad, title = words, titleSize = size) }
}

/** The row of words under the figure. [label] stands at its other end, under insulin on board. */
private data class Words(val under: String?, val size: Float, val label: String?, val isReadable: Boolean = true)

/**
 * The first way to say it that fits at a readable size: with what stands beside it if that is possible at all, and the ways that say
 * most before the others.
 * @param canWrap two lines are possible, where one is not
 * @param canAlwaysWrap there is so much height that two lines are better than to leave something out
 */
private fun wordsFor(under: List<String>, labels: List<String>, wanted: Float, width: Float, canWrap: Boolean, canAlwaysWrap: Boolean, letters: WidgetLetters): Words {
    if (under.isEmpty()) return Words(null, 0f, null)
    fun sizeWith(text: String, label: String?): Float {
        val room = if (label == null) width else width - BESIDE_GAP
        val needs = letters.width(text, wanted) + if (label != null) letters.width(label, wanted) else 0f
        return if (needs <= room) wanted else wanted * room / needs * 0.99f
    }
    fun lines(text: String): List<String> = listOfNotNull(text, if (canAlwaysWrap) inTwoLines(text, letters, WidgetLetters.Font.WORDS) else null)
    for (some in listOf(labels, listOf(null)).filter { it.isNotEmpty() }) {
        for (text in under) for (words in lines(text)) {
            for (label in some) {
                // Small letters are only taken where nothing shorter is left to say
                val least = if (label == some.last()) MIN_WORDS else max(MIN_WORDS, wanted * 0.9f)
                val size = sizeWith(words, label)
                if (size >= least) return Words(words, size, label)
            }
        }
    }
    val last = under.last().let { if (canWrap) inTwoLines(it, letters, WidgetLetters.Font.WORDS) ?: it else it }
    val size = max(sizeWith(last, null), 9f)
    return Words(last, size, null, isReadable = size >= MIN_WORDS)
}

private fun readingLook(face: WidgetFace, room: SizeF, letters: WidgetLetters): WidgetLook {
    val pad = padOf(room)
    val width = room.width - 2 * pad
    val height = room.height - 2 * pad
    val scale = letters.fontScale
    val isHigh = room.height >= CHART_FROM_HEIGHT
    val hasChart = isHigh && room.width >= CHART_FROM_WIDTH && face.hasChart
    val hasBeside = room.width >= if (isHigh) CHART_FROM_WIDTH else ON_BOARD_FROM_WIDTH
    val isStacked = hasBeside && room.height >= 150f && room.width < min(BESIDE_FROM_WIDTH, 1.15f * room.height)
    val onBoard = face.onBoard?.takeIf { hasBeside }
    val labels = if (onBoard != null) face.onBoardLabels else listOfNotNull(face.besideNote.takeIf { hasBeside })

    val largest = 64f * min(scale, 1.15f) * if (hasChart) 1f else 1.25f
    val wantedWords = grow(room.height, 50f, 224f, 11.5f, 17f) * min(scale, 1.35f) * if (hasChart) 1f else grow(room.height, 60f, 104f, 1f, 1.12f)
    var underGap = grow(room.height, 50f, 224f, 4.5f, 9f)
    val chartGap = grow(room.height, 84f, 224f, 5f, 11f)
    // Larger letters take their room from the chart, not from the figure
    val chartWanted = if (!hasChart) 0f else max(CHART_LEAST, room.height / min(scale, 1.35f) * if (isStacked) grow(room.height, 150f, 224f, 0.27f, 0.34f) else grow(room.height, 84f, 224f, 0.26f, 0.46f))

    // The row of insulin on board under the words
    var stackedLabel: String? = null
    var stackedSize = 0f
    var stackedHeight = 0f
    var labelSize = wantedWords
    val onBoardGap = grow(room.height, 150f, 224f, 8f, 13f)
    if (isStacked && labels.isNotEmpty()) {
        if (onBoard != null) {
            val wanted = grow(room.height, 150f, 344f, 21f, 34f) * min(scale, 1.2f)
            // The words beside it stay as long as they can be read, and both give a little for that
            search@ for (label in labels) for (percent in 100 downTo 78) {
                val part = percent / 100f
                val size = letters.fit(label, wantedWords, width - LABEL_GAP - letters.width(onBoard, "u", UNIT_SHARE, wanted * part))
                val isLast = label == labels.last() && percent == 78
                if (size >= if (isLast) MIN_WORDS else max(MIN_WORDS, 0.85f * wantedWords)) {
                    stackedLabel = label
                    labelSize = size
                    stackedSize = wanted * part
                    break@search
                }
            }
            if (stackedLabel == null) {
                stackedSize = wanted
                while (stackedSize > 14f && letters.width(onBoard, "u", UNIT_SHARE, stackedSize) > width) stackedSize *= 0.97f
            }
            stackedHeight = onBoardGap + letters.shape(WidgetLetters.Font.FIGURE, stackedSize).body
        } else {
            labelSize = letters.fit(labels.last(), wantedWords, width)
            stackedLabel = labels.last().takeIf { labelSize >= MIN_WORDS }
            if (stackedLabel != null) stackedHeight = onBoardGap + letters.shape(WidgetLetters.Font.WORDS, labelSize).body
        }
    }

    // Where there is a chart under it, the "g" of the last row needs its room too
    if (hasChart && stackedLabel != null) stackedHeight += letters.shape(WidgetLetters.Font.WORDS, labelSize).below

    // How high the words are. The last line of a widget without a chart ends where its letters stand, as the figure begins at their top.
    fun heightOf(words: Words): Float {
        if (words.under == null) return 0f
        val shape = letters.shape(WidgetLetters.Font.WORDS, words.size)
        return shape.line * words.under.count { it == '\n' } + shape.body + if (hasChart || stackedHeight > 0f) shape.below else 0f
    }
    val body = letters.shape(WidgetLetters.Font.FIGURE, 40f).body / 40f
    // Large numbers stand further from the words
    val air = if (hasChart) 0f else 0.07f
    fun figureIn(words: Words) = (height - heightOf(words) - (if (words.under != null) underGap else 0f) - stackedHeight - if (hasChart) chartGap + chartWanted else 0f) / (body + air)

    fun wordsAt(wanted: Float) = wordsFor(face.under, if (isStacked) emptyList() else labels, wanted, width, canWrap = isHigh, canAlwaysWrap = room.height >= 150f, letters)
    var words = wordsAt(wantedWords)
    // The words are never as large as the figure
    while (words.size > 0.5f * min(figureIn(words), largest) && words.size > MIN_WORDS + 0.5f) {
        words = wordsAt(max(words.size * 0.96f, MIN_WORDS))
    }

    // The figure is as large as its height allows, and then as its row does, with insulin on board about half as large beside it
    val number = face.figure.orEmpty()
    val isBeside = !isStacked && onBoard != null && words.label != null
    val arrowShare = if (face.trend != null) ARROW_SHARE else 0f
    val onBoardMost = 34f * min(scale, 1.15f)
    fun rowWidth(figure: Float, beside: Float): Float =
        letters.width(number, face.figureUnit, FIGURE_UNIT_SHARE, figure) + (if (arrowShare > 0f) figure * arrowShare + ARROW_GAP else 0f) +
            if (isBeside) BESIDE_GAP + letters.width(onBoard!!, "u", UNIT_SHARE, beside) else 0f
    var figure = min(figureIn(words), largest).coerceAtLeast(MIN_FIGURE)
    var share = 0.56f
    fun beside() = min(max(figure * share, 13f), onBoardMost)
    while (rowWidth(figure, beside()) > width && (figure > MIN_FIGURE || share > 0.44f)) if (isBeside && share > 0.46f) share -= 0.01f else figure *= 0.985f

    underGap += air * figure

    // The chart takes what is left. Without one, a little of it goes between the lines and the rest above and below.
    val used = letters.shape(WidgetLetters.Font.FIGURE, figure).body + (if (words.under != null) underGap else 0f) + heightOf(words) + stackedHeight
    val left = height - used
    val chartHeight = if (hasChart) left - chartGap else 0f
    if (!hasChart && words.under != null) underGap += min(left * 0.7f, 0.1f * figure).coerceAtLeast(0f)
    return WidgetLook(
        pad, figure = figure, arrow = figure * arrowShare, under = words.under, underSize = words.size, underGap = underGap, isUnderReadable = words.isReadable,
        isStacked = isStacked && stackedHeight > 0f,
        onBoardSize = if (isBeside) beside() else stackedSize, onBoardGap = onBoardGap,
        onBoardLabel = if (onBoard == null) null else if (isStacked) stackedLabel else words.label,
        labelSize = labelSize,
        note = if (onBoard != null) null else if (isStacked) stackedLabel else words.label,
        chartWidth = if (hasChart) width else 0f, chartHeight = chartHeight, chartGap = chartGap,
    )
}
