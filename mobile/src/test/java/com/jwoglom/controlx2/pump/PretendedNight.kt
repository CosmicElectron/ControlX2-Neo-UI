package com.jwoglom.controlx2.pump

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.BasalStatusIcon
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.NonControlIQIOBResponse
import java.math.BigInteger
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A bed, a phone beside it, a pump and a clock. The phone sleeps: the rules are only looked at when the pump says something (every five minutes, as a t:slim X2
 * does with each reading), when the link changes, or when an alarm that they have asked for goes off. What is told is written down with its time.
 */
internal class PretendedNight(
    start: String = "21:00",
    date: LocalDate = LocalDate.of(2026, 11, 10),
    var zone: ZoneId = ZoneId.of("Europe/Berlin"),
    var settings: NightSettings = NightSettings(),
    /** Of an app that has seen an evening before, and this one too when it begins later. Null: it is there for the first time. */
    kept: Map<String, String>? = mapOf("checked" to "${lastTimeItWas(settings.bedtime, date.atTime(LocalTime.parse(start)).atZone(zone).toInstant(), zone).toEpochMilli()}"),
) {
    // --- The pump -----------------------------------------------------------------------------------------------------------------

    var percent: (Instant) -> Int = { 72 }
    var units: (Instant) -> Int = { 142 }
    /** Null: the pump does not say whether it charges, as an older one. */
    var charging: Boolean? = false
    var icon = BasalStatusIcon.BASAL
    var alarm: AlarmStatusResponse.AlarmResponseType? = null
    /** Bluetooth stands, and the pump says nothing. */
    var isDumb = false
    /** At its end the pump is off. */
    var offAt: Instant? = null
    var isInReach = true
    var ends: (Instant) -> NightEnds = { NightEnds() }

    // --- The phone ------------------------------------------------------------------------------------------------------------------

    var now: Instant = date.atTime(LocalTime.parse(start)).atZone(zone).toInstant()
        private set
    /** The clock on the wall is ahead of the real one by this. */
    private var clockIsAhead: Duration = Duration.ZERO
    private val wall get() = now.plus(clockIsAhead)
    private var memory: Map<String, String> = kept.orEmpty()
    private val store = object : NightMemory {
        override fun load() = memory
        override fun save(all: Map<String, String>) { memory = all.toMap() }
    }
    var warnsWhenDataStops = true
    var trouble: Trouble? = null
    var bluetoothOn = true
    private var isPhoneOn = true
    /** Android has ended the app and does not start it again. The alarm that it had asked for is still there. */
    private var isAppDead = false
    private var leftAlarm: Instant? = null
    private var wasConnected = true

    val told = mutableListOf<String>()
    /** What stands on the lock screen now. */
    var ringing: NightWords? = null
    /** From when to when the bell rang: "02:10-02:20". While it rings there is no end yet. */
    val rang = mutableListOf<String>()
    private var isBellOn = false
    var saysStopped: NightWords? = null
    var bedtime: NightWords? = null
    var dataStopped: Gap? = null
    var wakeUps = 0
        private set
    var questions = 0
        private set

    private lateinit var contact: PumpContact
    lateinit var rules: NightAlerts
        private set
    private lateinit var gaps: DataGaps
    private var speaksAt: Instant = now.plusSeconds(60)
    private val soon = mutableListOf<Pair<Instant, () -> Unit>>()

    init { begins() }

    fun written(moment: Instant): String = moment.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
    private fun write(what: String) { told += "${written(wall)} $what" }

    private fun begins() {
        contact = PumpContact(wall)
        rules = NightAlerts(store, contact, ::written, { "about ${written(it).take(2)}" }) { wall }
        gaps = DataGaps(::written, contact) { wall }
        wasConnected = isConnected
        look()
    }

    private val isPumpOn get() = offAt?.let { now < it } != false
    private val isConnected get() = isPhoneOn && isPumpOn && isInReach && bluetoothOn

    fun world() = NightWorld(true, isConnected, zone, settings, bluetoothOn, trouble)

    private fun hears(vararg messages: Message) = messages.forEach {
        if (!isConnected || isDumb || isAppDead) return
        rules.onMessage(it)
        gaps.onMessage(it)
        look()
    }

    fun pumpSays() = hears(
        percent(now).let { if (charging == null) CurrentBatteryV1Response(it, it) else CurrentBatteryV2Response(it, it, if (charging == true) 1 else 0, 0, 0, 0, 0) },
        InsulinStatusResponse(units(now), 0, 20),
        AlarmStatusResponse(alarm?.let { BigInteger.ZERO.setBit(it.id) } ?: BigInteger.ZERO),
        HomeScreenMirrorResponse(3, 255, 0, 0, 0, icon.id(), 0, false, true),
    )

    /** Something else than its levels: a new reading. */
    private fun pumpStirs() = hears(NonControlIQIOBResponse(0, 0, 0))

    /** As NightAlertKeeper does it: after every look the bell does what the rules say. It ends with the app too. */
    private fun bell() {
        val isOn = isPhoneOn && !isAppDead && ringing != null && rules.ringsUntil(world()) != null
        if (isOn && !isBellOn) rang += "${written(wall)}-"
        if (!isOn && isBellOn) rang[rang.lastIndex] += written(wall)
        isBellOn = isOn
    }

    fun look() {
        if (isAppDead) return
        for (move in rules.check(world())) when (move) {
            is NightMove.Ring -> { ringing = move.words; write("ALARM ${move.words.title}. ${move.words.text}") }
            NightMove.StopRinging -> { ringing = null; write("alarm over") }
            is NightMove.Say -> { saysStopped = move.words; write("${move.words.title}. ${move.words.text}") }
            NightMove.Unsay -> { saysStopped = null; write("notice over") }
            is NightMove.Bedtime -> { bedtime = move.words; if (move.isNews) write("${move.words.title}. ${move.words.text}") else write("(${move.words.title})") }
            NightMove.BedtimeOver -> { if (bedtime != null) write("bedtime over"); bedtime = null }
            is NightMove.Ask -> { questions++; soon += now.plusSeconds(2) to { pumpSays() } }
            NightMove.WorkOut -> soon += now.plusSeconds(3) to { rules.onWorkedOut(ends(now)); look() }
        }
        bell()
        for (round in 1..3) {
            val move = gaps.check(GapWorld(warnsWhenDataStops, isConnected, bluetoothOn, rules.hasToldOfThePump))
            when (move) {
                is GapMove.Show -> { dataStopped = move.gap; write("data: ${move.gap.title}") }
                is GapMove.Reword -> dataStopped = move.gap
                GapMove.Clear -> { dataStopped = null; write("data: over") }
                GapMove.Ask -> soon += now.plusSeconds(2) to { pumpSays() }
                GapMove.Keep -> {}
            }
            if (move != GapMove.Clear) break
        }
    }

    // --- Time -------------------------------------------------------------------------------------------------------------------------

    /** The next time it is [time] on the wall. */
    fun until(time: String): PretendedNight {
        val target = nextTimeItIs(LocalTime.parse(time), wall, zone).minus(clockIsAhead)
        while (true) {
            val next = rules.next(world())
            val alarms = if (isAppDead) listOfNotNull(leftAlarm) else if (isPhoneOn) listOfNotNull(next.onTheClock, next.fromNow, gaps.nextCheck()).map { it.minus(clockIsAhead) } else emptyList()
            val alarm = alarms.minOrNull()
            val off = offAt?.takeIf { it > now }
            val event = listOfNotNull(alarm, speaksAt, off, soon.minOfOrNull { it.first }).min()
            if (event > target) break
            check(event >= now) { "time does not go back: $event" }
            now = event
            if (isConnected != wasConnected) {
                wasConnected = isConnected
                look()
            }
            val due = soon.filter { it.first <= now }
            soon.removeAll(due)
            due.forEach { it.second() }
            if (now >= speaksAt) {
                speaksAt = now.plusSeconds(300)
                pumpStirs()
            }
            if (alarm != null && now >= alarm) {
                wakeUps++
                if (isAppDead) appStartsAgain() else look()
            }
        }
        now = target
        return this
    }

    /** Something happens at this moment, and the phone hears of it at once when it can. */
    fun does(what: PretendedNight.() -> Unit): PretendedNight {
        what()
        if (isConnected != wasConnected) {
            wasConnected = isConnected
            look()
            if (isConnected) pumpSays()
        } else pumpSays()
        return this
    }

    fun ok() { ringing = null; rules.putAway(); look() }
    fun later() { ringing = null; rules.later(); look() }
    fun leaveIt() { bedtime = null; rules.leaveIt(); look() }
    fun changes(to: NightSettings) { settings = to; look() }

    /** Android has ended the app and starts it again. */
    fun appStartsAgain() {
        isAppDead = false
        begins()
        if (isConnected) pumpSays()
    }

    fun appDies() {
        leftAlarm = rules.next(world()).run { listOfNotNull(onTheClock, fromNow).minOrNull() }?.minus(clockIsAhead)
        isAppDead = true
        bell()
    }

    /** The phone's clock is set while the app is not there. */
    fun setsClockUnseen(by: Duration) { clockIsAhead = clockIsAhead.plus(by) }

    fun otherNoticeAsks() = contact.asked(wall)

    fun phoneOff() { isPhoneOn = false; wasConnected = false; bell() }
    fun phoneOn() {
        isPhoneOn = true
        ringing = null
        saysStopped = null
        bedtime = null
        dataStopped = null
        begins()
    }

    /** Somebody sets the phone's clock. */
    fun setsClock(by: Duration) {
        clockIsAhead = clockIsAhead.plus(by)
        rules.clockWasSet(by)
        look()
    }

    fun wallTime(): LocalDateTime = wall.atZone(zone).toLocalDateTime()
    val alarms get() = told.filter { "ALARM" in it }
}
