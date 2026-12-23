package com.jwoglom.controlx2.pump.cards

import android.app.PendingIntent
import android.content.Context
import android.util.TypedValue
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.bolus.unitsText

private fun RemoteViews.textSize(id: Int, dp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp)

private fun wordFor(units: String) = if (units == "1.00") "unit" else "units"

// --- A bolus under way -------------------------------------------------------------------------------------------------------------

/** The ring fills up when there is an honest guess how far the bolus is, and turns when there is none. It never claims to be full. */
private fun RemoteViews.ring(context: Context, card: BolusCard) {
    show(R.id.ring, !card.isStopping)
    show(R.id.ring_danger, card.isStopping)
    if (!card.isStopping) setProgressBar(R.id.ring, 1000, card.share ?: 0, card.share == null)
    color(context, R.id.drop, "setColorFilter", if (card.isStopping) R.color.nt_danger else R.color.nt_accent)
}

internal fun bolusClosed(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_closed)
    val button = if (card.stop != null && stop != null) card.stop else null
    val buttonSize = button?.let { space.size(it, 15f, 21f) } ?: 0f
    val buttonWidth = button?.let { maxOf(72f, space.width(it, buttonSize) + 32f) + 8f } ?: 0f
    // The dose, the state and the button come first. The ring only where there is room left.
    val hasRing = space.closedDp >= 250 && space.fontScale <= 1.2f
    val room = space.closedDp - buttonWidth - (if (hasRing) 58f else 0f)
    v.show(R.id.ring_group, hasRing)
    v.ring(context, card)
    v.text(R.id.dose, figure(card.dose, "u"), space.size("${card.dose} u", 19f, 22f, room))
    v.setContentDescription(R.id.dose, "Bolus of ${card.dose} ${wordFor(card.dose)}")
    val state = card.advice?.title?.takeIf { space.width(it, (13f * space.fontScale).coerceAtMost(16.5f), isBold = false) <= room } ?: card.short
    v.text(R.id.state, state, space.size(state, 13f, 16.5f, room, isBold = false))
    v.textColor(context, R.id.state, if (card.isSerious) R.color.nt_danger else if (card.advice != null) R.color.nt_high else R.color.nt_text_secondary)
    v.text(R.id.stop, button, buttonSize)
    if (button != null) v.setOnClickPendingIntent(R.id.stop, stop)
    return v
}

internal fun bolusOpen(context: Context, card: BolusCard, stop: PendingIntent?): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_bolus_open)
    val hasRing = space.fontScale <= 1.45f
    val room = space.openDp - (if (hasRing) 96f else 0f)
    v.show(R.id.ring_group, hasRing)
    v.ring(context, card)
    val unit = wordFor(card.dose)
    val unitSize = space.size(unit, 15f, 22f)
    v.text(R.id.dose, card.dose, space.size(card.dose, 38f, 50f, room - space.width(unit, unitSize) - 8f))
    v.text(R.id.dose_unit, unit, unitSize)
    val advice = card.advice
    v.show(R.id.advice, advice != null)
    // What the user may have to do says it all, so what the app is doing stands back.
    // In one line where that is still easy to read
    val stateSize = 15f * space.fontScale.coerceAtMost(1.45f)
    v.text(R.id.state, card.state, space.size(card.state, 15f, stateSize, room).takeIf { it >= stateSize * 0.86f } ?: stateSize)
    v.text(R.id.detail, card.detail.takeIf { advice == null }, 13f * space.fontScale.coerceAtMost(1.45f))
    if (advice != null) {
        v.background(R.id.advice, if (advice.isSerious) R.drawable.nt_panel_danger else R.drawable.nt_panel_warning)
        v.text(R.id.advice_title, advice.title, 15f * space.fontScale.coerceAtMost(1.45f))
        v.textColor(context, R.id.advice_title, if (advice.isSerious) R.color.nt_danger else R.color.nt_high)
        v.text(R.id.advice_text, advice.text, 13.5f * space.fontScale.coerceAtMost(1.45f))
    }
    val button = if (card.stop != null && stop != null) "${card.stop} the bolus" else null
    v.setImageViewResource(R.id.stop_icon, if (card.stop == "Cancel") R.drawable.nt_cross else R.drawable.nt_stop)
    v.show(R.id.stop, button != null)
    if (button != null) {
        v.text(R.id.stop_text, button, space.size(button, 15f, 23f, space.openDp - 60f))
        v.setOnClickPendingIntent(R.id.stop, stop)
    }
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
) {
    val dose: String get() = unitsText(units)
    val source: String get() = if (fromWatch) "Bolus from your watch" else "Bolus from this phone"
}

private fun RemoteViews.answers(space: CardSpace, card: QuestionCard, yes: PendingIntent, no: PendingIntent, widthDp: Float) {
    setOnClickPendingIntent(R.id.reject, no)
    setOnClickPendingIntent(R.id.approve, yes)
    // Equal widths, and the longer text decides the size of both. Before it gets small it takes two lines.
    val room = widthDp / 2 - 4f - 18f
    val inOne = space.size("Approve ${card.dose} u", 15f, 20f, room)
    val hasTwoLines = inOne < 12.4f
    val size = if (hasTwoLines) space.size("Approve", 15f, 15.5f, room) else inOne
    setInt(R.id.approve, "setMaxLines", if (hasTwoLines) 2 else 1)
    text(R.id.approve, if (hasTwoLines) "Approve\n${card.dose} u" else "Approve ${card.dose} u", size)
    textSize(R.id.reject, size)
}

