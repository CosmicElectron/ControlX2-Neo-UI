package com.jwoglom.controlx2.pump.cards

import android.app.PendingIntent
import android.content.Context
import android.util.TypedValue
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.text
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords

private fun RemoteViews.textSize(id: Int, dp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp)

private fun wordFor(units: String) = if (units == "1.00") "unit" else "units"

// --- A bolus under way -------------------------------------------------------------------------------------------------------------

/** The first of these that fits in the size that is wanted. If none does, the last one gets smaller. */
private fun RemoteViews.line(space: CardSpace, id: Int, texts: List<String>, sp: Float, maxDp: Float, room: Float, isBold: Boolean = false) {
    val text = texts.firstOrNull { space.width(it, (sp * space.fontScale).coerceAtMost(maxDp), isBold) <= room } ?: texts.last()
    text(id, text, space.size(text, sp, maxDp, room, isBold))
}

/** The drop, a figure and a line, closed. From the first moment of a bolus to its result everything keeps its place. */
private fun closed(context: Context, drop: DropLook, figure: CharSequence, spoken: String, lines: List<String>, lineColor: Int, button: String?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_closed)
    val buttonSize = button?.let { space.size(it, 15f, 21f) } ?: 0f
    val buttonWidth = button?.let { maxOf(72f, space.width(it, buttonSize) + 32f) + 8f } ?: 0f
    val dropHeight = if (space.isLow) 40f else 46f
    val dropWidth = dropHeight * DROP_ASPECT + 12.5f
    // The figure, the line and the button come first. The drop only where there is room left.
    val hasDrop = space.closedDp - buttonWidth >= dropWidth + 66f * space.fontScale && (space.fontScale <= 1.35f || button == null)
    val room = space.closedDp - buttonWidth - (if (hasDrop) dropWidth else 0f)
    v.drop(context, drop.takeIf { hasDrop }, dropHeight)
    v.text(R.id.dose, figure, space.size("$figure", 19f, if (space.isLow) 18.5f else 22f, room))
    v.setContentDescription(R.id.dose, spoken)
    v.line(space, R.id.state, lines, 13f, if (space.isLow) 14.5f else 16.5f, room)
    v.textColor(context, R.id.state, lineColor)
    v.text(R.id.stop, button, buttonSize)
    return v
}

internal fun bolusClosed(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val button = if (card.stop != null && stop != null) card.stop else null
    val color = if (card.isSerious) R.color.nt_danger else if (card.advice != null) R.color.nt_high else R.color.nt_text_secondary
    val v = closed(context, card.drop, figure(card.dose, "u"), "Bolus of ${card.dose} ${wordFor(card.dose)}", card.short, color, button)
    v.setContentDescription(R.id.state, card.advice?.title ?: listOfNotNull(card.state, card.details.firstOrNull()).joinToString(". "))
    if (button != null) {
        v.stopStyle(context, R.id.stop, R.id.stop, null, card.stop)
        v.setOnClickPendingIntent(R.id.stop, stop)
    }
    return v
}

/** What has not begun is cancelled, and that is less of a matter than to stop it. So it is on the bolus page. */
private fun RemoteViews.stopStyle(context: Context, pill: Int, text: Int, icon: Int?, word: String?) {
    val isCancel = word == "Cancel"
    background(pill, if (isCancel) R.drawable.nt_pill_danger_soft else R.drawable.nt_pill_danger)
    val color = if (isCancel) R.color.nt_on_danger_soft else R.color.nt_on_danger
    textColor(context, text, color)
    icon?.let { icon(context, it, if (isCancel) R.drawable.nt_cross else R.drawable.nt_stop, color) }
}

/** It could not be stopped. This is what comes up over another app, so what to press is here as well. */
internal fun alarmHeadsUp(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_alarm_heads_up)
    val advice = card.advice!!
    val button = if (card.stop != null && stop != null) "${card.stop} ${card.dose} u" else null
    val words = advice.short(canTryAgain = button != null)
    val room = space.closedDp.toFloat()
    // On an older Android there is only one line beside the button, and what to do is worth more than what has happened.
    val isOneLine = button != null && space.isLow
    val title = if (isOneLine) "Not stopped. $words" else if (button != null) advice.title else "${card.dose} u: ${advice.title.replaceFirstChar { it.lowercase() }}"
    val titleSize = space.size(title, 16f, 17f, room)
    v.text(R.id.title, title, titleSize)
    val size = minOf(13.5f * space.fontScale, if (button != null) 14.5f else 17f, titleSize)
    val height = space.headsUpHeight - lineHeight(titleSize) - 1f
    val lines = if (button != null) 1 else (height / lineHeight(size)).toInt().coerceIn(1, 3)
    v.text(R.id.text, words.takeIf { !isOneLine }, if (lines == 1) space.size(words, 13.5f, 14.5f, room, isBold = false) else size)
    v.setInt(R.id.text, "setMaxLines", lines)
    v.show(R.id.stop, button != null)
    if (button != null) {
        v.text(R.id.stop_text, button, space.size(button, 15f, 20f, room - 56f))
        v.setOnClickPendingIntent(R.id.stop, stop)
    }
    return v
}

