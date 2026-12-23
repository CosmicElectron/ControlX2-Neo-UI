package com.jwoglom.controlx2.pump.cards

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import kotlin.math.ceil
import kotlin.math.min

// The notifications of this app draw their own content, inside of Android's card with its icon and its arrow. What all of them
// need is here. RemoteViews are a list of instructions for another process: no view of ours, no font of ours, no measuring.

/**
 * The room there is. From Android 12 on the content begins beside the round icon. Closed, the arrow to open the card stands at its other
 * side, and Android gives it no line of its own: no app name and no time. Before, there is always such a line, and under it the content
 * has the whole width of the card and less height.
 */
internal class CardSpace(context: Context) {
    val fontScale: Float = context.resources.configuration.fontScale
    val density: Float = context.resources.displayMetrics.density

    /** The shade is as wide as the phone held upright, whichever way it is held. */
    private val cardDp: Int = min(context.resources.configuration.smallestScreenWidthDp.takeIf { it > 0 } ?: 360, 420) - 2 * 16
    private val hasLineAbove = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    val openDp: Int = if (hasLineAbove) cardDp - 2 * 16 else cardDp - 52 - 16
    val closedDp: Int = if (hasLineAbove) cardDp - 2 * 16 else cardDp - 52 - 56

    /** How high the content may be, closed and over another app. */
    val closedHeight: Float = context.resources.getDimension(R.dimen.nt_closed) / density
    val headsUpHeight: Float = context.resources.getDimension(R.dimen.nt_heads_up) / density

    /** The most that is ever shown of it. What is needed may be this high, what is only nice not. */
    val mostHeight: Float = if (hasLineAbove) 224f else 320f
    val isLow: Boolean get() = closedHeight < 48f

    private val paint = Paint()

    /** How wide [text] is at a size of [dp]. */
    fun width(text: String, dp: Float, isBold: Boolean = true, family: String = "google-sans-text"): Float {
        paint.typeface = Typeface.create(family, if (isBold) Typeface.BOLD else Typeface.NORMAL)
        paint.textSize = dp * density // at the size it is drawn in, because small letters are rounded to whole pixels
        return paint.measureText(text) / density * 1.04f // the shade may use a font that runs a little wider
    }

    /** The same for a number and its smaller unit, as [figure] writes them. */
    fun figureWidth(number: String, unit: String, dp: Float, share: Float = UNIT_SHARE): Float = width(number, dp, family = "google-sans") + width(" $unit", dp * share, family = "google-sans")

    /** [sp] as the user has set their text, but no larger than [maxDp], and small enough for [text] to fit into [widthDp]. */
    fun size(text: String, sp: Float, maxDp: Float, widthDp: Float = Float.MAX_VALUE, isBold: Boolean = true): Float {
        val wanted = min(sp * fontScale, maxDp)
        val width = width(text, wanted, isBold)
        return if (width <= widthDp) wanted else wanted * widthDp / width
    }
}

/** How high lines of this size are, with nothing added. */
internal fun lineHeight(dp: Float): Float = dp * 1.18f

/** How high [text] gets when it may take several lines. Lines do not end full, so a few percent are added. */
internal fun CardSpace.wrappedHeight(text: String, dp: Float, roomDp: Float, isBold: Boolean = false): Float {
    val width = width(text, dp, isBold)
    return lineHeight(dp) * (if (width <= roomDp) 1f else ceil(width * 1.1f / roomDp))
}

private const val UNIT_SHARE = 0.68f

/** "1.85 u": the unit stands smaller than its number. */
internal fun figure(number: String, unit: String, share: Float = UNIT_SHARE): CharSequence =
    SpannableString("$number $unit").apply { setSpan(RelativeSizeSpan(share), number.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

/** A text with its size in dp, worked out before. */
internal fun RemoteViews.text(@IdRes id: Int, text: CharSequence?, sizeDp: Float? = null) {
    setTextViewText(id, text)
    show(id, text != null)
    if (sizeDp != null) setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, sizeDp)
}

internal fun RemoteViews.show(@IdRes id: Int, isVisible: Boolean) = setViewVisibility(id, if (isVisible) View.VISIBLE else View.GONE)

/**
 * The colour follows Android's dark mode at the moment it is drawn. Before Android 12 it can only be the one of this moment, but there
 * this app has no dark mode of its own that could differ.
 */
internal fun RemoteViews.color(context: Context, @IdRes id: Int, method: String, @ColorRes color: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setColor(id, method, color) else setInt(id, method, ContextCompat.getColor(context, color))
}

internal fun RemoteViews.textColor(context: Context, @IdRes id: Int, @ColorRes color: Int) = color(context, id, "setTextColor", color)

internal fun RemoteViews.icon(context: Context, @IdRes id: Int, @DrawableRes icon: Int, @ColorRes tint: Int) {
    setImageViewResource(id, icon)
    color(context, id, "setColorFilter", tint)
}

internal fun RemoteViews.background(@IdRes id: Int, @DrawableRes shape: Int) = setInt(id, "setBackgroundResource", shape)

// --- What a colour stands for ---------------------------------------------------------------------------------------------------

/** What a card is about, in a colour and its soft form behind an icon. */
internal enum class CardTone(@ColorRes val strong: Int, @DrawableRes val soft: Int) {
    ACCENT(R.color.nt_accent, R.drawable.nt_soft_accent),
    OK(R.color.nt_in_range, R.drawable.nt_soft_in_range),
    WARNING(R.color.nt_high, R.drawable.nt_soft_high),
    DANGER(R.color.nt_danger, R.drawable.nt_soft_low),
    QUIET(R.color.nt_text_muted, R.drawable.nt_soft_old),
}

/** Null: a number that must not be taken for the glucose of this moment. */
@ColorRes
internal fun glucoseColor(range: GlucoseRange?): Int = when (range) {
    GlucoseRange.URGENT_LOW -> R.color.nt_urgent_low
    GlucoseRange.LOW -> R.color.nt_low
    GlucoseRange.IN_RANGE -> R.color.nt_in_range
    GlucoseRange.HIGH -> R.color.nt_high
    GlucoseRange.VERY_HIGH -> R.color.nt_very_high
    null -> R.color.nt_text_muted
}

@DrawableRes
internal fun glucoseSoft(range: GlucoseRange?): Int = when (range) {
    GlucoseRange.URGENT_LOW -> R.drawable.nt_soft_urgent_low
    GlucoseRange.LOW -> R.drawable.nt_soft_low
    GlucoseRange.IN_RANGE -> R.drawable.nt_soft_in_range
    GlucoseRange.HIGH -> R.drawable.nt_soft_high
    GlucoseRange.VERY_HIGH -> R.drawable.nt_soft_very_high
    null -> R.drawable.nt_soft_old
}

@DrawableRes
internal fun arrowIcon(trend: GlucoseTrend): Int = when (trend) {
    GlucoseTrend.RISING_FAST -> R.drawable.nt_arrow_rising_fast
    GlucoseTrend.RISING -> R.drawable.nt_arrow_rising
    GlucoseTrend.RISING_SLOWLY -> R.drawable.nt_arrow_rising_slowly
    GlucoseTrend.STEADY -> R.drawable.nt_arrow
    GlucoseTrend.FALLING_SLOWLY -> R.drawable.nt_arrow_falling_slowly
    GlucoseTrend.FALLING -> R.drawable.nt_arrow_falling
    GlucoseTrend.FALLING_FAST -> R.drawable.nt_arrow_falling_fast
}
