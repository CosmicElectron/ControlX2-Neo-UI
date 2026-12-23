package com.jwoglom.controlx2.pump.cards

import android.app.PendingIntent
import android.content.Context
import android.util.TypedValue
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.unitsText
import kotlin.math.roundToInt

private fun RemoteViews.textSize(id: Int, dp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp)

private fun wordFor(units: String) = if (units == "1.00") "unit" else "units"

// --- A bolus under way -------------------------------------------------------------------------------------------------------------

/** What stands in the middle of the ring. */
private enum class RingMiddle(val icon: Int) { DROP(R.drawable.nt_drop), STOP(R.drawable.nt_stop), ALERT(R.drawable.nt_alert) }

/**
 * The ring fills up when there is an honest guess how far the bolus is, and turns when there is none. It never claims to be full.
 * @param share in thousandths, null: it turns
 * @param minutes instead of a picture in its middle
 */
private fun RemoteViews.ring(context: Context, share: Int?, isDanger: Boolean, middle: RingMiddle, minutes: String? = null, sizeDp: Float) {
    show(R.id.ring, !isDanger)
    show(R.id.ring_danger, isDanger)
    setProgressBar(if (isDanger) R.id.ring_danger else R.id.ring, 1000, share ?: 0, share == null)
    show(R.id.drop, minutes == null)
    icon(context, R.id.drop, middle.icon, if (isDanger) R.color.nt_danger else R.color.nt_accent)
    show(R.id.minutes_group, minutes != null)
    text(R.id.minutes, minutes.orEmpty(), sizeDp * 0.35f)
}

private fun RemoteViews.ring(context: Context, card: BolusCard, sizeDp: Float) = ring(
    context, card.share, isDanger = card.isStopping,
    middle = if (card.isSerious) RingMiddle.ALERT else if (card.isStopping) RingMiddle.STOP else RingMiddle.DROP,
    minutes = card.minutesLeft, sizeDp = sizeDp,
)

/** The first of these that fits in the size that is wanted. If none does, the last one gets smaller. */
private fun RemoteViews.line(space: CardSpace, id: Int, texts: List<String>, sp: Float, maxDp: Float, room: Float, isBold: Boolean = false) {
    val text = texts.firstOrNull { space.width(it, (sp * space.fontScale).coerceAtMost(maxDp), isBold) <= room } ?: texts.last()
    text(id, text, space.size(text, sp, maxDp, room, isBold))
}

internal fun bolusClosed(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_closed)
    val button = if (card.stop != null && stop != null) card.stop else null
    val buttonSize = button?.let { space.size(it, 15f, 21f) } ?: 0f
    val buttonWidth = button?.let { maxOf(72f, space.width(it, buttonSize) + 32f) + 8f } ?: 0f
    // The dose, the state and the button come first. The ring only where there is room left.
    val hasRing = space.closedDp - buttonWidth >= 58f + 66f * space.fontScale && space.fontScale <= 1.35f
    val room = space.closedDp - buttonWidth - (if (hasRing) 58f else 0f)
    v.show(R.id.ring_group, hasRing)
    v.ring(context, card, space.closedHeight - 2f)
    v.text(R.id.dose, figure(card.dose, "u"), space.size("${card.dose} u", 19f, if (space.isLow) 18.5f else 22f, room))
    v.setContentDescription(R.id.dose, "Bolus of ${card.dose} ${wordFor(card.dose)}")
    val states = when {
        card.advice != null -> listOf(card.advice.title, card.short)
        // The ring says how long it takes. Without the ring that is what the line is for.
        card.minutesLeft != null && !hasRing -> listOf(card.short)
        card.since != null -> listOf(card.state, card.since)
        else -> listOf(card.state, card.short)
    }
    v.line(space, R.id.state, states, 13f, if (space.isLow) 14.5f else 16.5f, room)
    v.setContentDescription(R.id.state, card.advice?.title ?: listOfNotNull(card.state, card.detail).joinToString(", "))
    v.textColor(context, R.id.state, if (card.isSerious) R.color.nt_danger else if (card.advice != null) R.color.nt_high else R.color.nt_text_secondary)
    v.text(R.id.stop, button, buttonSize)
    if (button != null) v.setOnClickPendingIntent(R.id.stop, stop)
    return v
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
    val size = (13.5f * space.fontScale).coerceAtMost(if (button != null) 14.5f else 17f)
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

