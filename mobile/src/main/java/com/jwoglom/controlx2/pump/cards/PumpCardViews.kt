package com.jwoglom.controlx2.pump.cards

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the buttons of the card do. Null: the button is not there. */
internal class PumpCardActions(val bolus: PendingIntent?, val tempRate: PendingIntent?)

private fun Stock.color(isOld: Boolean, quiet: Int): Int = when {
    isOld -> R.color.nt_text_muted
    level == Stock.Level.VERY_LOW -> R.color.nt_danger
    level == Stock.Level.LOW -> R.color.nt_high
    else -> quiet
}

// --- Closed ----------------------------------------------------------------------------------------------------------------------

internal fun pumpClosed(context: Context, card: PumpCard): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_pump_closed)

    // Two lines always fit into the 48 dp, because neither grows beyond this.
    fun first(text: String, widthDp: Float) = v.text(R.id.line1, text, space.size(text, 15f, 18.5f, widthDp))
    fun note(text: String?, widthDp: Float) {
        v.text(R.id.note, text, text?.let { space.size(it, 12f, 15.5f, widthDp, isBold = false) })
        v.show(R.id.insulin, false)
        v.show(R.id.battery, false)
    }

    if (card.headline != null) {
        v.show(R.id.capsule, false)
        v.emblem(context, if (card.isConnected) CardTone.ACCENT else CardTone.WARNING, if (card.isConnected) R.drawable.nt_drop else R.drawable.nt_no_link)
        val room = space.closedDp - 57f
        first(card.headline, room)
        note(card.subline, room)
        return v
    }

    // The capsule: glucose, or without a sensor the insulin, which is then what there is to know.
    v.show(R.id.emblem, false)
    val glucose = card.glucose
    val onBoard = card.onBoard
    val main = glucose?.text ?: onBoard?.let { "$it u" } ?: "--"
    val trend = glucose?.trend
    val mainSize = space.size(main, if (space.closedDp < 250) 25f else 28f, 33f)
    v.text(R.id.figure, if (glucose == null && onBoard != null) figure(onBoard, "u") else main, mainSize)
    v.setContentDescription(R.id.figure, glucose?.spoken ?: onBoard?.let { "$it units of insulin on board" })
    v.show(R.id.arrow, trend != null)
    val color = if (glucose != null) glucoseColor(glucose.range) else if (card.areNumbersOld) R.color.nt_text_muted else R.color.nt_accent
    v.background(R.id.capsule, if (glucose != null) glucoseSoft(glucose.range) else if (card.areNumbersOld) R.drawable.nt_soft_old else R.drawable.nt_soft_accent)
    v.textColor(context, R.id.figure, color)
    trend?.let { v.icon(context, R.id.arrow, arrowIcon(it), color) }
    val room = space.closedDp - 13f - 29f - space.width(main, mainSize, family = "google-sans") - (if (trend != null) 28f else 0f) - 2f

    /** The first of these that fits at a size that can be read. */
    fun fitting(vararg texts: String, sp: Float, maxDp: Float) = texts.firstOrNull { space.width(it, (sp * space.fontScale).coerceAtMost(maxDp)) <= room } ?: texts.last()

    val oldWords = glucose?.takeIf { !it.isCurrent }?.let { fitting(listOfNotNull(it.state, it.age).joinToString(", "), it.age ?: it.state, sp = 12f, maxDp = 15.5f) }
    val insulin = card.insulin
    val battery = card.battery
    when {
        glucose != null && onBoard != null -> {
            val words = fitting("$onBoard u on board", "$onBoard u", sp = 15f, maxDp = 18.5f)
            first(words, room)
            v.textColor(context, R.id.line1, if (card.areNumbersOld) R.color.nt_text_muted else R.color.nt_accent)
            // A number never stands there without its name.
            note(oldWords ?: "on board".takeIf { it !in words }, room)
        }
        glucose != null -> {
            first(oldWords ?: glucose.state, room)
            note(null, room)
        }
        else -> {
            first(if (onBoard == null) "Insulin on board not known" else fitting("insulin on board", "on board", sp = 15f, maxDp = 18.5f), room)
            note(card.note, room)
        }
    }
    val isNoteSet = when {
        glucose != null && onBoard != null -> oldWords != null || space.width("$onBoard u on board", (15f * space.fontScale).coerceAtMost(18.5f)) > room
        glucose != null -> false
        else -> card.note != null
    }
    if (oldWords != null && glucose?.isStale == true) v.textColor(context, if (onBoard != null) R.id.note else R.id.line1, R.color.nt_high)
    if (!isNoteSet && card.areNumbersOld && card.subline != null) {
        note(card.subline, room)
        return v
    }
    if (isNoteSet) return v

    val size = (12f * space.fontScale).coerceAtMost(15.5f)
    // With as many words as fit
    fun fits(a: String?, b: String?) = listOfNotNull(a, b).sumOf { space.width(it, size, isBold = false).toDouble() } + 10 <= room
    val inWords = insulin?.let { if (it.unit != null) "${it.text} left" else it.text } to battery?.let { "battery ${it.text}" }
    val (left, charge) = listOf(inWords, inWords.first to battery?.text).firstOrNull { fits(it.first, it.second) } ?: (insulin?.text to battery?.text)
    v.text(R.id.insulin, left, size)
    v.text(R.id.battery, charge, size)
    insulin?.let {
        v.textColor(context, R.id.insulin, it.color(false, R.color.nt_text_muted))
        v.setContentDescription(R.id.insulin, "${it.text}, ${it.label}")
    }
    battery?.let {
        v.textColor(context, R.id.battery, it.color(false, R.color.nt_text_muted))
        v.setContentDescription(R.id.battery, "${it.text}, ${it.label}")
    }
    return v
}

