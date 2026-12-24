package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionReleaseResponse
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.util.TreeMap
import kotlin.random.Random

/**
 * Random orders through the real BolusSession and BolusFlow, against a made-up pump, service and user, who stop, go back, kill
 * the app and lose the link at any moment. After every step the rules hold that must always hold: one yes sends once, nothing
 * goes out after a no, the words are what the pump did, and a running bolus is followed. A failure prints what led to it.
 *
 * With more [SEEDS] it finds rarer things: BOLUS_SEEDS=5000 in the environment. 1500 take about 20 seconds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BolusSimulationTest {
    private class Rec(val id: Int, val asked: Long, val given: Long, val status: BolusStatus)
    private class Active(val id: Int, val asked: Long, val source: Int, val takenAt: Long, val listedAt: Long, val startsAt: Long, val msPerUnit: Long) {
        fun given(t: Long) = if (t < startsAt) 0 else minOf(asked, (t - startsAt) * 1000 / msPerUnit)
        val endsAt get() = startsAt + asked * msPerUnit / 1000
    }

    private class Out(val what: String, val wanted: () -> Boolean, val answer: () -> Message?)

    private inner class World(val ts: TestScope, val seed: Int, val hard: Boolean) {
        val r = Random(seed)
        val trace = mutableListOf<String>()
        val broken = mutableListOf<String>()
        val t get() = ts.currentTime
        fun say(s: String) { trace += "%.2f %s".format(t / 1000.0, s) }
        fun bad(s: String) { say("!!! $s"); broken += s }
        val start: Instant = Instant.parse("2026-12-22T04:00:00Z")
        val now get() = start.plusMillis(t)

        // --- the pump
        var nextId = if (r.nextInt(6) == 0) 65534 else 77
        var permission: Int? = null
        var active: Active? = null
        var record: Rec? = Rec(nextId - 1, 1000, 1000, BolusStatus.COMPLETE)
        val records = mutableListOf<Rec>()
        var pendingRecord: Pair<Long, Rec>? = null
        var iob = 0L
        var cgm = 126
        var hasSensor = true
        /** Grams for a unit, in thousandths. It changes with the segment of the profile. */
        var ratio = 10_000L
        /** The last of these that reached the app. */
        var told: BolusCalcDataSnapshotResponse? = null
        /** When the pump's numbers last came to something else, with what they were until then. */
        var otherSince = 0L
        fun other() { otherSince = t }
        /** What the calculator says to the pump's true numbers. */
        fun truth(carbs: Int) = if (!hasSensor) carbs * 1000.0 / ratio else carbs * 1000.0 / ratio + (cgm - 110) / 36.0 - if (cgm >= 110) minOf(iob / 1000.0, (cgm - 110) / 36.0) else iob / 1000.0
        fun takeId() = nextId.also { nextId = if (nextId >= 65535) 1 else nextId + 1 }
        fun pumpTick() {
            active?.let { if (t >= it.endsAt) end(it, BolusStatus.COMPLETE) }
            pendingRecord?.let { if (t >= it.first) { record = it.second; pendingRecord = null } }
        }
        fun end(a: Active, status: BolusStatus) {
            val rec = Rec(a.id, a.asked, a.given(t), status)
            say("PUMP ends ${a.id} given ${rec.given} $status")
            records += rec; iob += rec.given; other(); active = null
            pendingRecord?.let { record = it.second }
            pendingRecord = t + r.nextLong(0, 3000) to rec
        }
        fun own(units: Long, source: Int) {
            if (active != null) return
            val id = takeId(); say("PUMP own bolus $id $units")
            active = Active(id, units, source, t, t, t + 500, r.nextLong(2000, 20000))
        }

        // --- the link: one after the other, late, lost when it goes down
        var connected = true
        var upSince = 0L
        var onButton = 0.0
        val queue = ArrayDeque<Out>()
        val coming = TreeMap<Long, MutableList<Message>>()
        var busyUntil = 0L
        var lastArrival = 0L
        var pausedUntil = 0L
        fun send(what: String, wanted: () -> Boolean = { true }, answer: () -> Message?) {
            if (!connected) return
            queue += Out(what, wanted, answer)
        }
        fun linkTick() {
            while (connected && queue.isNotEmpty() && t >= busyUntil && t >= pausedUntil) {
                val o = queue.removeFirst()
                if (!o.wanted()) { say("dropped ${o.what}"); continue }
                busyUntil = t + r.nextLong(20, 120)
                pumpTick()
                val m = o.answer()
                if (o.what[0] != '~') say("wrote ${o.what} -> ${m?.let { it.javaClass.simpleName }}")
                if (m != null && !(hard && r.nextInt(12) == 0)) {
                    lastArrival = maxOf(lastArrival + 1, t + r.nextLong(30, if (hard && r.nextInt(8) == 0) 6000 else 400))
                    coming.getOrPut(lastArrival) { mutableListOf() } += m
                    if (hard && r.nextInt(30) == 0) coming.getOrPut(lastArrival + 50) { mutableListOf() } += m
                }
            }
            while (coming.isNotEmpty() && coming.firstKey() <= t) {
                coming.pollFirstEntry()!!.value.forEach { deliver(it) }
            }
        }
        fun drop() { say("LINK down"); permission = null /* taken as given up with the link */; connected = false; queue.clear(); coming.clear() }
        fun back() { say("LINK up"); connected = true; upSince = t; busyUntil = t; lastArrival = t; session.onPumpMessage(TimeSinceResetResponse(1000, 1000)); if (session.flow.stage == BolusStage.Editing) port.askCurrent() }

        fun deliver(m: Message) {
            when (m) {
                is BolusPermissionResponse -> say("heard permission ${m.isPermissionGranted} ${m.bolusId}")
                is InitiateBolusResponse -> say("heard initiated ${m.wasBolusInitiated()} ${m.bolusId}")
                is CancelBolusResponse -> say("heard cancel ${m.wasCancelled()} ${m.bolusId}")
                else -> {}
            }
            val before = session.flow.stage as? BolusStage.Confirming
            if (m is BolusCalcDataSnapshotResponse) told = m
            session.onPumpMessage(m)
            if (before != null && session.flow.stage == BolusStage.Editing) session.flow.change?.let { reason(it, before, told!!, m) }
        }

        /** What is said about a question that closed by itself has to be so. */
        fun reason(c: DoseChange, s: BolusStage.Confirming, told: BolusCalcDataSnapshotResponse, m: Message) {
            closings++
            val old = s.order.snapshot
            if (c.was != s.order.units) bad("was ${c.was}, it was ${s.order.units}")
            if (s.order.isTyped) bad("a typed dose was taken away: ${c.why}")
            val isTrue = when (c.why) {
                DoseChange.Why.GLUCOSE -> told.correctionFactor != old.correctionFactor || told.isAutopopAllowed != old.isAutopopAllowed
                DoseChange.Why.PROFILE -> told.carbRatio != old.carbRatio
                DoseChange.Why.ON_BOARD -> told.iob != old.iob
                DoseChange.Why.OTHER_INSULIN -> told.iob > old.iob + 200 || m !is BolusCalcDataSnapshotResponse
                DoseChange.Why.RAN_OUT -> false // that is a matter of time and never of an answer
            }
            if (!isTrue) bad("not so: ${c.why}")
            if (told.carbRatio != old.carbRatio && told.correctionFactor == old.correctionFactor && told.isAutopopAllowed == old.isAutopopAllowed && c.why == DoseChange.Why.ON_BOARD && told.iob - old.iob in -40..40)
                bad("it was the profile")
        }
        var closings = 0

        // --- the service: one stored request
        var stored: InitiateBolusRequest? = null
        var storedAt = 0L
        var approved = false
        var approvedAt = 0L
        var threshold = if (r.nextInt(3) == 0) 100.0 else 0.0
        val written = mutableListOf<Pair<Int, Long>>()
        val yeses = mutableListOf<Int>()
        val noes = mutableMapOf<Int, Long>() // stopped, rejected
        val orderedAt = mutableMapOf<Int, Long>()
        val orderUnits = mutableMapOf<Int, Double>()

        val port = object : BolusPort {
            override fun isConnected() = connected
            override fun askPermission() = send("permission?") {
                if (active != null) BolusPermissionResponse(1, 0, 1)
                else { val id = takeId(); permission = id; BolusPermissionResponse(0, id, 0) }
            }
            override fun releasePermission(bolusId: Int) = send("release $bolusId") {
                if (permission == bolusId) permission = null
                BolusPermissionReleaseResponse()
            }
            override fun request(order: BolusOrder, bolusId: Int) {
                val q = order.toRequests(bolusId).bolus
                // One yes, for what stood on the button. And that is still what would be suggested, but for what the last seconds have brought.
                if (order.units != onButton) bad("${order.units} sent, $onButton stood on the button")
                val typed = session.input.units.toDoubleOrNull()
                if (typed != null && order.units != typed) bad("typed $typed, sent ${order.units}")
                val truth = truth(session.input.carbs.toIntOrNull() ?: 0)
                // Insulin on board that has gone down since may leave the dose on the button too small.
                val less = maxOf(0.0, (order.snapshot.iob - iob) / 1000.0)
                val more = order.units - maxOf(0.0, truth)
                if (!hard && connected && typed == null && t - maxOf(otherSince, upSince) > 7000 && (more > 0.081 || more < -0.081 - less)) bad("old dose ${order.units}, now $truth")
                order.toRequests(bolusId).entries.filterIsInstance<RemoteBgEntryRequest>().forEach {
                    if (it.getIsAutopopBg() != (order.glucose is BolusGlucose.Sensor)) bad("the sensor's glucose goes out as typed")
                }
                say("REQUEST $bolusId ${order.units}")
                orderUnits[bolusId] = order.units
                stored = q; storedAt = t; approved = false
                if (order.units < threshold) after(r.nextLong(5, 200)) { approve(q) }
            }
            override fun cancel(bolusId: Int) = send("cancel $bolusId") {
                val a = active
                if (a != null && a.id == bolusId) { end(a, BolusStatus.STOPPED_WIRELESS); CancelBolusResponse(0, bolusId, 0) }
                else CancelBolusResponse(1, bolusId, 2)
            }
            override fun forgetRequest(bolusId: Int) { if (stored?.bolusID == bolusId) stored = null }
            override fun askCurrent() = send("~current") {
                val a = active
                if (a == null || t < a.listedAt) CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0)
                else CurrentBolusStatusResponse(if (t < a.startsAt) 2 else 1, a.id, 100, a.asked, a.source, 0)
            }
            override fun askLast() = send("~last") {
                record?.let { LastBolusStatusResponse(1, it.id, 100, it.given, it.status.id(), 0, 0, 0, byteArrayOf(0, 0)) }
            }
            override fun needsApproval(units: Double) = units >= threshold
            override val approvalSeconds = 60
            override fun isRequestWaiting(): Boolean? = stored?.bolusID == session.flow.bolusId
        }
        val later = TreeMap<Long, MutableList<() -> Unit>>()
        fun after(ms: Long, what: () -> Unit) { later.getOrPut(t + ms) { mutableListOf() } += what }

        fun approve(q: InitiateBolusRequest) {
            if (stored !== q || approved) return
            val id = q.bolusID
            if (t - storedAt > 60_000) { stored = null; session.flow.takeIf { it.bolusId == id }?.rejected(); return }
            if (!connected) { say("yes, out of reach"); stored = null; session.flow.takeIf { it.bolusId == id }?.rejected(NotGivenReason.OUT_OF_REACH); return }
            say("APPROVED $id"); approved = true; approvedAt = t; yeses += id
            if (session.flow.bolusId == id) session.flow.approved() else session.flow.follow(q.totalVolume / 1000.0, id)
            after(r.nextLong(1, 60)) {
                if (stored !== q) return@after
                send("INITIATE $id", wanted = { stored === q }) {
                    written += id to t
                    if (written.count { it.first == id } > yeses.count { it == id }) bad("written twice $id")
                    noes[id]?.let { bad("written after the no/stop $id") }
                    if (t - storedAt > 85_000) bad("written ${t - storedAt} ms after the request")
                    if (Math.round(orderUnits[id]!! * 1000) != q.totalVolume) bad("other dose")
                    if (active != null || permission != id) { permission = null; InitiateBolusResponse(1, id, 0) }
                    else {
                        permission = null
                        active = Active(id, q.totalVolume, 8, t, t + r.nextLong(0, 1200), t + r.nextLong(500, 4000), r.nextLong(1000, 30000))
                        InitiateBolusResponse(0, id, 0)
                    }
                }
            }
        }

        var scope = CoroutineScope(ts.coroutineContext + Job())
        lateinit var session: BolusSession
        var closed = false
        fun boot() {
            scope = CoroutineScope(ts.coroutineContext + Job())
            session = BolusSession(scope, port, { now }) { _ ->
                send("~snapshot") { BolusCalcDataSnapshotResponse(false, if (hasSensor) cgm else 0, iob, 180, 110, 36, true, ratio, 10_000, 0, false, false, hasSensor) }
                send("~bg") { LastBGResponse(0, 0, 0) }
                send("~clock") { TimeSinceResetResponse(1000, 1000) }
            }
            session.flow.onStage = { say("stage ${it.toString().replace(Regex("order=BolusOrder.*?\\), (?=[a-z]+=)"), "").take(150)}"); check(it) }
        }
        val gate = BolusGate(connected = true, deliveryActions = true)

        fun check(s: BolusStage) {
            val f = s as? BolusStage.Finished ?: return
            val a = active?.takeIf { it.id == f.bolusId }
            val rec = records.lastOrNull { it.id == f.bolusId }
            when (val o = f.outcome) {
                is BolusOutcome.Delivered -> if (rec == null || Math.round(o.units * 1000) != rec.given || rec.given < rec.asked - 5) bad("Delivered said, pump ${rec?.given}")
                is BolusOutcome.StoppedEarly -> if (rec == null || Math.round(o.units * 1000) != rec.given) bad("StoppedEarly ${o.units}, pump ${rec?.given}")
                is BolusOutcome.NotGiven -> { notGiven += f.bolusId; if (a != null || (rec?.given ?: 0) > 0) bad("NotGiven ${o.reason} but active=$a given=${rec?.given}") }
                is BolusOutcome.Unknown -> unknowns++
            }
        }
        val notGiven = mutableListOf<Int>()
        var unknowns = 0

        fun user() {
            when (r.nextInt(100)) {
                in 0..24 -> session.flow.stage.let { s ->
                    if (!session.isOpen) session.open()
                    else if (s == BolusStage.Editing) {
                        if (session.input.isEmpty) session.type { it.copy(carbs = "${r.nextInt(5, 60)}", units = if (r.nextInt(4) == 0) "${r.nextInt(1, 6)}" else "") }
                        val p = session.plan(GlucoseUnit.MMOL, gate.copy(connected = connected))
                        if (p?.problem == null && p != null) { say("DELIVER ${p.units} iob ${iob}"); session.deliver(p) }
                    }
                }
                in 25..44 -> (session.flow.stage as? BolusStage.Confirming)?.let { say("confirm"); onButton = it.order.units; session.flow.confirm() }
                in 45..64 -> stored?.let { if (!approved && it.totalVolume / 1000.0 >= threshold) approve(it) }
                in 65..68 -> stored?.let { if (!approved) { say("REJECT"); noes[it.bolusID] = t; val id = it.bolusID; stored = null; session.flow.takeIf { f -> f.bolusId == id }?.rejected() } }
                in 69..75 -> session.flow.bolusId?.let { say("STOP"); noes[it] = t; session.flow.stop() }
                in 76..79 -> { say("back"); session.flow.backToEditing() }
                in 80..83 -> { say("close"); session.close() }
                in 84..86 -> { session.appLeft() }
                in 87..90 -> { session.appBack() }
                in 91..94 -> session.flow.done()
            }
        }
        fun surroundings() {
            when (r.nextInt(400)) {
                in 0..4 -> if (connected) drop() else back()
                in 5..20 -> if (!connected) back()
                in 21..23 -> own(r.nextLong(50, 4000), 7)
                in 24..26 -> if (hard) pausedUntil = t + 5000
                in 28..33 -> { cgm = (cgm + r.nextInt(-25, 26)).coerceIn(60, 300); say("GLUCOSE $cgm"); other() }
                in 34..60 -> iob = (iob + r.nextLong(-20, 16)).coerceAtLeast(0) // never the same twice
                61, 62 -> { ratio = listOf(8_000L, 10_000L, 12_500L).random(r); say("RATIO $ratio"); other() }
                63 -> { hasSensor = !hasSensor; say("SENSOR $hasSensor"); other() }
                27 -> { // the app is killed
                    val s = session.flow.stage
                    say("KILLED in $s".take(60)); scope.cancel(); drop(); later.clear(); boot()
                    if (s.isUnderWay && (s as? BolusStage.Sending)?.isWaitingForApproval != true) session.flow.follow(s.order()!!.units, (s as? BolusStage.Sending)?.bolusId ?: (s as? BolusStage.Running)?.bolusId ?: (s as BolusStage.Stopping).bolusId, resumed = true)
                    after(3000) { back() }
                }
            }
        }
        suspend fun step(ms: Long = 50) {
            ts.advanceTimeBy(ms); ts.runCurrent()
            pumpTick()
            while (later.isNotEmpty() && later.firstKey() <= t) later.pollFirstEntry()!!.value.forEach { it() }
            linkTick()
        }
        /** Seconds that the pump has been giving a bolus of the phone in reach while the app does not follow it. */
        var unfollowed = 0
    }

    private fun run(hard: Boolean, seeds: Iterable<Int>) {
        val kinds = TreeMap<String, MutableList<Int>>()
        val examples = mutableMapOf<String, String>()
        var unknown = 0; var delivered = 0; var closed = 0
        for (seed in seeds) runTest {
            val w = World(this, seed, hard)
            w.boot(); w.back()
            repeat(20 * 180) { i ->
                w.step()
                if (i % 8 == 0 && w.r.nextInt(3) == 0) w.user()
                if (i % 5 == 0) w.surroundings()
                val a = w.active
                if (a != null && a.source == 8 && w.connected && w.session.flow.bolusId != a.id && w.t >= a.startsAt) w.unfollowed++ else w.unfollowed = 0
                if (w.unfollowed == 20 * 20) w.bad("20 s running and not followed, stage ${w.session.flow.stage.javaClass.simpleName} ${(w.session.flow.stage as? BolusStage.Finished)?.outcome}")
            }
            // Everything calm: the flow has to come to an end the owner can leave
            if (!w.connected) w.back()
            repeat(20 * 200) { w.step(); if (w.active != null && it > 2000) w.active = null }
            val s = w.session.flow.stage
            if (s.isUnderWay) w.bad("still under way: $s".take(70))
            if (s is BolusStage.Editing || s is BolusStage.Finished) w.permission?.let { w.bad("permission kept after ${(s as? BolusStage.Finished)?.outcome?.toString()?.take(30)}") }
            w.notGiven.forEach { id -> if (w.records.any { it.id == id && it.given > 0 }) w.bad("NotGiven said, later given") }
            closed += w.closings
            unknown += w.unknowns; delivered += w.records.size
            w.scope.cancel()
            w.broken.distinct().forEach { b ->
                val k = b.replace(Regex("\\d+"), "#")
                kinds.getOrPut(k) { mutableListOf() } += seed
                val at = w.trace.indexOfFirst { it.contains("!!! $b") }
                val text = w.trace.subList(maxOf(0, at - 28), at + 1).joinToString("\n")
                if (k !in examples) examples[k] = "seed $seed\n$text"
            }
        }
        // When the pump's yes itself is lost, nobody here can know its number.
        if (hard) kinds.keys.removeAll { it.startsWith("permission kept") }
        val report = "${seeds.count()} seeds, hard=$hard boluses of the pump $delivered, unknown $unknown\n" + kinds.entries.joinToString("\n") { "${it.value.size}x ${it.key} ${it.value.take(5)}" } + "\n\n" + examples.entries.joinToString("\n\n") { "## ${it.key}\n${it.value}" }
        if (kinds.isNotEmpty()) fail(report.take(4000))
        println("${seeds.count()} seeds, hard=$hard: $delivered boluses, $unknown unknown, $closed questions closed by themselves")
        assertTrue("so few questions closed by themselves that this proves nothing: $closed", closed > seeds.count() / 10)
    }

    @Test fun anOrdinaryLink() = run(hard = false, seeds = 1..SEEDS)

    /** Each has found something once: a bolus that ran while the app had nothing but "Look at the pump", or none at all. */
    @Test fun whatHasFoundSomething() = run(hard = false, seeds = listOf(1318, 2005, 4626))
    @Test fun aBadLink() = run(hard = true, seeds = 1..SEEDS)

    private companion object {
        val SEEDS = System.getenv("BOLUS_SEEDS")?.toInt() ?: 200
    }
}
