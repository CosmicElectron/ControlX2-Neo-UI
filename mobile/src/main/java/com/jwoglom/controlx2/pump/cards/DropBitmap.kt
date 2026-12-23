package com.jwoglom.controlx2.pump.cards

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

// The drop of the bolus page (BolusDrop), standing still: a small glass that fills while the pump delivers. The shape, the liquid and the colours are
// the same. What falls into it is an animation of Android's (nt_drip), because it goes on between two pictures.

/** Insulin is blue. It never turns red, because a red drop is blood: red belongs to the button and to the panel with a warning. */
internal enum class Liquid(@ColorRes val tint: Int) {
    INSULIN(R.color.nt_accent), GIVEN(R.color.nt_in_range), CUT_SHORT(R.color.nt_drop_amber), NOTHING(R.color.nt_text_secondary);

    fun color(c: CxColors): Int = when (this) {
        INSULIN -> c.accent.toArgb()
        GIVEN -> c.glucoseInRange.toArgb()
        // On white the amber of text is dark enough to be read, which makes a brown liquid.
        CUT_SHORT -> if (c.isDark) c.glucoseHigh.toArgb() else 0xFFD08A14.toInt()
        NOTHING -> c.textSecondary.toArgb()
    }
}

internal enum class DropMark { TICK, CROSS }

/** @param level in thousandths */
internal data class DropLook(val level: Int, val liquid: Liquid, val mark: DropMark? = null, val isDripping: Boolean = false)

// The part of the box of 24 by 24 of CxIcons.Drop that is drawn. The vectors nt_glass and nt_drip have the same.
private const val LEFT = 4.7f
private const val TOP = 2.2f
private const val WIDTH = 14.6f
private const val HEIGHT = 20f
internal const val DROP_ASPECT = WIDTH / HEIGHT