/** The drop of the open card, and the same with the space beside it. */
private const val OPEN_DROP = 66f
private const val OPEN_DROP_ROOM = 62f

internal fun bolusOpen(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_open)
    val advice = card.advice
    val button = if (card.stop != null && stop != null) card.stop else null
    val buttonSize = button?.let { space.size(it, 15f, 21f) } ?: 0f
    // On a narrow phone the dose needs the room more than the button needs a picture.
    val hasIcon = space.openDp >= 300 && space.fontScale <= 1.2f
    val buttonWidth = button?.let { maxOf(80f, space.width(it, buttonSize) + 32f + (if (hasIcon) 23f else 0f)) + 10f } ?: 0f

    // On an older Android there is less height than large text would like. First goes what the advice says better, then the drop, and then the
    // text gets smaller.
    val large = space.fontScale.coerceAtMost(1.45f)
    fun height(scale: Float, hasState: Boolean, hasDrop: Boolean): Float {
        val top = lineHeight(30f * scale.coerceAtMost(1.3f)) + (if (hasState) 1f + lineHeight(14f * scale) else 0f) + (if (advice == null && card.details.isNotEmpty()) 1f + lineHeight(13f * scale) else 0f)
        val panel = if (advice == null) 0f else 26f + space.wrappedHeight(advice.title, 14f * scale, space.openDp - 28f, isBold = true) + space.wrappedHeight(advice.text, 13f * scale, space.openDp - 28f)
        return maxOf(top, if (hasDrop) OPEN_DROP else if (button != null) 48f else 0f) + panel
    }
    var scale = large
    var hasState = true
    var hasDrop = space.fontScale <= 1.45f
    if (height(scale, hasState, hasDrop) > space.mostHeight && advice != null) hasState = false
    if (height(scale, hasState, hasDrop) > space.mostHeight) hasDrop = false
    while (scale > 0.95f && height(scale, hasState, hasDrop) > space.mostHeight) scale -= 0.05f

    val room = space.openDp - buttonWidth - (if (hasDrop) OPEN_DROP_ROOM else 0f)
    v.drop(context, card.drop.takeIf { hasDrop }, OPEN_DROP)
    v.doseLine(space, card.dose, wordFor(card.dose), room, scale)
    v.show(R.id.advice, advice != null)
    // Everything in one line each, in the longest words that fit. What the user may have to do says it all, so what the app is doing stands back.
    if (hasState) v.line(space, R.id.state, card.states, 14f, 14f * scale, room, isBold = true) else v.show(R.id.state, false)
    // It goes on from the first line, so it only follows when that is whole.
    val isWhole = card.states.size == 1 || space.width(card.states.first(), 14f * scale) <= room
    val detail = card.details.firstOrNull { isWhole && space.width(it, 13f * scale, isBold = false) <= room }
    v.text(R.id.detail, detail.takeIf { advice == null }, 13f * scale)
    v.setContentDescription(R.id.state, listOfNotNull(card.state, card.details.firstOrNull().takeIf { detail == null && advice == null }).joinToString(". "))
    if (advice != null) v.advice(context, advice.title, advice.text, advice.isSerious, scale)
    v.show(R.id.stop, button != null)
    if (button != null) {
        v.stopStyle(context, R.id.stop, R.id.stop_text, R.id.stop_icon, card.stop)
        v.text(R.id.stop_text, button, buttonSize)
        v.setContentDescription(R.id.stop_text, "$button the bolus")
        v.show(R.id.stop_icon, hasIcon)
        v.setOnClickPendingIntent(R.id.stop, stop)
    }
    return v
}

private fun RemoteViews.doseLine(space: CardSpace, dose: String, unit: String, room: Float, scale: Float) {
    val unitSize = minOf(space.size(unit, 14f, 14f * scale), space.size(unit, 14f, 20f, room * 0.4f))
    text(R.id.dose, dose, space.size(dose, 30f, 30f * scale.coerceAtMost(1.3f), room - space.width(unit, unitSize) - 6f))
    text(R.id.dose_unit, unit, unitSize)
}

private fun RemoteViews.advice(context: Context, title: String, text: String, isSerious: Boolean, scale: Float) {
    background(R.id.advice, if (isSerious) R.drawable.nt_panel_danger else R.drawable.nt_panel_warning)
    text(R.id.advice_title, title, 14f * scale)
    textColor(context, R.id.advice_title, if (isSerious) R.color.nt_danger else R.color.nt_high)
    text(R.id.advice_text, text, 13f * scale)
}