internal fun RemoteViews.emblem(context: Context, tone: CardTone, icon: Int) {
    background(R.id.emblem, tone.soft)
    icon(context, R.id.emblem, icon, tone.strong)
}

// --- Open ------------------------------------------------------------------------------------------------------------------------

internal fun pumpOpen(context: Context, card: PumpCard, chart: CardChart?, unit: GlucoseUnit, actions: PumpCardActions): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_pump_open)
    val isLarge = space.fontScale > 1.35f
    val hasTwoButtons = actions.bolus != null && actions.tempRate != null

    v.show(R.id.headline_row, card.headline != null)
    if (card.headline != null) {
        v.emblem(context, if (card.isConnected) CardTone.ACCENT else CardTone.WARNING, if (card.isConnected) R.drawable.nt_drop else R.drawable.nt_no_link)
        v.text(R.id.headline, card.headline, space.size(card.headline, 16f, 24f))
        v.text(R.id.subline, card.subline, card.subline?.let { space.size(it, 13f, 19f) })
    }

    // The large number
    val glucose = card.glucose
    val onBoard = card.onBoard
    v.show(R.id.hero, glucose != null || onBoard != null)
    val numbers = if (card.areNumbersOld) R.color.nt_text_muted else R.color.nt_accent
    // Next to a headline there is less room, and the number is an old one.
    val heroSp = if (card.headline != null) 34f else 48f
    // Insulin on board does not stand still, so an old number says when it was so.
    val onBoardLabel = card.numbersFrom?.let { "on board at $it" } ?: "insulin on board"
    if (glucose != null) {
        val beside = if (onBoard == null) 0f else 8f + maxOf(space.width("$onBoard u", 24f * space.fontScale.coerceAtMost(1.3f)), space.width(onBoardLabel, 12f * space.fontScale.coerceAtMost(1.3f), isBold = false))
        val arrow = if (glucose.trend != null) 46f else 0f
        v.text(R.id.figure, glucose.text, space.size(glucose.text, heroSp, heroSp * 1.25f, space.openDp - beside - arrow - 4f))
        v.textColor(context, R.id.figure, glucoseColor(glucose.range))
        v.setContentDescription(R.id.figure, glucose.spoken)
        v.show(R.id.arrow, glucose.trend != null)
        glucose.trend?.let {
            v.background(R.id.arrow, glucoseSoft(glucose.range))
            v.icon(context, R.id.arrow, arrowIcon(it), glucoseColor(glucose.range))
        }
        v.show(R.id.on_board_group, onBoard != null)
        if (onBoard != null) {
            v.text(R.id.on_board, figure(onBoard, "u"), space.size("$onBoard u", 24f, 31f))
            v.textColor(context, R.id.on_board, numbers)
            v.setContentDescription(R.id.on_board, "$onBoard units of")
            v.text(R.id.on_board_label, onBoardLabel, space.size(onBoardLabel, 12f, 15.6f, isBold = false))
        }
    } else if (onBoard != null) {
        v.show(R.id.on_board_group, false)
        v.show(R.id.arrow, false)
        v.text(R.id.figure, figure(onBoard, "u", 0.42f), space.size(onBoard, heroSp, heroSp * 1.25f))
        v.textColor(context, R.id.figure, numbers)
        v.setContentDescription(R.id.figure, "$onBoard units")
    }

    // "In range, rising slowly · 3 min ago". The first words carry the colour of the number, or that of a warning.
    val words: List<Pair<String?, String>> = when {
        glucose != null -> {
            val age = glucose.age?.let { if (glucose.isCurrent) "  ·  $it" else ", $it" }.orEmpty()
            // The arrow says it as well.
            listOf(glucose.state to glucose.direction?.let { ", $it" }.orEmpty() + age, glucose.state to age)
        }
        onBoard != null -> listOf(null to listOfNotNull(onBoardLabel.replaceFirstChar { it.uppercase() }, card.note).joinToString("  ·  "))
        else -> emptyList()
    }
    val wordsWanted = 14f * space.fontScale.coerceAtMost(1.5f)
    val fitting = words.firstOrNull { space.width(it.first.orEmpty() + it.second, wordsWanted) <= space.openDp } ?: words.lastOrNull()
    val rest = fitting?.second
    val wordsSize = fitting?.let { space.size(it.first.orEmpty() + it.second, 14f, wordsWanted, space.openDp.toFloat()) }
    v.show(R.id.words_row, rest != null)
    v.text(R.id.state, glucose?.state, wordsSize)
    v.text(R.id.words, rest, wordsSize)
    if (glucose != null) v.textColor(context, R.id.state, if (glucose.isCurrent) glucoseColor(glucose.range) else if (glucose.isStale) R.color.nt_high else R.color.nt_text)

    // The line goes first when the text needs the room.
    val hasChart = chart != null && chart.readings.size > 1 && !isLarge
    // Beside a headline or a second row of buttons it is lower, so that the card does not outgrow what Android gives it.
    val chartHeight = if (card.headline != null || hasTwoButtons) 58f else if (space.fontScale > 1.15f) 88f else 80f
    v.show(R.id.chart, hasChart)
    if (hasChart) {
        v.chart(context, chart!!, ChartLook(space.openDp.toFloat(), chartHeight, space.density, space.fontScale, CxLightColors, unit, isCurrent = glucose?.isCurrent == true))
        v.setContentDescription(R.id.chart, spoken(chart, unit))
    }

    // What is left, and what can be done
    v.stock(context, space, card.insulin, card.areNumbersOld, R.drawable.nt_drop, R.color.nt_accent, R.id.insulin_tile, R.id.insulin_icon, R.id.insulin, R.id.insulin_label)
    v.stock(context, space, card.battery, card.areNumbersOld, R.drawable.nt_battery, R.color.nt_in_range, R.id.battery_tile, R.id.battery_icon, R.id.battery, R.id.battery_label)
    val bolusInRow = actions.bolus != null && !hasTwoButtons
    v.show(R.id.tiles, card.insulin != null || card.battery != null || bolusInRow)
    v.show(R.id.bolus, bolusInRow)
    v.show(R.id.tiles_gap1, card.insulin != null && card.battery != null)
    v.show(R.id.tiles_gap2, bolusInRow && (card.insulin != null || card.battery != null))
    v.show(R.id.buttons, actions.tempRate != null)
    v.show(R.id.bolus2, hasTwoButtons)
    v.show(R.id.button_gap, hasTwoButtons)
    v.setTextViewTextSize(R.id.temp_rate, TypedValue.COMPLEX_UNIT_DIP, space.size("Temp rate", 15f, 21f, space.openDp / 2f - 20f))
    for ((button, icon, text) in listOf(Triple(R.id.bolus, R.id.bolus_icon, R.id.bolus_text), Triple(R.id.bolus2, R.id.bolus2_icon, R.id.bolus2_text))) {
        val room = if (button == R.id.bolus && (card.insulin != null || card.battery != null)) (space.openDp - 16f) * 1.2f / 3.2f else space.openDp / 2f
        val size = space.size("Bolus", 15f, 21f, room - 16f)
        v.setTextViewTextSize(text, TypedValue.COMPLEX_UNIT_DIP, size)
        v.show(icon, space.width("Bolus", size) + 24f + 24f <= room)
        // Out of reach nothing can be given, so the button does not call out.
        v.background(button, if (card.isConnected) R.drawable.nt_pill_accent else R.drawable.nt_pill_quiet)
        v.textColor(context, text, if (card.isConnected) R.color.nt_on_accent else R.color.nt_text)
        v.color(context, icon, "setColorFilter", if (card.isConnected) R.color.nt_on_accent else R.color.nt_text)
        actions.bolus?.let { v.setOnClickPendingIntent(button, it) }
    }
    actions.tempRate?.let { v.setOnClickPendingIntent(R.id.temp_rate, it) }
    return v
}

