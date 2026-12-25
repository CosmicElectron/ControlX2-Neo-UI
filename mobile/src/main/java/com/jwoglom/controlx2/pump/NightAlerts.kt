package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.alerts.AlertSeverity
import com.jwoglom.controlx2.shared.alerts.AlertTopic
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

// The alerts for the night: what is due, when, and in which words. The clock, the zone and the memory are given from outside. NightAlertKeeper.kt does the
// showing and the alarms of Android, NightNotices.kt the notifications. docs/redesign/changes/night-alerts.md says what they are for.

/** Without contact for this long, a pump whose battery was nearly empty is taken to be off. */
internal val LOST_BEFORE_ALARM: Duration = Duration.ofMinutes(10)
internal val STOPPED_BEFORE_ALARM: Duration = Duration.ofMinutes(20)

/** "10 minutes" on the alarm. */
internal val RINGS_LATER: Duration = Duration.ofMinutes(10)

/** An alarm that nobody puts away: it rings, is quiet, and rings again until the night is over. It wakes a deep sleeper, and an empty bedroom is not rung at for hours. */
internal val RINGS_FOR: Duration = Duration.ofMinutes(10)
internal val QUIET_FOR: Duration = Duration.ofMinutes(5)

/** While an alarm stands, one of Android's is never further ahead than this. If the app has ended, that one starts it again, and the bell with it. */
internal val STILL_RINGS: Duration = Duration.ofMinutes(3)

/**
 * At night there is always an alarm of Android's this far ahead, and whatever the pump says pushes it on. It only goes off when nothing has been looked at for
 * so long: when Android has ended the app without starting it again. Then it starts it.
 */
internal val STILL_THERE: Duration = Duration.ofHours(1)

/** A battery at or under this, and then no contact. */
internal const val NEARLY_FLAT = 10

/** The bedtime check looks twice. */
internal val SECOND_LOOK: Duration = Duration.ofMinutes(45)

/** For the bedtime check: with an estimate, an hour to spare after the night. Without one, the first of these. Under the second always. */
private val TO_SPARE: Duration = Duration.ofHours(1)
internal const val ENOUGH_WITHOUT_ESTIMATE = 35
internal const val ALWAYS_TOO_LITTLE = 20

/** What was heard longer ago says too little about the coming night. */
private val HEARD_LATELY: Duration = Duration.ofHours(2)

/** Who has had no contact for a day knows it, or has put the pump away. And a level of yesterday says nothing. */
private val LONGEST_LOSS: Duration = Duration.ofHours(24)

/** "Insulin is stopped" has to be this new when it is told. */
private val OF_NOW: Duration = Duration.ofMinutes(2)

/** After a longer silence "stopped" is a new stop: insulin may have run in between. */
private val SAME_STOP: Duration = Duration.ofMinutes(30)

/** The regular round of questions sleeps with the phone. When the pump says something by itself and its levels are older than this, they are asked for. */
private val LEVELS_GET_OLD: Duration = Duration.ofMinutes(10)
private val ASK_EVERY: Duration = Duration.ofMinutes(5)

/** Longer than reading two weeks of history takes. After that it is decided without an estimate. */
private val ESTIMATE_WITHIN: Duration = Duration.ofMinutes(1)

/** By how much a level has to rise to be a charge, or another cartridge. The figures wander a little. */
private const val HAS_RISEN = 10

internal data class NightSettings(
    val start: LocalTime = LocalTime.of(22, 0),
    val end: LocalTime = LocalTime.of(7, 0),
    val bedtime: LocalTime = LocalTime.of(21, 30),
    val checksAtBedtime: Boolean = true,
    val warnsWhenOff: Boolean = true,
    val warnsWhenStopped: Boolean = true,
) {
    fun isNight(at: Instant, zone: ZoneId): Boolean {
        val t = at.atZone(zone).toLocalTime()
        return when {
            start == end -> true
            start < end -> t >= start && t < end
            else -> t >= start || t < end
        }
    }
}

/** The last time it was [time] o'clock, now included. On a day the clocks change it is still that time on the wall. */
internal fun lastTimeItWas(time: LocalTime, at: Instant, zone: ZoneId): Instant {
    val today = at.atZone(zone).toLocalDate()
    return listOf(today, today.minusDays(1), today.minusDays(2)).map { it.atTime(time).atZone(zone).toInstant() }.first { it <= at }
}

internal fun nextTimeItIs(time: LocalTime, after: Instant, zone: ZoneId): Instant {
    val today = after.atZone(zone).toLocalDate()
    return listOf(today, today.plusDays(1), today.plusDays(2)).map { it.atTime(time).atZone(zone).toInstant() }.first { it > after }
}

