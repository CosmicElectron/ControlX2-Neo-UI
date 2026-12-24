package com.jwoglom.controlx2.pump.cards

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.pump.Trouble
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.Urgency

/** What the buttons of the card do. Null: the button is not there. */
internal class PumpCardActions(val bolus: PendingIntent?, val tempRate: PendingIntent?)

private fun Stock.color(isOld: Boolean, quiet: Int): Int = when {
    isOld -> R.color.nt_text_muted
    level == Stock.Level.VERY_LOW -> R.color.nt_danger
    level == Stock.Level.LOW -> R.color.nt_high
    else -> quiet
}

/** What stands under the number: how long it lasts, or in words that there is little left. */
private fun Stock.under(isOld: Boolean): String? = lasts?.text?.takeIf { !isOld } ?: label.takeIf { level != Stock.Level.FINE }

/** The more serious of the two: how little is left, and how soon it ends. */
private fun Stock.underColor(isOld: Boolean): Int = when {
    isOld -> R.color.nt_text_muted
    level == Stock.Level.VERY_LOW || lasts?.urgency == Urgency.TONIGHT -> R.color.nt_danger
    level == Stock.Level.LOW || lasts?.urgency == Urgency.SOON -> R.color.nt_high
    else -> R.color.nt_text_secondary
}

/** "142 u, insulin left, about 4 days" */
private fun Stock.spoken(isOld: Boolean): String =
    listOfNotNull(text, label, lasts?.text?.takeIf { !isOld }?.replace("~", "about ")?.replace("<", "less than ")).joinToString(", ")

/** "142 u left", "battery 72 %": with its name, because beside it stands another number. */
private fun insulinWords(insulin: Stock) = if (insulin.unit != null) "${insulin.text} left" else "cartridge empty"
private fun batteryWords(battery: Stock) = "battery ${battery.text}"

/** What stands before the numbers, with its sign. */
private class Head(val title: String, val line: String?, val tone: CardTone, val icon: Int)

