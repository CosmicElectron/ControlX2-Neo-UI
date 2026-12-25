package com.jwoglom.controlx2.pump.cards

import android.content.Context
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import kotlin.math.roundToInt

// Everything that is said in words: what came of a bolus if that is not a figure, that nothing was sent, that there is an update.

internal enum class MessageForm { CLOSED, HEADS_UP, OPEN }

/** @param text open. The other forms have less room, and say [short] when there is one. */
internal fun messageViews(context: Context, look: MessageLook, title: String, text: String?, form: MessageForm, short: ShortWords? = null): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_message)
    val (tone, icon) = when (look) {
        MessageLook.NOTHING_GIVEN -> CardTone.QUIET to R.drawable.nt_cross
        MessageLook.LOOK_AT_PUMP -> CardTone.DANGER to R.drawable.nt_alert
        MessageLook.UPDATE -> CardTone.ACCENT to R.drawable.nt_update
        MessageLook.DATA_STOPPED -> CardTone.WARNING to R.drawable.nt_no_link
        MessageLook.CONTROL_IQ_GAVE -> CardTone.ACCENT to R.drawable.nt_drop
        MessageLook.BEFORE_THE_NIGHT -> CardTone.WARNING to R.drawable.nt_battery
    }
    val isSerious = tone == CardTone.DANGER
    // Android's own icon is the same sign.
    val isAlone = look == MessageLook.DATA_STOPPED || look == MessageLook.CONTROL_IQ_GAVE || look == MessageLook.BEFORE_THE_NIGHT
    // A bolus that was not given: the drop of the bolus page, empty.
    if (look == MessageLook.NOTHING_GIVEN) {
        v.setViewPadding(R.id.emblem, 0, 0, 0, 0)
        v.picture(context, R.id.emblem) { drawDrop(DropLook(0, Liquid.NOTHING, DropMark.CROSS), 44f, space.density, it, withGlass = true) }
    } else v.emblem(context, tone, icon)
    if (isSerious) {
        fun px(dp: Int) = (dp * space.density).roundToInt()
        v.background(R.id.card, R.drawable.nt_panel_danger)
        val above = when (form) { MessageForm.OPEN -> 12; MessageForm.HEADS_UP -> 6; MessageForm.CLOSED -> 0 }
        v.setViewPadding(R.id.card, px(14), px(above), px(14), px(above))
        v.textColor(context, R.id.title, R.color.nt_on_danger_soft)
        v.textColor(context, R.id.text, R.color.nt_text)
    }
    val full = (if (form == MessageForm.OPEN) space.openDp else space.closedDp) - (if (isSerious) 28f else 0f)
    // Android's own icon beside the panel is the mark of what is serious.
    val picture = if (isSerious || isAlone) 0f else if (space.isLow) 54f else 58f

    if (form == MessageForm.OPEN) {
        val scale = space.fontScale.coerceAtMost(1.5f)
        v.show(R.id.emblem, !isSerious && !isAlone && scale <= 1.35f)
        v.text(R.id.title, short?.title ?: title, 16f * scale)
        v.text(R.id.text, text, 14f * scale)
        return v
    }

    // Nothing is cut: first the text gets as small as it may, then the picture goes, and only then it gets smaller still.
    val heading = short?.title ?: title
    val words = (if (form == MessageForm.HEADS_UP) short?.more else short?.text) ?: text
    // Text does not touch the edge of its panel.
    val height = if (form == MessageForm.CLOSED) space.closedHeight - (if (isSerious) 4f else 0f) else space.headsUpHeight - (if (isSerious) 12f else 0f)
    val fit = fit(space, heading, words, full - picture, height) ?: fit(space, heading, words, full, height, least = 11f) ?: Fit(14f, 11f, 9)
    val hasPicture = fit(space, heading, words, full - picture, height) != null
    v.show(R.id.emblem, !isSerious && !isAlone && hasPicture)
    v.text(R.id.title, heading, fit.title)
    v.setInt(R.id.title, "setMaxLines", 1)
    v.text(R.id.text, words, fit.text)
    v.setInt(R.id.text, "setMaxLines", fit.lines)
    return v
}

private class Fit(val title: Float, val text: Float, val lines: Int)

/** The largest text that is whole in this room. In one line if that can still be read. */
private fun fit(space: CardSpace, title: String, text: String?, room: Float, height: Float, least: Float = 12f): Fit? {
    val titleSize = space.size(title, 15.5f, if (height < 48f) 17f else 20f, room)
    if (titleSize < 14f) return null
    if (text == null) return Fit(titleSize, least, 1)
    val inOne = space.size(text, 13f, 17f, room, isBold = false)
    if (inOne >= maxOf(12f, 12f * space.fontScale.coerceAtMost(1.2f)) && lineHeight(titleSize) + 1f + lineHeight(inOne) <= height) return Fit(titleSize, inOne, 1)
    var size = (13f * space.fontScale).coerceAtMost(17f)
    while (size >= least) {
        val lines = ((height - lineHeight(titleSize) - 1f) / lineHeight(size)).toInt()
        val width = space.width(text, size, isBold = false)
        // Lines do not end full, so two of them do not hold twice as much.
        if (lines >= 1 && width <= room || lines >= 2 && width <= lines * room * 0.84f) return Fit(titleSize, size, lines)
        size -= 0.5f
    }
    return null
}