private fun RemoteViews.countdown(context: Context, card: QuestionCard, sizeDp: Float, color: Int) {
    setChronometer(R.id.countdown, card.endsAt, null, true)
    setChronometerCountDown(R.id.countdown, true)
    textSize(R.id.countdown, sizeDp)
    textColor(context, R.id.countdown, color)
}

internal fun questionClosed(context: Context, card: QuestionCard, yes: PendingIntent, no: PendingIntent): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_question_closed)
    val room = space.closedDp - 128f
    v.text(R.id.dose, figure(card.dose, "u"), space.size("${card.dose} u", 19f, 22f, room))
    val source = if (space.width(card.source, 13f * space.fontScale, isBold = false) <= room - 2f) card.source else if (card.fromWatch) "From watch" else "This phone"
    v.text(R.id.source, source, space.size(source, 13f, 16.5f, room, isBold = false))
    v.setOnClickPendingIntent(R.id.reject, no)
    v.setOnClickPendingIntent(R.id.approve, yes)
    v.setContentDescription(R.id.approve, "Approve ${card.dose} ${wordFor(card.dose)}")
    return v
}

internal fun questionHeadsUp(context: Context, card: QuestionCard, yes: PendingIntent, no: PendingIntent): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_question_heads_up)
    val label = if (card.goesAheadByItself) "until it starts" else "left"
    val labelSize = space.size(label, 12f, 14f, isBold = false)
    val right = maxOf(space.width("00:00", space.size("00:00", 17f, 20f)), space.width(label, labelSize, isBold = false)) + 12f
    v.setImageViewResource(R.id.emblem, if (card.fromWatch) R.drawable.nt_watch else R.drawable.nt_drop)
    // In large text the words are worth more than the picture.
    val hasEmblem = space.closedDp - 50f - right >= space.width(card.source, (13f * space.fontScale).coerceAtMost(14f), isBold = false)
    v.show(R.id.emblem, hasEmblem)
    val room = space.closedDp - right - (if (hasEmblem) 50f else 0f)
    v.text(R.id.dose, "${card.dose} ${wordFor(card.dose)}", space.size("${card.dose} units", 19f, 20f, room))
    v.text(R.id.source, card.source, space.size(card.source, 13f, 14f, room, isBold = false))
    v.countdown(context, card, space.size("00:00", 17f, 20f), if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text)
    v.text(R.id.countdown_label, label, labelSize)
    v.answers(space, card, yes, no, space.closedDp.toFloat())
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
    val labels = if (card.goesAheadByItself) listOf("Goes ahead by itself, unless you reject it, in", "Goes ahead by itself in") else listOf("The request runs out in", "Runs out in")
    fun width(label: String) = space.width(label, wanted, isBold = false) + 5f + space.width("00:00", wanted)
    val label = labels.firstOrNull { width(it) <= space.openDp } ?: labels.last()
    val size = wanted * minOf(1f, space.openDp / width(label))
    v.text(R.id.countdown_label, label, size)
    v.textColor(context, R.id.countdown_label, if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text_secondary)
    v.countdown(context, card, size, if (card.goesAheadByItself) R.color.nt_high else R.color.nt_text)
    v.answers(space, card, yes, no, space.openDp.toFloat())
    return v
}

// --- Words --------------------------------------------------------------------------------------------------------------------------

internal enum class MessageForm { CLOSED, HEADS_UP, OPEN }

internal fun messageViews(context: Context, look: MessageLook, title: String, text: String?, form: MessageForm): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_message)
    val (tone, icon) = when (look) {
        MessageLook.DELIVERED -> CardTone.OK to R.drawable.nt_check
        MessageLook.STOPPED -> CardTone.WARNING to R.drawable.nt_stop
        MessageLook.NOTHING_GIVEN -> CardTone.QUIET to R.drawable.nt_cross
        MessageLook.LOOK_AT_PUMP -> CardTone.DANGER to R.drawable.nt_alert
        MessageLook.UPDATE -> CardTone.ACCENT to R.drawable.nt_update
    }
    v.emblem(context, tone, icon)
    val full = (if (form == MessageForm.OPEN) space.openDp else space.closedDp).toFloat()
    val titleSp = if (form == MessageForm.CLOSED) 15f else 16f
    val titleSize = if (form == MessageForm.OPEN) titleSp * space.fontScale.coerceAtMost(1.5f) else space.size(title, titleSp, 21f, full - 58f).coerceAtLeast(14f)
    v.text(R.id.title, title, titleSize)
    if (tone == CardTone.DANGER) v.textColor(context, R.id.title, R.color.nt_danger)
    // Closed there are 48 dp, and over another app 88. What does not fit is there as soon as the card is opened.
    val textSize = when (form) {
        MessageForm.OPEN -> 14f * space.fontScale.coerceAtMost(1.5f)
        MessageForm.HEADS_UP -> 13.5f * space.fontScale.coerceAtMost(1.3f)
        MessageForm.CLOSED -> 12f * space.fontScale.coerceAtMost(1.3f)
    }
    val height = if (form == MessageForm.CLOSED) 48f else 88f
    val lines = if (form == MessageForm.OPEN) 12 else ((height - titleSize * 1.18f - 1f) / (textSize * 1.18f)).toInt()
    // Over another app the words come first: they are all that is seen before it is gone again. Lines do not end full, hence the 1.12.
    val needed = space.width(text.orEmpty(), textSize, isBold = false) * 1.12f
    v.show(R.id.emblem, form != MessageForm.HEADS_UP || needed <= lines * (full - 58f))
    v.text(R.id.text, text.takeIf { lines > 0 }, textSize)
    v.setInt(R.id.title, "setMaxLines", if (form == MessageForm.OPEN) 3 else 1)
    v.setInt(R.id.text, "setMaxLines", lines.coerceAtLeast(1))
    return v
}