private fun RemoteViews.stock(context: Context, space: CardSpace, stock: Stock?, isOld: Boolean, icon: Int, iconColor: Int, tile: Int, iconId: Int, text: Int, label: Int) {
    show(tile, stock != null)
    if (stock == null) return
    val room = (space.openDp - 16f) / 3.2f - 15f
    val size = space.size(stock.text, 15f, 22f, room)
    text(text, if (stock.unit != null) figure(stock.number, stock.unit) else stock.number, size)
    textColor(context, text, stock.color(isOld, R.color.nt_text))
    show(iconId, space.width(stock.text, size) + 18f <= room)
    icon(context, iconId, icon, stock.color(isOld, iconColor))
    // In very large text the icon has to say it, or the number
    val fits = space.fontScale <= 1.35f
    text(label, stock.label.takeIf { fits }, space.size(stock.label, 12f, 15f, room + 2f, isBold = false))
    textColor(context, label, if (!isOld && stock.level != Stock.Level.FINE) stock.color(false, R.color.nt_text_muted) else R.color.nt_text_muted)
    setContentDescription(text, "${stock.text}, ${stock.label}")
}

// --- The chart -------------------------------------------------------------------------------------------------------------------

private fun hours(context: Context): (Long) -> String {
    val format = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a", Locale.getDefault())
    return { format.format(Date(it * 1000)).lowercase(Locale.getDefault()) }
}