private val PumpCard.head: Head?
    get() = when {
        trouble != null -> Head(trouble.title, trouble.line, CardTone.DANGER, R.drawable.nt_alert)
        headline != null && isConnected -> Head(headline, subline, CardTone.ACCENT, R.drawable.nt_drop)
        headline != null -> Head(headline, subline, CardTone.WARNING, R.drawable.nt_no_link)
        else -> null
    }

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

    val head = card.head?.takeIf { card.headline != null || card.glucose == null }
    if (head != null) {
        v.show(R.id.capsule, false)
        v.emblem(context, head.tone, head.icon)
        val room = space.closedDp - 57f
        first(head.title, room)
        if (head.tone == CardTone.DANGER) v.textColor(context, R.id.line1, R.color.nt_danger)
        note(head.line, room)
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
            // Behind the insulin is a gap, also when nothing follows it.
            v.text(id, text, space.size(text, 12f, secondMax, if (id == R.id.insulin) room - 10f else room, isBold = false))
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

    /** A long name is cut at its end sooner than it becomes too small to read. */
    fun trouble(it: Trouble) {
        v.text(R.id.line1, it.title, space.size(it.title, 15f, firstMax, room).coerceAtLeast(12.5f))
        v.textColor(context, R.id.line1, R.color.nt_danger)
    }

    if (glucose != null && !glucose.isCurrent) {
        val ages = listOf(listOfNotNull(glucose.state, glucose.age).joinToString(", "), glucose.age ?: glucose.state)
        when {
            card.trouble != null -> trouble(card.trouble)
            low.isNotEmpty() -> {
                val both = low.joinToString(", ") { words(it) }.takeIf { low.size > 1 && fitsFirst(it) }
                first(both ?: words(low.first()), room)
                v.textColor(context, R.id.line1, low.first().color(false, R.color.nt_text))
            }
            onBoard != null -> insulinOnBoard(onBoard)
            else -> first(glucose.state, room)
        }
        note(if (low.isEmpty() && onBoard == null && card.trouble == null) glucose.age else ages.firstOrNull { fitsSecond(it) } ?: ages.last(), room)
        if (glucose.isStale) v.textColor(context, R.id.note, R.color.nt_high)
        return v
    }
    when {
        card.trouble != null -> {
            trouble(card.trouble)
            note(listOfNotNull(card.trouble.line, onBoard?.let { "$it u on board" }).firstOrNull { fitsSecond(it) }, room)
        }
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
    val head = card.head
    v.show(R.id.headline_row, head != null)
    if (head != null) {
        v.emblem(context, head.tone, head.icon)
        val room = space.openDp - 44f
        v.text(R.id.headline, head.title, space.size(head.title, 15f, 22f, room))
        v.textColor(context, R.id.headline, if (head.tone == CardTone.DANGER) R.color.nt_danger else R.color.nt_text)
        v.text(R.id.subline, head.line, head.line?.let { space.size(it, 12f, 17f, room, isBold = false) })
    }
    v.hero(context, space, card, chart, unit)
    v.rest(context, space, card, actions)
    return v
}

/** Glucose, the last hours and insulin on board, on one line. Without glucose insulin on board is the large number. */
private fun RemoteViews.hero(context: Context, space: CardSpace, card: PumpCard, chart: CardChart?, unit: GlucoseUnit) {
    val onBoard = card.onBoard
    show(R.id.hero, card.glucose != null || onBoard != null)
    if (card.glucose == null && onBoard == null) return

    val numbers = if (card.areNumbersOld) R.color.nt_text_muted else R.color.nt_accent
    // Insulin on board does not stand still, so an old number says when it was so. A headline has said it already.
    val at = card.numbersFrom?.takeIf { card.headline == null }?.let { " at $it" }.orEmpty()
    val spokenOnBoard = "$onBoard units of insulin on board" + (card.numbersFrom?.let { " at $it" } ?: "")
    val beside = if (card.glucose != null) onBoard else null
    val besideLabel = if (card.glucose != null) "on board$at".takeIf { onBoard != null } else card.note

    val wordSize = 12f * space.fontScale.coerceAtMost(1.3f)
    val besideSize = 22f * space.fontScale.coerceAtMost(1.2f)
    val right = maxOf(beside?.let { space.figureWidth(it, "u", besideSize) } ?: 0f, besideLabel?.let { space.width(it, wordSize, isBold = false) } ?: 0f)
    val arrow = if (card.glucose?.trend != null) 36f else 0f
    val room = space.openDp - arrow - (if (right > 0f) right + 12f else 0f)
    val size = if (card.glucose != null) space.size(card.glucose.text, 40f, 48f, room) else space.size("$onBoard u", 40f, 48f, room)
    val figureWidth = arrow + if (card.glucose != null) space.width(card.glucose.text, size, family = "google-sans") else space.figureWidth(onBoard!!, "u", size, 0.5f)
    fun leftOf(under: String?) = maxOf(figureWidth, under?.let { space.width(it, wordSize, isBold = false) } ?: 0f)
    fun chartRoom(under: String?) = space.openDp - leftOf(under) - 12f - (if (right > 0f) right + 12f else 0f)
    // The change is the first to go where it would take the room of the line.
    val glucose = card.glucose?.let { g -> if (g.change != null && chart != null && chart.readings.size > 1 && chartRoom(g.under) < 52f) g.withoutChange else g }
    val under = if (glucose != null) glucose.under else "insulin on board$at"
    val left = leftOf(under)

    text(R.id.figure, glucose?.text ?: figure(onBoard!!, "u", 0.5f), size)
    textColor(context, R.id.figure, if (glucose != null) glucoseColor(glucose.range) else numbers)
    // Said in full, also where the line has no room to write the change.
    setContentDescription(R.id.figure, card.glucose?.spoken ?: listOfNotNull(spokenOnBoard, card.note).joinToString(". "))
    show(R.id.arrow, glucose?.trend != null)
    glucose?.trend?.let {
        background(R.id.arrow, glucoseSoft(glucose.range))
        icon(context, R.id.arrow, arrowIcon(it), glucoseColor(glucose.range))
    }
    text(R.id.under, under, wordSize)
    textColor(context, R.id.under, if (glucose?.isStale == true) R.color.nt_high else R.color.nt_text_muted)

    show(R.id.on_board_group, right > 0f)
    text(R.id.on_board, beside?.let { figure(it, "u") }, besideSize)
    textColor(context, R.id.on_board, numbers)
    setContentDescription(R.id.on_board, spokenOnBoard)
    text(R.id.on_board_label, besideLabel, wordSize)

    // The line takes what the numbers leave, and it goes when that is too little for a line.
    val chartWidth = space.openDp - left - 12f - (if (right > 0f) right + 12f else 0f)
    val hasChart = chart != null && chart.readings.size > 1 && chartWidth >= 52f
    show(R.id.chart, hasChart)
    show(R.id.no_chart, !hasChart)
    if (hasChart) {
        chart(context, chart!!, ChartLook(chartWidth, CHART_HEIGHT, space.density, CxLightColors, glucose?.range))
        setContentDescription(R.id.chart, spoken(chart, unit))
    }
}

/** As in the layout */
private const val CHART_HEIGHT = 52f

/** What is left in the pump, how long it lasts, and what can be done. */
private fun RemoteViews.rest(context: Context, space: CardSpace, card: PumpCard, actions: PumpCardActions) {
    // Where nothing has been heard from a pump yet, a bolus would lead nowhere.
    val hasNumbers = card.glucose != null || card.onBoard != null || card.insulin != null || card.battery != null
    val bolus = actions.bolus.takeIf { hasNumbers }
    val tempRate = actions.tempRate.takeIf { hasNumbers }
    // With a second button, and in large text, what is left stands in one line, and the buttons have the whole width under it.
    val inLine = tempRate != null || space.fontScale > 1.35f

    tiles(context, space, card, !inLine)
    stockRow(context, space, card, inLine)
    val bolusInRow = bolus != null && !inLine
    val hasStocks = card.insulin != null || card.battery != null
    show(R.id.tiles, !inLine && hasStocks || bolusInRow)
    show(R.id.bolus, bolusInRow)
    show(R.id.buttons, inLine && (bolus != null || tempRate != null))
    show(R.id.temp_rate, tempRate != null)
    show(R.id.bolus2, inLine && bolus != null)
    show(R.id.button_gap, bolus != null && tempRate != null)
    setTextViewTextSize(R.id.temp_rate, TypedValue.COMPLEX_UNIT_DIP, space.size("Temp rate", 15f, 21f, space.openDp / 2f - 20f))
    for ((button, icon, text) in listOf(Triple(R.id.bolus, R.id.bolus_icon, R.id.bolus_text), Triple(R.id.bolus2, R.id.bolus2_icon, R.id.bolus2_text))) {
        val room = if (button == R.id.bolus && hasStocks) space.openDp * 1.2f / 3.2f else space.openDp / 2f
        val size = space.size("Bolus", 15f, 21f, room - 16f)
        setTextViewTextSize(text, TypedValue.COMPLEX_UNIT_DIP, size)
        show(icon, space.width("Bolus", size) + 22f + 20f <= room)
        background(button, if (card.invitesBolus) R.drawable.nt_pill_accent_low else R.drawable.nt_pill_quiet_low)
        textColor(context, text, if (card.invitesBolus) R.color.nt_on_accent else R.color.nt_text)
        color(context, icon, "setColorFilter", if (card.invitesBolus) R.color.nt_on_accent else R.color.nt_text)
        bolus?.let { setOnClickPendingIntent(button, it) }
    }
    tempRate?.let { setOnClickPendingIntent(R.id.temp_rate, it) }
}

/** "142 u" with "~4 days" under it, beside its icon. */
private fun RemoteViews.tiles(context: Context, space: CardSpace, card: PumpCard, isWanted: Boolean) {
    val room = space.openDp / 3.2f - 28f
    val stocks = listOfNotNull(card.insulin, card.battery)
    // When only one has a second line, both numbers still stand at the same height.
    val hasLine = stocks.any { it.under(card.areNumbersOld) != null }
    fun tile(stock: Stock?, tile: Int, icon: Int, tint: Int, text: Int, line: Int) {
        show(tile, isWanted && stock != null)
        if (!isWanted || stock == null) return
        text(text, if (stock.unit != null) figure(stock.number, stock.unit) else stock.number, space.size(stock.text, 15f, 22f, room))
        textColor(context, text, stock.color(card.areNumbersOld, R.color.nt_text))
        color(context, icon, "setColorFilter", stock.color(card.areNumbersOld, tint))
        setContentDescription(text, stock.spoken(card.areNumbersOld))
        val under = stock.under(card.areNumbersOld)
        text(line, under.orEmpty(), space.size(under.orEmpty(), 12f, 17f, room, isBold = false))
        textColor(context, line, stock.underColor(card.areNumbersOld))
        setViewVisibility(line, if (under != null) View.VISIBLE else if (hasLine) View.INVISIBLE else View.GONE)
    }
    tile(card.insulin, R.id.insulin_tile, R.id.insulin_icon, R.color.nt_accent, R.id.insulin, R.id.insulin_lasts)
    tile(card.battery, R.id.battery_tile, R.id.battery_icon, R.color.nt_in_range, R.id.battery, R.id.battery_lasts)
}

/** The same in one line: "142 u ~4 days   72 % ~3 days" */
private fun RemoteViews.stockRow(context: Context, space: CardSpace, card: PumpCard, isWanted: Boolean) {
    val stocks = listOfNotNull(card.insulin, card.battery)
    show(R.id.stock_row, isWanted && stocks.isNotEmpty())
    if (!isWanted) return
    val lines = stocks.mapNotNull { it.under(card.areNumbersOld) }
    val wanted = 14f * space.fontScale.coerceAtMost(1.45f)
    val width = stocks.sumOf { space.width(it.text, wanted).toDouble() } + lines.sumOf { space.width(it, wanted * 0.9f, isBold = false).toDouble() }
    val fixed = 18f * stocks.size + 6f * lines.size + 18f
    val size = wanted * ((space.openDp - fixed) / width.toFloat()).coerceAtMost(1f)
    fun one(stock: Stock?, group: Int, icon: Int, tint: Int, text: Int, line: Int) {
        show(group, stock != null)
        if (stock == null) return
        text(text, stock.text, size)
        textColor(context, text, stock.color(card.areNumbersOld, R.color.nt_text))
        color(context, icon, "setColorFilter", stock.color(card.areNumbersOld, tint))
        setContentDescription(text, stock.spoken(card.areNumbersOld))
        text(line, stock.under(card.areNumbersOld), size * 0.9f)
        textColor(context, line, stock.underColor(card.areNumbersOld))
    }
    one(card.insulin, R.id.insulin2_group, R.id.insulin2_icon, R.color.nt_accent, R.id.insulin2, R.id.insulin2_lasts)
    one(card.battery, R.id.battery2_group, R.id.battery2_icon, R.color.nt_in_range, R.id.battery2, R.id.battery2_lasts)
}

// --- The chart -------------------------------------------------------------------------------------------------------------------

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
    fun draw(colors: CxColors) = drawChart(chart, look.copy(colors = colors))
    val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    // From Android 12 on the app can be dark while Android is light, and the other way round, so Android gets both pictures.
    val hasBoth = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val (first, second) = LastChart.get(listOf(chart, look, isDark || hasBoth)) {
        if (hasBoth) draw(CxLightColors) to draw(CxDarkColors) else draw(if (isDark) CxDarkColors else CxLightColors) to null
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && second != null) {
        setIcon(R.id.chart, "setImageIcon", Icon.createWithBitmap(first), Icon.createWithBitmap(second))
    } else setImageViewBitmap(R.id.chart, first)
}