// --- What came of it ----------------------------------------------------------------------------------------------------------------

/** The same card as while it ran: the drop, the figure and what it means keep their places. */
private fun over(context: Context, drop: DropLook, units: String, unit: String, state: String, detail: String?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_open)
    val scale = space.fontScale.coerceAtMost(1.45f)
    val hasDrop = space.fontScale <= 1.45f
    val room = space.openDp - (if (hasDrop) OPEN_DROP_ROOM else 0f)
    v.drop(context, drop.takeIf { hasDrop }, OPEN_DROP)
    v.doseLine(space, units, unit, room, scale)
    v.text(R.id.state, state, space.size(state, 14f, 14f * scale, room).takeIf { it >= 12f * scale } ?: (14f * scale))
    v.text(R.id.detail, detail, 13f * scale)
    v.show(R.id.advice, false)
    v.show(R.id.stop, false)
    return v
}

/** @param isSerious nobody has asked for it, so the user has to look */
internal fun stoppedClosed(context: Context, outcome: BolusOutcome.StoppedEarly, asked: Double, isSerious: Boolean): RemoteViews {
    val given = unitsText(outcome.units)
    return closed(
        context, outcome.drop(asked), figure(given, "of ${unitsText(asked)} u"), "$given of ${unitsText(asked)} units were delivered",
        // Of two reasons to read it, the one that nobody expects comes first.
        if (isSerious) outcome.reasons() else listOf(outcome.meaning(), "Stopped early"),
        if (isSerious) R.color.nt_danger else R.color.nt_text_secondary, button = null,
    )
}

internal fun stoppedOpen(context: Context, outcome: BolusOutcome.StoppedEarly, asked: Double, isSerious: Boolean): RemoteViews {
    val given = unitsText(outcome.units)
    val askedFor = "${unitsWords(asked)} were asked for."
    val v = over(context, outcome.drop(asked), given, wordFor(given), outcome.meaning(), if (isSerious) askedFor else outcome.text(asked))
    v.show(R.id.advice, isSerious)
    if (isSerious) v.advice(context, outcome.reasons().first(), "Look at the pump's own screen.", isSerious = true, CardSpace(context).fontScale.coerceAtMost(1.45f))
    return v
}

internal fun deliveredClosed(context: Context, units: Double, ending: Ending?): RemoteViews {
    val dose = unitsText(units)
    return closed(context, DELIVERED, figure(dose, "u"), "$dose ${wordFor(dose)}", listOfNotNull(ending?.let { "Delivered ${it.words()}" }, "Delivered"), R.color.nt_in_range, button = null)
}

internal fun deliveredOpen(context: Context, units: Double, ending: Ending?): RemoteViews {
    val dose = unitsText(units)
    return over(context, DELIVERED, dose, wordFor(dose), "Delivered", ending?.words()?.replaceFirstChar { it.uppercase() })
}

// --- The question ------------------------------------------------------------------------------------------------------------------

/** A bolus that waits for a yes. */
internal data class QuestionCard(
    val units: Double,
    val fromWatch: Boolean,
    /** It goes ahead when the time is up. Otherwise the request is then gone. */
    val goesAheadByItself: Boolean,
    /** On the clock of the phone's running time (elapsedRealtime), because the countdown ticks by itself. */
    val endsAt: Long,
    /** The time is up, and the bolus goes ahead as soon as the phone gets to it. */
    val isDue: Boolean = false,
) {
    val dose: String get() = unitsText(units)
    val source: String get() = if (fromWatch) "Bolus from your watch" else "Bolus from this phone"
}

private fun RemoteViews.answers(space: CardSpace, card: QuestionCard, yes: PendingIntent, no: PendingIntent, widthDp: Float) {
    setOnClickPendingIntent(R.id.reject, no)
    setOnClickPendingIntent(R.id.approve, yes)
    // The dose stands large above. The button says it too where there is room, but it never gets small for that: this is where a wrong tap
    // gives insulin.
    val room = widthDp / 2 - 4f - 20f
    val whole = "Approve ${card.dose} u"
    val size = (15f * space.fontScale).coerceIn(15f, 20f)
    text(R.id.approve, if (space.width(whole, size) <= room) whole else "Approve", size)
    setContentDescription(R.id.approve, "Approve ${card.dose} ${wordFor(card.dose)}")
    textSize(R.id.reject, size)
}

/** @param words what the countdown is about, with %s where it stands. Without them it is only the time. */
private fun RemoteViews.countdown(context: Context, card: QuestionCard, sizeDp: Float, color: Int, words: String? = null) {
    // Nothing is counted once the time is up: it would go on below zero.
    show(R.id.countdown, !card.isDue)
    setChronometer(R.id.countdown, card.endsAt, words, !card.isDue)
    setChronometerCountDown(R.id.countdown, true)
    textSize(R.id.countdown, sizeDp)
    textColor(context, R.id.countdown, color)
}