internal fun bolusOpen(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_open)
    val advice = card.advice
    val button = if (card.stop != null && stop != null) "${card.stop} the bolus" else null

    // On an older Android there is less height than large text would like, and the button is the last thing that may be cut. First goes what
    // the advice says better, then the ring, and then the text gets smaller.
    val large = space.fontScale.coerceAtMost(1.45f)
    fun height(scale: Float, hasState: Boolean, hasRing: Boolean): Float {
        val room = space.openDp - (if (hasRing) 96f else 0f)
        val top = lineHeight(38f * scale.coerceAtMost(1.3f)) + (if (hasState) 2f + lineHeight(15f * scale) else 0f) + (if (advice == null && card.detail != null) 2f + space.wrappedHeight(card.detail, 13f * scale, room) else 0f)
        val panel = if (advice == null) 0f else 35f + space.wrappedHeight(advice.title, 15f * scale, space.openDp - 28f, isBold = true) + space.wrappedHeight(advice.text, 13.5f * scale, space.openDp - 28f)
        return maxOf(top, if (hasRing) 80f else 0f) + panel + (if (button != null) 62f else 0f)
    }
    var scale = large
    var hasState = true
    var hasRing = space.fontScale <= 1.45f
    if (height(scale, hasState, hasRing) > space.mostHeight && advice != null) hasState = false
    if (height(scale, hasState, hasRing) > space.mostHeight) hasRing = false
    while (scale > 0.95f && height(scale, hasState, hasRing) > space.mostHeight) scale -= 0.05f

    val room = space.openDp - (if (hasRing) 96f else 0f)
    v.show(R.id.ring_group, hasRing)
    v.ring(context, card, 80f)
    v.doseLine(space, card.dose, wordFor(card.dose), room, scale)
    v.show(R.id.advice, advice != null)
    // In one line where that is still easy to read
    val stateSize = 15f * scale
    v.text(R.id.state, card.state.takeIf { hasState }, space.size(card.state, 15f, stateSize, room).takeIf { it >= stateSize * 0.86f } ?: stateSize)
    // What the user may have to do says it all, so what the app is doing stands back.
    v.text(R.id.detail, card.detail.takeIf { advice == null }, 13f * scale)
    if (advice != null) v.advice(context, advice.title, advice.text, advice.isSerious, scale)
    v.setImageViewResource(R.id.stop_icon, if (card.stop == "Cancel") R.drawable.nt_cross else R.drawable.nt_stop)
    v.show(R.id.stop, button != null)
    if (button != null) {
        v.text(R.id.stop_text, button, space.size(button, 15f, 23f, space.openDp - 60f))
        v.setOnClickPendingIntent(R.id.stop, stop)
    }
    return v
}

private fun RemoteViews.doseLine(space: CardSpace, dose: String, unit: String, room: Float, scale: Float) {
    val unitSize = minOf(space.size(unit, 15f, 15f * scale), space.size(unit, 15f, 22f, room * 0.5f))
    text(R.id.dose, dose, space.size(dose, 38f, 38f * scale.coerceAtMost(1.3f), room - space.width(unit, unitSize) - 8f))
    text(R.id.dose_unit, unit, unitSize)
}

private fun RemoteViews.advice(context: Context, title: String, text: String, isSerious: Boolean, scale: Float) {
    background(R.id.advice, if (isSerious) R.drawable.nt_panel_danger else R.drawable.nt_panel_warning)
    text(R.id.advice_title, title, 15f * scale)
    textColor(context, R.id.advice_title, if (isSerious) R.color.nt_danger else R.color.nt_high)
    text(R.id.advice_text, text, 13.5f * scale)
}

// --- One that was stopped early -----------------------------------------------------------------------------------------------------

private fun BolusOutcome.StoppedEarly.share(asked: Double): Int = if (asked > 0) (units / asked * 1000).roundToInt().coerceIn(0, 1000) else 0

/** @param isSerious nobody has asked for it, so the user has to look */
internal fun stoppedClosed(context: Context, outcome: BolusOutcome.StoppedEarly, asked: Double, ending: Ending?, isSerious: Boolean): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_closed)
    val given = unitsText(outcome.units)
    val rest = "of ${unitsText(asked)} u"
    // The ring stands still where the pump has stopped.
    val hasRing = space.closedDp >= 250 || space.fontScale <= 1.35f
    val room = space.closedDp - (if (hasRing) 58f else 0f) - (if (isSerious) 16f else 0f)
    v.show(R.id.ring_group, hasRing)
    v.ring(context, outcome.share(asked), isSerious, if (isSerious) RingMiddle.ALERT else RingMiddle.STOP, sizeDp = space.closedHeight - 2f)
    if (isSerious) {
        v.background(R.id.card, R.drawable.nt_soft_low)
        val side = ((if (hasRing) 1 else 16) * space.density).roundToInt()
        v.setViewPadding(R.id.card, side, 0, (15 * space.density).roundToInt(), 0)
    }
    v.text(R.id.dose, figure(given, rest), space.size("$given $rest", if (space.isLow) 17f else 19f, if (space.isLow) 17f else 22f, room))
    v.setContentDescription(R.id.dose, "$given of ${unitsText(asked)} units were delivered")
    v.line(space, R.id.state, outcome.reasons(ending), if (space.isLow) 12.5f else 13f, if (space.isLow) 13.5f else 16.5f, room)
    v.textColor(context, R.id.state, if (isSerious) R.color.nt_on_danger_soft else R.color.nt_text_secondary)
    v.show(R.id.stop, false)
    return v
}