private fun spoken(chart: CardChart, unit: GlucoseUnit): String {
    val low = chart.readings.minBy { it.value }.reading.text(unit)
    val high = chart.readings.maxBy { it.value }.reading.text(unit)
    return "Glucose of the last 3 hours, lowest $low, highest $high"
}

/** The last picture. The card is shown again whenever a number changes, and the line changes less often. */
private object LastChart {
    private var drawn: List<Any?> = emptyList()
    private var pictures: Pair<Bitmap, Bitmap?>? = null

    @Synchronized
    fun get(key: List<Any?>, draw: () -> Pair<Bitmap, Bitmap?>): Pair<Bitmap, Bitmap?> =
        pictures?.takeIf { key == drawn } ?: draw().also { drawn = key; pictures = it }
}

private fun RemoteViews.chart(context: Context, chart: CardChart, look: ChartLook) {
    val hour = hours(context)
    fun draw(colors: CxColors) = drawChart(chart, look.copy(colors = colors), hour)
    val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    // From Android 12 on the app can be dark while Android is light, and the other way round, so Android gets both pictures.
    val hasBoth = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val (first, second) = LastChart.get(listOf(chart, look, isDark || hasBoth, hour(0))) {
        if (hasBoth) draw(CxLightColors) to draw(CxDarkColors) else draw(if (isDark) CxDarkColors else CxLightColors) to null
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && second != null) {
        setIcon(R.id.chart, "setImageIcon", Icon.createWithBitmap(first), Icon.createWithBitmap(second))
    } else setImageViewBitmap(R.id.chart, first)
}
