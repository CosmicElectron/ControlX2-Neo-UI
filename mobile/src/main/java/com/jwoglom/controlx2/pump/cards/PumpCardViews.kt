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

/** "142 u left", "battery 72 %": with its name, because beside it stands another number. */
private fun insulinWords(insulin: Stock) = if (insulin.unit != null) "${insulin.text} left" else "cartridge empty"
private fun batteryWords(battery: Stock) = "battery ${battery.text}"

// --- Closed ----------------------------------------------------------------------------------------------------------------------

internal fun pumpClosed(context: Context, card: PumpCard): RemoteViews {
    val space = CardSpace(context)
    val v = RemoteViews(context.packageName, R.layout.notif_pump_closed)

    // Two lines always fit, because neither grows beyond this.
    val firstMax = if (space.isLow) 17f else 18.5f
    val secondMax = if (space.isLow) 14.5f else 15.5f
    fun first(text: String, widthDp: Float) = v.text(R.id.line1, text, space.size(text, 15f, firstMax, widthDp))
    fun note(text: String?, widthDp: Float) = v.text(R.id.note, text, text?.let { space.size(it, 12f, secondMax, widthDp, isBold = false) })
    for (id in listOf(R.id.note, R.id.insulin, R.id.battery)) v.show(id, false)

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
    val mainSize = space.size(main, if (space.closedDp < 250 || space.isLow) 25f else 28f, if (space.isLow) 28f else 33f)
    v.text(R.id.figure, if (glucose == null && onBoard != null) figure(onBoard, "u") else main, mainSize)
    v.setContentDescription(R.id.figure, glucose?.spoken ?: onBoard?.let { "$it units of insulin on board" })
    v.show(R.id.arrow, trend != null)
    val color = if (glucose != null) glucoseColor(glucose.range) else if (card.areNumbersOld) R.color.nt_text_muted else R.color.nt_accent
    v.background(R.id.capsule, if (glucose != null) glucoseSoft(glucose.range) else if (card.areNumbersOld) R.drawable.nt_soft_old else R.drawable.nt_soft_accent)
    v.textColor(context, R.id.figure, color)
    trend?.let { v.icon(context, R.id.arrow, arrowIcon(it), color) }
    val room = space.closedDp - 13f - 29f - space.width(main, mainSize, family = "google-sans") - (if (trend != null) 28f else 0f) - 2f

    val firstSize = (15f * space.fontScale).coerceAtMost(firstMax)
    val secondSize = (12f * space.fontScale).coerceAtMost(secondMax)
    fun fitsFirst(text: String) = space.width(text, firstSize) <= room
    fun fitsSecond(text: String, more: Float = 0f) = space.width(text, secondSize, isBold = false) + more <= room

    // What is nearly used up comes before everything that is as it should be, and the worse one before the other.
    val low = listOfNotNull(card.insulin, card.battery).filter { it.level != Stock.Level.FINE }.sortedByDescending { it.level }
    fun words(stock: Stock) = if (stock === card.insulin) insulinWords(stock) else batteryWords(stock)

    /** Insulin and battery, as many as there is room for. A number never stands there without its name. */
    fun stocks() {
        fun show(id: Int, stock: Stock, text: String) {
            v.text(id, text, space.size(text, 12f, secondMax, room, isBold = false))
            v.textColor(context, id, stock.color(false, R.color.nt_text_muted))
            v.setContentDescription(id, "${stock.text}, ${stock.label}")
        }
        val insulin = card.insulin
        val battery = card.battery
        when {
            insulin != null && battery != null && fitsSecond(insulinWords(insulin) + batteryWords(battery), 10f) -> {
                show(R.id.insulin, insulin, insulinWords(insulin))
                show(R.id.battery, battery, batteryWords(battery))
            }
            insulin != null && battery != null && fitsSecond(insulinWords(insulin) + battery.text, 24f) -> {
                show(R.id.insulin, insulin, insulinWords(insulin))
                show(R.id.battery, battery, battery.text)
                v.show(R.id.battery_icon, true)
                v.color(context, R.id.battery_icon, "setColorFilter", battery.color(false, R.color.nt_text_muted))
            }
            else -> (low.firstOrNull() ?: insulin ?: battery)?.let { show(if (it === insulin) R.id.insulin else R.id.battery, it, words(it)) }
        }
    }

    /** Insulin on board, with its whole name when there is room, and otherwise with the drop that stands for it. */
    fun insulinOnBoard(amount: String) {
        val whole = "$amount u on board"
        val hasName = fitsFirst(whole)
        first(if (hasName) whole else "$amount u", room)
        val tint = if (card.areNumbersOld) R.color.nt_text_muted else R.color.nt_accent
        v.textColor(context, R.id.line1, tint)
        v.setContentDescription(R.id.line1, "$amount units of insulin on board")
        val isCurrent = glucose?.isCurrent != false
        // Under it is room for its name, unless something there is more urgent.
        if (!hasName && low.isEmpty() && isCurrent && !card.areNumbersOld) return note("on board", room)
        if (!hasName) {
            v.show(R.id.line1_icon, true)
            v.color(context, R.id.line1_icon, "setColorFilter", tint)
        }
        if (!isCurrent) return
        if (low.isEmpty() && card.numbersFrom != null) note("as of ${card.numbersFrom}", room) else stocks()
    }

    if (glucose != null && !glucose.isCurrent) {
        val ages = listOf(listOfNotNull(glucose.state, glucose.age).joinToString(", "), glucose.age ?: glucose.state)
        when {
            low.isNotEmpty() -> {
                val both = low.joinToString(", ") { words(it) }.takeIf { low.size > 1 && fitsFirst(it) }
                first(both ?: words(low.first()), room)
                v.textColor(context, R.id.line1, low.first().color(false, R.color.nt_text))
            }
            onBoard != null -> insulinOnBoard(onBoard)
            else -> first(glucose.state, room)
        }
        note(if (low.isEmpty() && onBoard == null) glucose.age else ages.firstOrNull { fitsSecond(it) } ?: ages.last(), room)
        if (glucose.isStale) v.textColor(context, R.id.note, R.color.nt_high)
        return v
    }
    when {
        glucose != null && onBoard != null -> insulinOnBoard(onBoard)
        glucose != null -> {
            first(glucose.state, room)
            stocks()
        }
        else -> {
            first(if (onBoard == null) "Insulin on board not known" else if (fitsFirst("insulin on board")) "insulin on board" else "on board", room)
            if (low.isNotEmpty()) stocks() else if (card.note != null) note(card.note, room) else if (card.numbersFrom != null) note("as of ${card.numbersFrom}", room) else stocks()
        }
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
    // With a second button, and in large text, what is left stands in one line, and the buttons have the whole width under it.
    val inLine = actions.tempRate != null || isLarge
    val hasTwoButtons = actions.bolus != null && actions.tempRate != null

    v.show(R.id.headline_row, card.headline != null)
    if (card.headline != null) {
        v.emblem(context, if (card.isConnected) CardTone.ACCENT else CardTone.WARNING, if (card.isConnected) R.drawable.nt_drop else R.drawable.nt_no_link)
        // Where there is less height, in one line each
        val room = if (space.isLow) space.openDp - 52f else Float.MAX_VALUE
        v.text(R.id.headline, card.headline, space.size(card.headline, 16f, 24f, room))
        v.text(R.id.subline, card.subline, card.subline?.let { space.size(it, 13f, 19f, room, isBold = false) })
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

    // The line gets what the rest leaves of the height that Android gives a card, and it goes first when the text needs the room.
    val headlineHeight = if (card.headline == null) 0f else 10f + maxOf(40f, lineHeight(minOf(16f * space.fontScale, 24f)) + 2f + lineHeight(minOf(13f * space.fontScale, 19f)))
    val stockSize = 14f * space.fontScale.coerceAtMost(1.45f)
    val used = headlineHeight + lineHeight(heroSp * space.fontScale.coerceAtMost(1.25f)) + 2f + lineHeight(wordsWanted) +
        (if (inLine) 8f + lineHeight(stockSize) + 52f else 60f)
    val chartHeight = minOf(space.openHeight - used - 8f, if (space.fontScale > 1.15f) 88f else 80f)
    val hasChart = chart != null && chart.readings.size > 1 && !isLarge && chartHeight >= 44f
    v.show(R.id.chart, hasChart)
    if (hasChart) {
        v.chart(context, chart!!, ChartLook(space.openDp.toFloat(), chartHeight, space.density, space.fontScale, CxLightColors, unit, isCurrent = glucose?.isCurrent == true))
        v.setContentDescription(R.id.chart, spoken(chart, unit))
    }

    // What is left, and what can be done
    v.stock(context, space, card.insulin.takeIf { !inLine }, card.areNumbersOld, R.drawable.nt_drop, R.color.nt_accent, R.id.insulin_tile, R.id.insulin_icon, R.id.insulin, R.id.insulin_label)
    v.stock(context, space, card.battery.takeIf { !inLine }, card.areNumbersOld, R.drawable.nt_battery, R.color.nt_in_range, R.id.battery_tile, R.id.battery_icon, R.id.battery, R.id.battery_label)
    v.stockRow(context, space, card, inLine, stockSize)
    val bolusInRow = actions.bolus != null && !inLine
    val hasStocks = !inLine && (card.insulin != null || card.battery != null)
    v.show(R.id.tiles, hasStocks || bolusInRow)
    v.show(R.id.bolus, bolusInRow)
    v.show(R.id.tiles_gap1, !inLine && card.insulin != null && card.battery != null)
    v.show(R.id.tiles_gap2, bolusInRow && hasStocks)
    v.show(R.id.buttons, inLine && (actions.bolus != null || actions.tempRate != null))
    v.show(R.id.temp_rate, actions.tempRate != null)
    v.show(R.id.bolus2, inLine && actions.bolus != null)
    v.show(R.id.button_gap, hasTwoButtons)
    v.setTextViewTextSize(R.id.temp_rate, TypedValue.COMPLEX_UNIT_DIP, space.size("Temp rate", 15f, 21f, space.openDp / 2f - 20f))
    for ((button, icon, text) in listOf(Triple(R.id.bolus, R.id.bolus_icon, R.id.bolus_text), Triple(R.id.bolus2, R.id.bolus2_icon, R.id.bolus2_text))) {
        val room = if (button == R.id.bolus && hasStocks) (space.openDp - 16f) * 1.2f / 3.2f else space.openDp / 2f
        val size = space.size("Bolus", 15f, 21f, room - 16f)
        v.setTextViewTextSize(text, TypedValue.COMPLEX_UNIT_DIP, size)
        v.show(icon, space.width("Bolus", size) + 24f + 24f <= room)
        v.background(button, if (card.invitesBolus) R.drawable.nt_pill_accent else R.drawable.nt_pill_quiet)
        v.textColor(context, text, if (card.invitesBolus) R.color.nt_on_accent else R.color.nt_text)
        v.color(context, icon, "setColorFilter", if (card.invitesBolus) R.color.nt_on_accent else R.color.nt_text)
        actions.bolus?.let { v.setOnClickPendingIntent(button, it) }
    }
    actions.tempRate?.let { v.setOnClickPendingIntent(R.id.temp_rate, it) }
    return v
}

/** "142 u left   battery 72 %", in one line. */
private fun RemoteViews.stockRow(context: Context, space: CardSpace, card: PumpCard, isWanted: Boolean, wanted: Float) {
    val insulin = card.insulin.takeIf { isWanted }
    val battery = card.battery.takeIf { isWanted }
    show(R.id.stock_row, insulin != null || battery != null)
    if (insulin == null && battery == null) return
    val icons = 18f * listOfNotNull(insulin, battery).size + 18f
    val size = space.size(insulin?.let(::insulinWords).orEmpty() + battery?.let(::batteryWords).orEmpty(), wanted, wanted, space.openDp - icons)
    fun one(stock: Stock?, icon: Int, id: Int, text: String?, tint: Int) {
        show(icon, stock != null)
        text(id, text, size)
        if (stock == null) return
        textColor(context, id, stock.color(card.areNumbersOld, R.color.nt_text))
        color(context, icon, "setColorFilter", stock.color(card.areNumbersOld, tint))
    }
    one(insulin, R.id.insulin2_icon, R.id.insulin2, insulin?.let(::insulinWords), R.color.nt_accent)
    one(battery, R.id.battery2_icon, R.id.battery2, battery?.let(::batteryWords), R.color.nt_in_range)
}

private fun RemoteViews.stock(context: Context, space: CardSpace, stock: Stock?, isOld: Boolean, icon: Int, iconColor: Int, tile: Int, iconId: Int, text: Int, label: Int) {
    show(tile, stock != null)
    if (stock == null) return
    val room = (space.openDp - 16f) / 3.2f - 4f
    val size = space.size(stock.text, 15f, 22f, room)
    text(text, if (stock.unit != null) figure(stock.number, stock.unit) else stock.number, size)
    textColor(context, text, stock.color(isOld, R.color.nt_text))
    show(iconId, space.width(stock.text, size) + 18f <= room)
    icon(context, iconId, icon, stock.color(isOld, iconColor))
    text(label, stock.label, space.size(stock.label, 12f, 15f, room + 2f, isBold = false))
    textColor(context, label, if (!isOld && stock.level != Stock.Level.FINE) stock.color(false, R.color.nt_text_secondary) else if (isOld) R.color.nt_text_muted else R.color.nt_text_secondary)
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