internal fun stoppedOpen(context: Context, outcome: BolusOutcome.StoppedEarly, asked: Double, ending: Ending?, isSerious: Boolean): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_open)
    val scale = space.fontScale.coerceAtMost(1.45f)
    val hasRing = space.fontScale <= 1.45f
    val room = space.openDp - (if (hasRing) 96f else 0f)
    v.show(R.id.ring_group, hasRing)
    v.ring(context, outcome.share(asked), isSerious, if (isSerious) RingMiddle.ALERT else RingMiddle.STOP, sizeDp = 80f)
    v.doseLine(space, unitsText(outcome.units), "of ${unitsText(asked)} ${wordFor(unitsText(asked))}", room, scale)
    val reasons = outcome.reasons(ending = null)
    v.show(R.id.advice, isSerious)
    v.text(R.id.state, if (isSerious) "Not all was delivered" else reasons.first(), 15f * scale)
    v.text(R.id.detail, ending?.takeIf { it.isExact }?.let { "at ${it.clock}" }, 13f * scale)
    if (isSerious) v.advice(context, reasons.first(), "Look at the pump's own screen.", isSerious = true, scale)
    v.show(R.id.stop, false)
    return v
}

// --- One that was given ---------------------------------------------------------------------------------------------------------------

/** The figure in a green capsule, and when it was. */
internal fun deliveredClosed(context: Context, units: Double, ending: Ending?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_delivered)
    val dose = unitsText(units)
    val size = space.size("$dose u", if (space.closedDp < 250) 23f else 25f, if (space.isLow) 26f else 30f)
    v.text(R.id.figure, figure(dose, "u"), size)
    v.setContentDescription(R.id.figure, "$dose ${wordFor(dose)}")
    val room = space.closedDp - 69f - space.width("$dose u", size, family = "google-sans")
    v.text(R.id.line1, "Delivered", space.size("Delivered", 15.5f, if (space.isLow) 17f else 19f, room))
    val time = deliveredWhen(ending)
    v.text(R.id.line2, time, space.size(time.orEmpty(), 13f, if (space.isLow) 14.5f else 16.5f, room, isBold = false))
    return v
}

/** The same as while it ran, with the ring closed. */
internal fun deliveredOpen(context: Context, units: Double, ending: Ending?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_open)
    val scale = space.fontScale.coerceAtMost(1.45f)
    val hasRing = space.fontScale <= 1.45f
    v.show(R.id.ring_group, hasRing)
    v.background(R.id.ring_group, R.drawable.nt_ring_done)
    v.show(R.id.ring, false)
    v.show(R.id.ring_danger, false)
    v.icon(context, R.id.drop, R.drawable.nt_check, R.color.nt_in_range)
    v.doseLine(space, unitsText(units), wordFor(unitsText(units)), space.openDp - (if (hasRing) 96f else 0f), scale)
    v.text(R.id.state, "Delivered", 15f * scale)
    v.text(R.id.detail, deliveredWhen(ending), 13f * scale)
    v.show(R.id.advice, false)
    v.show(R.id.stop, false)
    return v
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
    v.setImageViewResource(R.id.emblem, if (card.fromWatch) R.drawable.nt_watch else R.drawable.nt_drop)
    v.show(R.id.emblem, space.fontScale <= 1.45f)
    val room = space.openDp - 68f
    v.text(R.id.source, card.source, space.size(card.source, 14f, 21f, room, isBold = false))
    val unitSize = space.size("units", 16f, 23f)
    v.text(R.id.dose, card.dose, space.size(card.dose, 40f, 52f, room - space.width("units", unitSize) - 8f))
    v.text(R.id.dose_unit, wordFor(card.dose), unitSize)
    val wanted = 14f * space.fontScale.coerceAtMost(1.5f)
    val labels = if (card.isDue) listOf("$ANY_MOMENT, unless you reject it", ANY_MOMENT) else if (card.goesAheadByItself) listOf("Goes ahead by itself, unless you reject it, in", "Goes ahead by itself in") else listOf("The request runs out in", "Runs out in")
    fun width(label: String) = space.width(label, wanted, isBold = false) + 5f + space.width("00:00", wanted)
    val label = labels.firstOrNull { width(it) <= space.openDp } ?: labels.last()
    val size = wanted * minOf(1f, space.openDp / width(label))
    v.text(R.id.countdown_label, label, size)
    v.textColor(context, R.id.countdown_label, if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text_secondary)
    v.countdown(context, card, size, if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text)
    v.answers(space, card, yes, no, space.openDp.toFloat())
    return v
}