/** What is true of the phone at this moment. The rest the rules have heard from the pump. */
internal data class NightWorld(
    /** The app's link is on, a pump is paired and the phone (not the watch) holds it. */
    val isWatching: Boolean,
    val isConnected: Boolean,
    val zone: ZoneId,
    val settings: NightSettings = NightSettings(),
    val bluetoothOn: Boolean = true,
    /** What the pump reports, for the reason why insulin is stopped. */
    val trouble: Trouble? = null,
    /** Insulin can be started again in the app. A t:slim X2 takes that only on its own screen. */
    val startsInApp: Boolean = false,
)

internal data class NightWords(val title: String, val text: String)

internal const val BEFORE_YOU_SLEEP = " before you sleep"
internal const val CHARGE_AND_CHANGE = "Charge the pump, change the cartridge"

internal sealed interface NightMove {
    /** The alarm, with new words. There is one, and it takes the place of the last. For how long its bell rings: [NightAlerts.ringsUntil]. */
    data class Ring(val words: NightWords) : NightMove
    data object StopRinging : NightMove
    /** By day: an ordinary notification that insulin has been stopped for a while, or that the pump may be off after a night in which nobody has heard the alarm. */
    data class Say(val words: NightWords) : NightMove
    data object Unsay : NightMove
    /** @param isNews with a sound. Otherwise only one of two things has been seen to. */
    data class Bedtime(val words: NightWords, val isNews: Boolean, val until: Instant) : NightMove
    data object BedtimeOver : NightMove
    /** The levels, and whether insulin runs. @param isDecision something is about to be told, and the phone must not fall asleep over the answer. */
    data class Ask(val isDecision: Boolean) : NightMove
    /** How long battery and insulin last is to be worked out anew. The answer goes to [NightAlerts.onWorkedOut]. */
    data object WorkOut : NightMove
}

/** When the rules have to be looked at again although nothing new comes in. */
internal data class NightTimes(
    /** A time on the wall: the bedtime check, the beginning of the night. */
    val onTheClock: Instant?,
    /** So much time from now, whatever the clock on the wall does. */
    val fromNow: Instant?,
)

/** The shorter ends of the estimates. Null: there is no estimate. What lasts longer than anybody can look ahead has an end far away. */
internal data class NightEnds(val battery: Instant? = null, val insulin: Instant? = null)

/** What has to outlive the app: what the pump said last, and what has been told. */
internal interface NightMemory {
    fun load(): Map<String, String>
    fun save(all: Map<String, String>)
}

private class Kept<T : Any>(
    private val all: MutableMap<String, String>, private val under: String?, private val read: (String) -> T?, private val write: (T) -> String,
) : ReadWriteProperty<Any?, T?> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): T? = all[under ?: property.name]?.let(read)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T?) {
        val key = under ?: property.name
        if (value == null) all.remove(key) else all[key] = write(value)
    }
}

/** How far one alarm is. */
private enum class Alarm {
    /** It has rung and nobody has put it away. */
    RINGS,
    /** "10 minutes" */
    LATER,
    /** "OK, I'm up": not again for the same reason. */
    OVER,
    /** The night went by and nobody has put it away. It stands as an ordinary notification, until the next night or until it is not true any more. */
    BY_DAY,
}

/**
 * Knows what the pump has said, and says what is to be told of it. Belongs to the service.
 *
 * - **Bedtime check**: once a night, at a time of the clock on the wall, and again 45 minutes later.
 * - **The pump may be off**: at night, 10 minutes without contact, and the battery was nearly empty, had an alarm, or has run out by the estimate.
 *   Contact that is lost with a good battery is left to "Warn when data stops" (DataGaps.kt), and one gap is never told by both.
 * - **Insulin is stopped** for 20 minutes, while the pump answers. The pump itself says so, with the sign on its home screen that stands for insulin that is
 *   stopped ([BasalStatus.PUMP_SUSPENDED]). For a basal rate of zero, for basal that Basal-IQ pauses and for basal that Control-IQ lowers it has other signs,
 *   and with those insulin is not stopped.
 *
 * Every time is a real moment. The pump's clock is never used, so it does not matter when it is off.
 *
 * @param clock a moment as the phone writes it: "1:40 am"
 * @param aboutHour only its hour, never later than it is: "about 3 am"
 */