private const val ANY_MOMENT = "Starts any moment"

internal fun questionClosed(context: Context, card: QuestionCard, yes: PendingIntent, no: PendingIntent): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_question_closed)
    val room = space.closedDp - 120f
    v.show(R.id.source_icon, card.fromWatch)
    v.text(R.id.dose, figure(card.dose, "u"), space.size("${card.dose} u", 19f, if (space.isLow) 18.5f else 22f, room - (if (card.fromWatch) 22f else 0f)))
    // Whoever does nothing has to know what comes of that.
    val wanted = (13f * space.fontScale).coerceAtMost(if (space.isLow) 14.5f else 16.5f)
    val words = (if (card.goesAheadByItself) listOf("Starts by itself in %s", "Starts in %s") else listOf("Runs out in %s", "%s left"))
    fun width(text: String) = space.width(text.replace("%s", "00:00"), wanted, isBold = card.goesAheadByItself)
    val text = words.firstOrNull { width(it) <= room } ?: words.last()
    v.countdown(context, card, wanted * minOf(1f, room / width(text)), if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text_secondary, text)
    v.text(R.id.due, ANY_MOMENT.takeIf { card.isDue }, space.size(ANY_MOMENT, 13f, 16.5f, room))
    v.setOnClickPendingIntent(R.id.reject, no)
    v.setOnClickPendingIntent(R.id.approve, yes)
    v.setContentDescription(R.id.approve, "Approve ${card.dose} ${wordFor(card.dose)}")
    return v
}

internal fun questionHeadsUp(context: Context, card: QuestionCard, yes: PendingIntent, no: PendingIntent): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_question_heads_up)
    val room = space.closedDp.toFloat()
    val color = if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text
    v.show(R.id.source_icon, card.fromWatch)
    // On an older Android there is no line for the words, so they stand before the time.
    v.show(R.id.source, !space.isLow)
    val iconWidth = if (card.fromWatch) 26f else 0f
    if (space.isLow) {
        val words = if (card.goesAheadByItself) "Starts in %s" else "Runs out in %s"
        val size = space.size(words, 14f, 16f)
        v.countdown(context, card, size, color, words)
        v.text(R.id.dose, "${card.dose} ${wordFor(card.dose)}", space.size("${card.dose} units", 19f, 20f, room - iconWidth - 8f - space.width("Runs out in 00:00", size)))
    } else {
        val size = space.size("00:00", 20f, 20f)
        v.countdown(context, card, size, color)
        val right = if (card.isDue) space.width(ANY_MOMENT, 14f) else space.width("00:00", size)
        v.text(R.id.dose, "${card.dose} ${wordFor(card.dose)}", space.size("${card.dose} units", 20f, 20f, room - iconWidth - 8f - right))
        val from = if (card.fromWatch) "From your watch" else "From this phone"
        val end = if (card.goesAheadByItself) "starts without an answer" else "expires without an answer"
        v.line(space, R.id.source, if (card.isDue) listOf(card.source) else listOf("$from, $end", end.replaceFirstChar { it.uppercase() }), 13f, 13.5f, room)
    }
    v.text(R.id.due, ANY_MOMENT.takeIf { card.isDue }, 14f)
    v.answers(space, card, yes, no, room)
    return v
}

internal fun questionOpen(context: Context, card: QuestionCard, yes: PendingIntent, no: PendingIntent): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_question_open)
    val color = if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text
    v.show(R.id.source_icon, card.fromWatch)
    val timeSize = space.size("00:00", 22f, 27f)
    v.countdown(context, card, timeSize, color)
    val room = space.openDp - (if (card.fromWatch) 31f else 0f) - (if (card.isDue) 0f else space.width("00:00", timeSize) + 10f)
    val unitSize = space.size("units", 14f, 20f)
    v.text(R.id.dose, card.dose, space.size(card.dose, 32f, 41f, room - space.width("units", unitSize) - 6f))
    v.text(R.id.dose_unit, wordFor(card.dose), unitSize)
    // Whoever does nothing has to know what comes of that.
    val from = if (card.fromWatch) "From your watch" else "From this phone"
    val end = if (card.goesAheadByItself) "starts without an answer" else "expires without an answer"
    val words = if (card.isDue) listOf("$from, starts any moment", ANY_MOMENT) else listOf("$from, $end", end.replaceFirstChar { it.uppercase() })
    v.line(space, R.id.source, words, 13f, 19f, space.openDp.toFloat())
    v.textColor(context, R.id.source, if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text_secondary)
    v.answers(space, card, yes, no, space.openDp.toFloat())
    return v
}