/** @param withGlass false when the glass stands behind this picture in a view of its own, with the falling drop between the two */
internal fun drawDrop(look: DropLook, heightDp: Float, density: Float, c: CxColors, withGlass: Boolean = false): Bitmap {
    val px = heightDp * density
    val s = px / HEIGHT
    val bitmap = Bitmap.createBitmap((px * DROP_ASPECT).roundToInt(), px.roundToInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    fun x(v: Float) = (v - LEFT) * s
    fun y(v: Float) = (v - TOP) * s
    val h = 19.4f * s
    val color = look.liquid.color(c)
    fun alpha(a: Float) = ColorUtils.setAlphaComponent(color, (a * 255).roundToInt())
    fun paint(block: Paint.() -> Unit) = Paint(Paint.ANTI_ALIAS_FLAG).apply(block)

    val glass = Path().apply {
        moveTo(x(11.4f), y(3.1f))
        cubicTo(x(9.9f), y(4.85f), x(5f), y(10.7f), x(5f), y(14.9f))
        cubicTo(x(5f), y(18.8f), x(8.1f), y(21.8f), x(12f), y(21.8f))
        cubicTo(x(15.9f), y(21.8f), x(19f), y(18.8f), x(19f), y(14.9f))
        cubicTo(x(19f), y(10.7f), x(14.1f), y(4.85f), x(12.6f), y(3.1f))
        quadTo(x(12f), y(2.4f), x(11.4f), y(3.1f))
        close()
    }
    if (withGlass) canvas.drawPath(glass, paint { this.color = alpha(GLASS / 255f) })

    // Full is full and empty is empty, without a last sliver.
    val level = look.level / 1000f
    val surface = y(22.4f - 20.6f * level)
    val wave = if (level > 0.97f || level < 0.02f) 0f else h * 0.024f
    fun liquid(top: Float, height: Float, phase: Float) = Path().apply {
        moveTo(0f, bitmap.height.toFloat())
        for (i in 0..32) lineTo(bitmap.width * i / 32f, top + sin((i / 32f * 1.15f + phase) * 2 * PI.toFloat()) * height)
        lineTo(bitmap.width.toFloat(), bitmap.height.toFloat())
        close()
    }
    if (level > 0f) {
        // Edges of a clip are not smooth, so the liquid is a path of its own.
        fun inGlass(liquid: Path) = Path().apply { op(liquid, glass, Path.Op.INTERSECT) }
        val run = level * 6f // so that the surface looks different from one picture to the next
        canvas.drawPath(inGlass(liquid(surface - h * 0.018f, wave * 1.25f, 0.55f - run)), paint { this.color = alpha(0.42f) })
        canvas.drawPath(
            inGlass(liquid(surface, wave, run)),
            paint {
                shader = LinearGradient(
                    0f, surface - h * 0.03f, 0f, bitmap.height.toFloat(),
                    intArrayOf(ColorUtils.blendARGB(color, 0xFFFFFFFF.toInt(), 0.20f), color, ColorUtils.blendARGB(color, 0xFF06152E.toInt(), 0.28f)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP,
                )
            },
        )
    }
    canvas.drawPath(glass, paint { this.color = alpha(0.5f); style = Paint.Style.STROKE; strokeWidth = maxOf(h * 0.014f, density) })

    // Light on the glass, from the tip down its left side
    val shine = Path()
    PathMeasure(glass, false).run { getSegment(length * 0.13f, length * 0.27f, shine, true) }
    canvas.save()
    canvas.scale(0.80f, 0.86f, x(12f), y(14f))
    canvas.drawPath(shine, paint { this.color = 0x42FFFFFF; style = Paint.Style.STROKE; strokeWidth = h * 0.028f; strokeCap = Paint.Cap.ROUND })
    canvas.restore()

    look.mark?.let { mark ->
        val line = paint {
            this.color = if (mark == DropMark.CROSS) color else (if (c.isDark) c.background.toArgb() else 0xFFFFFFFF.toInt())
            style = Paint.Style.STROKE; strokeWidth = h * 0.062f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        fun px(v: Float) = x(12f) + v * h
        fun py(v: Float) = y(15f) + v * h
        canvas.drawPath(
            Path().apply {
                if (mark == DropMark.TICK) {
                    moveTo(px(-0.115f), py(0.005f)); lineTo(px(-0.03f), py(0.09f)); lineTo(px(0.125f), py(-0.085f))
                } else {
                    moveTo(px(-0.085f), py(-0.085f)); lineTo(px(0.085f), py(0.085f))
                    moveTo(px(0.085f), py(-0.085f)); lineTo(px(-0.085f), py(0.085f))
                }
            },
            line,
        )
    }
    return bitmap
}

/** How much of the colour there is in the empty glass, of 255. */
private const val GLASS = 44

/**
 * A picture for day and for night. From Android 12 on the app can be dark while Android is light, and the other way round, so Android gets both.
 * Before, there is only the one of this moment.
 */
internal fun RemoteViews.picture(context: Context, @IdRes id: Int, draw: (CxColors) -> Bitmap) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setIcon(id, "setImageIcon", Icon.createWithBitmap(draw(CxLightColors)), Icon.createWithBitmap(draw(CxDarkColors)))
    } else {
        val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        setImageViewBitmap(id, draw(if (isDark) CxDarkColors else CxLightColors))
    }
}

/** The drop of the layouts notif_bolus_*. Null: there is no room for it. */
internal fun RemoteViews.drop(context: Context, look: DropLook?, heightDp: Float) {
    show(R.id.drop_group, look != null)
    if (look == null) return
    icon(context, R.id.glass, R.drawable.nt_glass, look.liquid.tint)
    setInt(R.id.glass, "setImageAlpha", GLASS)
    // Near the top there is no way left to fall.
    show(R.id.drip, look.isDripping && look.level < 800)
    picture(context, R.id.drop) { drawDrop(look, heightDp, context.resources.displayMetrics.density, it) }
}