internal class NightAlerts(
    private val memory: NightMemory,
    private val contact: PumpContact,
    private val clock: (Instant) -> String,
    private val aboutHour: (Instant) -> String,
    private val now: () -> Instant = Instant::now,
) {
    private val all = memory.load().toMutableMap()
    private var saved: Map<String, String> = all.toMap()

    private fun moment(under: String? = null) = Kept(all, under, { it.toLongOrNull()?.let(Instant::ofEpochMilli) }, { "${it.toEpochMilli()}" })
    private fun number() = Kept(all, null, String::toIntOrNull, Int::toString)
    private fun words() = Kept(all, null, { it }, { it })
    private fun flag() = Kept(all, null, String::toBooleanStrictOrNull, Boolean::toString)

    // --- What the pump said last ------------------------------------------------------------------------------------------------

    private var pump by number()
    private var percent by number()
    private var percentAt by moment()
    private var charging by flag()
    private var batteryAlarm by flag()
    private var units by number()
    private var unitsAt by moment()
    private var stoppedSince by moment()
    private var stoppedHeard by moment()
    /** The link was lost, and nothing has been heard since. */
    private var lostAt by moment()
    /** [NightEnds], and for which level the battery's was worked out. */
    private var batteryEnd by moment()
    private var insulinEnd by moment()
    private var endsFor by moment()

    // --- What was told ------------------------------------------------------------------------------------------------------------

    private inner class Slot(name: String) {
        var state by Kept(all, name, { s -> Alarm.entries.firstOrNull { it.name == s } }, { it.name })
        /** When it rings the next time, also while it rings. */
        var at by moment("$name-at")
        fun clear() {
            state = null
            at = null
        }
    }

    private val off = Slot("off")
    private val stopped = Slot("stopped")
    /** True: this stop was told by day. False: it was not, but a notification about the one before may still stand. */
    private var toldByDay by flag()

    /** The last bedtime check that was begun, by its time on the wall. */
    private var checked by moment()
    /** When it looks next. Null when it is done for this night. */
    private var look by moment()
    private var looks by number()
    private var saidPercent by number()
    private var saidBattery by words()
    private var saidUnits by number()
    private var saidInsulin by words()

    // Only while the app runs.
    private var alerts = PumpAlerts()
    /** An alarm stands on the screen. After a start of the app it has to be shown again. */
    private var isShown = false
    /** When the pump was asked because of something that is about to be told here. "Data has stopped" asks for other things. */
    private var askedAt: Instant? = null
    private var isAnotherPump = false
    private var backSince: Instant? = null
    private var levelsAskedAt: Instant? = null
    private var workOutAt: Instant? = null
    private var workedOutAt: Instant? = null

    init {
        // The clock was set back while the app was not there. How long ago all of it was, nobody can tell any more.
        val at = now()
        fun isAhead(moment: Instant?) = moment != null && moment > at.plus(OF_NOW)
        if (listOf(percentAt, unitsAt, stoppedSince, stoppedHeard, lostAt).any(::isAhead)) {
            percentAt = null
            unitsAt = null
            stoppedHeard = null
            stoppedSince = stoppedSince?.let { at }
            lostAt = lostAt?.let { at }
            batteryEnd = null
            insulinEnd = null
            endsFor = null
            for (slot in listOf(off, stopped)) slot.at = slot.at?.let { at.plus(RINGS_LATER) }
            look = look?.let { at }
        }
    }

    private fun save() {
        if (all == saved) return
        saved = all.toMap()
        memory.save(saved)
    }

    /** The alarm that the pump may be off stands, or stood in this gap: the notice about it would say it twice. */
    val hasToldOfThePump: Boolean @Synchronized get() = off.state != null

    /** What stands, or should. For a service that begins. */
    val isRinging: Boolean @Synchronized get() = off.state == Alarm.RINGS || stopped.state == Alarm.RINGS
    val hasSaidStopped: Boolean @Synchronized get() = toldByDay != null || hasSaidPumpOff
    val hasSaidPumpOff: Boolean @Synchronized get() = off.state == Alarm.BY_DAY

    /** An estimate is being worked out, and something waits for it. */
    @Synchronized
    fun isWorkingOut(): Boolean = workOutAt?.let { it > (workedOutAt ?: Instant.MIN) && now() < it.plus(ESTIMATE_WITHIN) } == true

    // --- What comes in ------------------------------------------------------------------------------------------------------------

    /** Which pump this is. Nothing that another one has said is true of it. */
    @Synchronized
    fun onPump(sid: Int) {
        if (sid <= 0 || pump == sid) return
        if (pump != null) {
            val done = checked
            all.clear()
            checked = done
            alerts = PumpAlerts()
            isAnotherPump = true
        }
        pump = sid
    }

    @Synchronized
    fun onMessage(message: Message) {
        val at = now()
        contact.heard(at)
        if (lostAt != null || backSince == null) {
            lostAt = null
            backSince = at
            // It is asked for everything after a connection. What it said of its alarms before may be over.
            alerts = PumpAlerts()
            if (off.state != null) {
                // It was away long enough for an alarm. If insulin is stopped now, that counts from now on, whatever was put away before.
                stoppedSince = null
                if (stopped.state != Alarm.RINGS) stopped.clear()
                if (off.state != Alarm.RINGS && off.state != Alarm.BY_DAY) off.clear()
            }
        }
        when {
            message is CurrentBatteryAbstractResponse -> {
                percent = message.batteryPercent
                percentAt = at
                chargingOf(message)?.let { charging = it }
                batteryEnd = null
                endsFor = null
            }
            message is InsulinStatusResponse -> {
                units = message.currentInsulinAmount
                unitsAt = at
            }
            message is HomeScreenMirrorResponse -> when (basalStatusOf(message.basalStatusIcon)) {
                BasalStatus.PUMP_SUSPENDED -> isStopped(at)
                // No sign, or one that nobody knows. That is not a word about insulin that runs again.
                BasalStatus.UNKNOWN -> if (stoppedSince != null) stoppedHeard = at
                else -> {
                    stoppedSince = null
                    stoppedHeard = null
                }
            }
            NotificationBundle.isNotificationResponse(message) -> {
                alerts = alerts.with(message)
                batteryAlarm = alertEntries(alerts.get()).any { it.text.topic == AlertTopic.BATTERY && it.severity == AlertSeverity.DANGER }
            }
        }
        save()
    }

    private fun isStopped(at: Instant) {
        val heard = stoppedHeard
        if (stoppedSince == null || heard == null || Duration.between(heard, at) > SAME_STOP) {
            stoppedSince = at
            if (stopped.state != Alarm.RINGS) stopped.clear()
            if (toldByDay != null) toldByDay = false
        }
        stoppedHeard = at
    }

    @Synchronized
    fun onWorkedOut(ends: NightEnds) {
        workedOutAt = now()
        batteryEnd = ends.battery
        insulinEnd = ends.insulin
        endsFor = percentAt
        save()
    }

    /** "OK, I'm up", or it was swiped away. Whoever is up has heard all of it. */
    @Synchronized
    fun putAway() = forRinging {
        it.state = Alarm.OVER
        it.at = null
    }

    /** "10 minutes" */
    @Synchronized
    fun later() = forRinging {
        it.state = Alarm.LATER
        it.at = now().plus(RINGS_LATER)
    }

    private fun forRinging(what: (Slot) -> Unit) {
        listOf(off, stopped).filter { it.state == Alarm.RINGS }.forEach(what)
        save()
    }

    /** "Leave it": nothing more about it this night. */
    @Synchronized
    fun leaveIt() {
        look = null
        forgetBedtime()
        save()
    }

    /** The phone's clock was set. What was ten minutes ago still is, and only the times on the wall are others. */
    @Synchronized
    fun clockWasSet(by: Duration) {
        percentAt = percentAt?.plus(by)
        unitsAt = unitsAt?.plus(by)
        stoppedSince = stoppedSince?.plus(by)
        stoppedHeard = stoppedHeard?.plus(by)
        lostAt = lostAt?.plus(by)
        batteryEnd = batteryEnd?.plus(by)
        insulinEnd = insulinEnd?.plus(by)
        endsFor = endsFor?.plus(by)
        off.at = off.at?.plus(by)
        stopped.at = stopped.at?.plus(by)
        look = look?.plus(by)
        backSince = backSince?.plus(by)
        askedAt = askedAt?.plus(by)
        levelsAskedAt = levelsAskedAt?.plus(by)
        workOutAt = workOutAt?.plus(by)
        workedOutAt = workedOutAt?.plus(by)
        contact.clockWasSet(by)
        save()
    }

    // --- What is to be done ---------------------------------------------------------------------------------------------------------

    /** What to do now, in this order. The same again at once gives nothing. */
    @Synchronized
    fun check(world: NightWorld): List<NightMove> {
        val at = now()
        val moves = mutableListOf<NightMove>()
        if (isAnotherPump) {
            stopRinging(moves)
            moves += listOf(NightMove.Unsay, NightMove.BedtimeOver)
        }
        isAnotherPump = false
        if (!world.isWatching) {
            nothing(moves)
        } else {
            if (!world.isConnected && lostAt == null) {
                lostAt = at
                backSince = null
            }
            // The app was not running for a day.
            if (stoppedHeard?.let { Duration.between(it, at) > LONGEST_LOSS } == true) stoppedSince = null
            pumpOff(at, world, moves)
            insulinStopped(at, world, moves)
            bedtime(at, world, moves)
            keepLevelsNew(at, world, moves)
        }
        save()
        return moves
    }

    private fun nothing(moves: MutableList<NightMove>) {
        if (isRinging) stopRinging(moves)
        if (hasSaidStopped) moves += NightMove.Unsay
        if (hasBedtime()) moves += NightMove.BedtimeOver
        off.clear()
        stopped.clear()
        toldByDay = null
        look = null
        forgetBedtime()
        // What happens while nobody watches is not known afterwards.
        lostAt = null
        stoppedSince = null
        stoppedHeard = null
    }

    /**
     * Asks before something is told that may have changed while the phone slept.
     * @return false when there is nothing to wait for: the pump was asked just now and has not answered
     */
    private fun asks(at: Instant, moves: MutableList<NightMove>): Boolean {
        val waited = askedAt?.let { Duration.between(it, at) }
        if (waited == null || waited >= ASK_EVERY || waited.isNegative) {
            askedAt = at
            contact.asked(at)
            levelsAskedAt = at
            moves += NightMove.Ask(isDecision = true)
            return true
        }
        return waited < ANSWER_WITHIN
    }

    private fun workOut(at: Instant, moves: MutableList<NightMove>) {
        workOutAt = at
        moves += NightMove.WorkOut
    }

    private fun isDue(slot: Slot, at: Instant) = slot.at.let { it == null || at >= it }

    private fun ring(slot: Slot, at: Instant, moves: MutableList<NightMove>, words: NightWords) {
        slot.state = Alarm.RINGS
        // Of an app that was gone for a moment the bell goes on, and does not begin its ten minutes anew.
        if (isDue(slot, at)) slot.at = at.plus(RINGS_FOR).plus(QUIET_FOR)
        isShown = true
        moves += NightMove.Ring(words)
    }

    private fun stopRinging(moves: MutableList<NightMove>) {
        isShown = false
        moves += NightMove.StopRinging
    }

    /** Whether an alarm has to be shown, or shown again. */
    private fun begins(slot: Slot, at: Instant) = !isShown || isDue(slot, at)

    /** The night is over. An alarm that was asked for with "10 minutes" and began by day rings its ten minutes. */
    private fun isNightOver(slot: Slot, at: Instant, world: NightWorld): Boolean {
        if (slot.state != Alarm.RINGS || world.settings.isNight(at, world.zone)) return false
        val quietFrom = slot.at?.minus(QUIET_FOR) ?: return true
        return at >= quietFrom || world.settings.isNight(quietFrom.minus(RINGS_FOR), world.zone)
    }

    /** Until when the bell rings now, or null when it is quiet. */
    @Synchronized
    fun ringsUntil(world: NightWorld): Instant? {
        val slot = listOf(off, stopped).firstOrNull { it.state == Alarm.RINGS } ?: return null
        if (!isShown || !world.isWatching || isNightOver(slot, now(), world)) return null
        return slot.at?.minus(QUIET_FOR)?.takeIf { it > now() }
    }

    // --- The pump may be off

    /** Since when there is no contact. A link that is up, with a pump that says nothing, is one that only seems to stand. */
    private fun awaySince(at: Instant, isConnected: Boolean): Instant? =
        lostAt ?: contact.lastHeard?.takeIf { isConnected && at >= it.plus(LOST_BEFORE_ALARM) }

    /** On the charger a low battery is no reason for a pump to switch itself off. */
    private fun isBatteryKnown(at: Instant) = percent != null && percentAt?.let { Duration.between(it, at) <= LONGEST_LOSS } == true && charging != true

    /** From when on the battery is taken to be empty, or null when nothing says so. */
    private fun flatFrom(at: Instant): Instant? = when {
        !isBatteryKnown(at) -> null
        (percent ?: 100) <= NEARLY_FLAT || batteryAlarm == true -> Instant.MIN
        else -> batteryEnd
    }

    private fun pumpOff(at: Instant, world: NightWorld, moves: MutableList<NightMove>) {
        val since = awaySince(at, world.isConnected)
        val isOn = world.settings.warnsWhenOff
        val flat = flatFrom(at)
        if (isOn && since != null && flat == null && isBatteryKnown(at) && endsFor != percentAt && !isWorkingOut()) workOut(at, moves)
        if (!isOn || since == null || flat == null || flat > at || Duration.between(since, at) > LONGEST_LOSS) {
            if (off.state == Alarm.RINGS) stopRinging(moves)
            if (off.state == Alarm.BY_DAY) moves += NightMove.Unsay
            off.clear()
            return
        }
        fun words() = NightWords(
            "The pump may be off",
            "Battery was $percent % at ${clock(percentAt ?: at)}. " + if (world.bluetoothOn) "Charge it now." else "Bluetooth is off.",
        )
        val isNight = world.settings.isNight(at, world.zone)
        if (isNightOver(off, at, world)) {
            stopRinging(moves)
            off.clear()
            off.state = Alarm.BY_DAY
            // There is one such notification, and this says more.
            toldByDay = null
            moves += NightMove.Say(words())
            return
        }
        val rings = when (off.state) {
            null -> isNight && at >= since.plus(LOST_BEFORE_ALARM)
            Alarm.RINGS -> begins(off, at)
            Alarm.LATER -> isDue(off, at)
            Alarm.BY_DAY -> isNight
            Alarm.OVER -> false
        }
        // While the link is up the pump gets the chance to answer.
        if (!rings || world.isConnected && asks(at, moves)) return
        if (off.state == Alarm.BY_DAY) moves += NightMove.Unsay
        ring(off, at, moves, words())
    }

    // --- Insulin is stopped

    private fun insulinStopped(at: Instant, world: NightWorld, moves: MutableList<NightMove>) {
        val since = stoppedSince
        if (since == null || !world.settings.warnsWhenStopped) {
            if (stopped.state == Alarm.RINGS && off.state != Alarm.RINGS) stopRinging(moves)
            if (toldByDay != null) moves += NightMove.Unsay
            stopped.clear()
            toldByDay = null
            return
        }
        // The other alarm says more: without a battery there is no insulin.
        if (off.state != null || at < since.plus(STOPPED_BEFORE_ALARM)) return
        val isNight = world.settings.isNight(at, world.zone)
        val isNightOver = isNightOver(stopped, at, world)
        val isDone = when (stopped.state) {
            // By day it is said once. When the night begins and it still is so, that was not enough.
            null -> !isNight && toldByDay == true
            Alarm.RINGS -> !isNightOver && !begins(stopped, at)
            Alarm.LATER -> !isDue(stopped, at)
            Alarm.OVER, Alarm.BY_DAY -> true
        }
        if (isDone) return
        val isAway = lostAt != null
        val isOld = stoppedHeard?.let { Duration.between(it, at) > OF_NOW } != false
        val words = if (isAway || isOld) {
            if (!isAway && asks(at, moves)) return
            // Nobody knows. Only who has heard of it before hears of it again, and in other words.
            if (stopped.state == null) return
            NightWords("Insulin was stopped", "As last heard at ${clock(stoppedHeard ?: since)}. Look at the pump.")
        } else stoppedWords(since, at, world)
        if (isNightOver) {
            stopRinging(moves)
            stopped.clear()
        }
        if (isNight || stopped.state != null) {
            if (toldByDay != null) moves += NightMove.Unsay
            toldByDay = null
            ring(stopped, at, moves, words)
        } else {
            toldByDay = true
            moves += NightMove.Say(words)
        }
    }

    private fun stoppedWords(since: Instant, at: Instant, world: NightWorld): NightWords {
        // Without a reason of its own the pump only says that insulin is stopped.
        val reason = world.trouble?.title?.takeIf { !it.startsWith(INSULIN_IS_STOPPED) }
        return NightWords(
            "No insulin for ${minutesInWords(Duration.between(since, at).toMinutes())}",
            if (reason != null) "$reason, since ${clock(since)}. Look at the pump."
            else "Since ${clock(since)}. " + if (world.startsInApp) "Start it again in the app." else "Start it again on the pump.",
        )
    }

    // --- The bedtime check

    private fun hasBedtime() = saidBattery != null || saidInsulin != null

    private fun forgetBedtime() {
        saidPercent = null
        saidBattery = null
        saidUnits = null
        saidInsulin = null
    }

    /** It waits for a pump that is out of reach until midnight. A check that is itself after midnight waits two hours. */
    private fun waitsUntil(check: Instant, zone: ZoneId): Instant {
        val t = check.atZone(zone)
        return if (t.hour < 12) check.plus(Duration.ofHours(2)) else t.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
    }

    private fun bedtime(at: Instant, world: NightWorld, moves: MutableList<NightMove>) {
        val settings = world.settings
        val evening = lastTimeItWas(settings.bedtime, at, world.zone)
        val before = checked
        if (!settings.checksAtBedtime) {
            if (hasBedtime()) moves += NightMove.BedtimeOver
            look = null
            forgetBedtime()
            // Switched on again it begins with the next evening.
            checked = evening
            return
        }
        bedtimeSeenTo(world, moves)
        if (before == null || before > at) {
            // The first start with this. An evening that has begun without it goes on without it. Or the clock was ahead, and that evening is still to come.
            checked = evening
        } else if (evening > before) {
            if (hasBedtime()) moves += NightMove.BedtimeOver
            forgetBedtime()
            checked = evening
            looks = 0
            look = evening
        }
        val begun = checked ?: evening
        val due = look?.takeIf { at >= it } ?: return
        val isFirstLook = (looks ?: 0) == 0
        // The second look belongs to the evening too, and may be due when the phone was off.
        if (at >= maxOf(waitsUntil(begun, world.zone), if (isFirstLook) begun else due.plus(SECOND_LOOK))) {
            look = null
            return
        }

        // What the pump said while the phone was awake may be from an hour ago. Out of reach, what was heard lately has to do.
        fun isOf(heard: Instant?, within: Duration) = heard != null && Duration.between(heard, at) <= within
        val isOfNow = isOf(percentAt, OF_NOW) && isOf(unitsAt, OF_NOW)
        if (!isOfNow && lostAt == null && asks(at, moves)) return
        val level = percent.takeIf { isOf(percentAt, HEARD_LATELY) }
        val insulin = units.takeIf { isOf(unitsAt, HEARD_LATELY) }
        if (level == null && insulin == null) {
            if (!isFirstLook) look = null
            return
        }
        val working = workOutAt?.takeIf { it >= due }
        if (working == null) {
            workOut(at, moves)
            return
        }
        val isWorkedOut = workedOutAt?.let { it >= working } == true
        if (!isWorkedOut && at < working.plus(ESTIMATE_WITHIN)) return
        val batteryEnd = batteryEnd.takeIf { isWorkedOut }
        val insulinEnd = insulinEnd.takeIf { isWorkedOut }

        val morning = nextTimeItIs(settings.end, begun, world.zone)
        val needed = morning.plus(TO_SPARE)
        fun lasts(left: Int, end: Instant?) = left >= ALWAYS_TOO_LITTLE && if (end != null) end >= needed else left >= ENOUGH_WITHOUT_ESTIMATE
        fun words(left: String, end: Instant?) = when {
            end == null || end >= needed -> "$left left"
            Duration.between(at, end) < Duration.ofHours(1) -> "$left, lasts less than an hour"
            else -> "$left, lasts until ${aboutHour(end)}"
        }
        val isCharging = charging == true
        forgetBedtime()
        if (level != null && !isCharging && !lasts(level, batteryEnd)) {
            saidPercent = level
            saidBattery = words("$level %", batteryEnd)
        }
        if (insulin != null && !lasts(insulin, insulinEnd)) {
            saidUnits = insulin
            saidInsulin = words("$insulin u", insulinEnd)
        }
        looks = (looks ?: 0) + 1
        // Somebody may take it off the charger much too early.
        look = if (isFirstLook && (hasBedtime() || isCharging)) at.plus(SECOND_LOOK) else null
        moves += if (hasBedtime()) NightMove.Bedtime(bedtimeWords(), isNews = true, until = morning) else NightMove.BedtimeOver
    }

    /** On the charger, or with a new cartridge, there is nothing left to say about it. */
    private fun bedtimeSeenTo(world: NightWorld, moves: MutableList<NightMove>) {
        val battery = saidPercent?.let { charging == true || (percent ?: 0) >= it + HAS_RISEN } == true
        val insulin = saidUnits?.let { (units ?: 0) >= it + HAS_RISEN } == true
        if (!battery && !insulin) return
        if (battery) {
            saidPercent = null
            saidBattery = null
        }
        if (insulin) {
            saidUnits = null
            saidInsulin = null
        }
        val morning = nextTimeItIs(world.settings.end, checked ?: now(), world.zone)
        moves += if (hasBedtime()) NightMove.Bedtime(bedtimeWords(), isNews = false, until = morning) else NightMove.BedtimeOver
    }

    private fun bedtimeWords(): NightWords {
        val battery = saidBattery
        val insulin = saidInsulin
        return when {
            battery != null && insulin != null -> NightWords(CHARGE_AND_CHANGE, "$battery. $insulin.")
            battery != null -> NightWords("Charge the pump$BEFORE_YOU_SLEEP", battery)
            else -> NightWords("Change the cartridge$BEFORE_YOU_SLEEP", insulin.orEmpty())
        }
    }

    // --- What the phone sleeps through

    /** Only while the pump is saying something, so that the phone is never woken for it. */
    private fun keepLevelsNew(at: Instant, world: NightWorld, moves: MutableList<NightMove>) {
        val back = backSince ?: return
        val isSpeaking = contact.lastHeard?.let { Duration.between(it, at) <= Duration.ofSeconds(5) } == true
        fun isOld(heard: Instant?) = Duration.between(maxOf(heard ?: back, back), at) > LEVELS_GET_OLD
        if (!world.isConnected || lostAt != null || !isSpeaking || !isOld(percentAt) && !isOld(unitsAt)) return
        if (levelsAskedAt?.let { Duration.between(it, at) < ASK_EVERY } == true || moves.any { it is NightMove.Ask }) return
        levelsAskedAt = at
        moves += NightMove.Ask(isDecision = false)
    }

    // --- When to look again -----------------------------------------------------------------------------------------------------------

    /** By day the next check or the next night, whichever is first. At night [STILL_THERE], unless something is waited for. Nothing when all is switched off. */
    @Synchronized
    fun next(world: NightWorld): NightTimes {
        if (!world.isWatching) return NightTimes(null, null)
        val at = now()
        val settings = world.settings
        val zone = world.zone
        val onTheClock = mutableListOf<Instant?>()
        val fromNow = mutableListOf<Instant?>()
        fun isNight(moment: Instant) = settings.isNight(maxOf(moment, at), zone)
        fun atNight(moment: Instant) {
            if (isNight(moment)) fromNow += moment else onTheClock += nextTimeItIs(settings.start, maxOf(moment, at), zone)
        }
        // The pump was asked: when its minute is over, and when it is asked again.
        val answer = listOf(askedAt?.plus(ANSWER_WITHIN), askedAt?.plus(ASK_EVERY))
        if (settings.warnsWhenOff || settings.warnsWhenStopped) atNight(at.plus(STILL_THERE))

        for (slot in listOf(off, stopped)) if (slot.state == Alarm.RINGS) {
            fromNow += listOf(at.plus(STILL_RINGS), slot.at?.minus(QUIET_FOR), slot.at)
            onTheClock += nextTimeItIs(settings.end, at, zone)
            if (world.isConnected) fromNow += answer
        }
        if (settings.checksAtBedtime) {
            onTheClock += nextTimeItIs(settings.bedtime, at, zone)
            look?.let {
                fromNow += it
                if (at >= it) fromNow += listOf(answer.first(), workOutAt?.plus(ESTIMATE_WITHIN))
            }
        }
        if (settings.warnsWhenOff) {
            val since = awaySince(at, world.isConnected)
            val flat = flatFrom(at)
            when (off.state) {
                null -> if (since != null && flat != null) {
                    val due = maxOf(since.plus(LOST_BEFORE_ALARM), flat)
                    if (Duration.between(since, due) <= LONGEST_LOSS) {
                        atNight(due)
                        if (world.isConnected && at >= due && isNight(at)) fromNow += answer
                    }
                } else if (since == null && flat == Instant.MIN) {
                    // The link can seem to stand after the pump has switched itself off.
                    contact.lastHeard?.let { atNight(it.plus(LOST_BEFORE_ALARM)) }
                }
                Alarm.LATER -> fromNow += off.at
                Alarm.BY_DAY -> onTheClock += nextTimeItIs(settings.start, at, zone)
                Alarm.RINGS, Alarm.OVER -> {}
            }
            if (off.state == Alarm.LATER && isDue(off, at) && world.isConnected) fromNow += answer
        }
        val stoppedAt = stoppedSince
        if (settings.warnsWhenStopped && stoppedAt != null && off.state == null) {
            val due = stoppedAt.plus(STOPPED_BEFORE_ALARM)
            when (stopped.state) {
                null -> when {
                    at < due -> fromNow += due
                    toldByDay == true && !isNight(at) -> onTheClock += nextTimeItIs(settings.start, at, zone)
                    lostAt == null -> fromNow += answer
                }
                Alarm.LATER -> {
                    fromNow += stopped.at
                    if (isDue(stopped, at)) fromNow += answer
                }
                Alarm.RINGS, Alarm.OVER, Alarm.BY_DAY -> {}
            }
        }
        return NightTimes(onTheClock.filterNotNull().filter { it > at }.minOrNull(), fromNow.filterNotNull().filter { it > at }.minOrNull())
    }
}

/** "20 minutes", "1 hour", "1 h 30 min". */
internal fun minutesInWords(minutes: Long): String = when {
    minutes < 60 -> "$minutes minutes"
    minutes % 60 == 0L -> if (minutes == 60L) "1 hour" else "${minutes / 60} hours"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
