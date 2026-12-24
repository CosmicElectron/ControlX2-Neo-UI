package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.PretendPump
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.random.Random

/**
 * Random runs of a bolus from the wrist, over a phone that is slow, loses messages, turns them round, approves late or not
 * at all and gives boluses of its own. The watch app is killed in between as well. After every step the rules hold that must
 * always hold: only what was confirmed on the watch goes to the pump, and once; "not given" is never said of a bolus the pump
 * took; and one that runs with everything in reach is never hidden behind an end. A failure prints what led to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WatchBolusSimulationTest {
    private class World(val r: Random, val lossy: Boolean) {
        val time = TestCoroutineScheduler()
        val start: Instant = Instant.now()
        val now: Instant get() = start.plusMillis(time.currentTime)
        val pump = PretendPump { time.currentTime / 1000 }
        val scope = CoroutineScope(StandardTestDispatcher(time) + SupervisorJob())
        val log = mutableListOf<String>()
        val faults = mutableListOf<String>()
        fun note(s: String) { log += "%.1f %s".format(time.currentTime / 1000.0, s) }

        var phoneThere = true
        var pumpThere = true
        var threshold = if (r.nextInt(4) == 0) 100.0 else 0.0
        var auto = if (r.nextInt(3) == 0) 10 else 0

        // The phone
        var stored: InitiateBolusRequest? = null
        var storedAt = 0L
        var approved = false
        var heldUntil = 0L
        var secrets = 0
        val confirmed = mutableMapOf<Int, Long>() // what the user said yes to on the watch
        val calculated = mutableSetOf<Int>() // for 45 g, and not typed

        /** When the pump's numbers last came to something else, and what the calculator makes of them for 45 g. */
        var otherSince = 0L
        fun truth(): Double = pump.snapshot.let { 4.5 + maxOf(0.0, (it.correctionFactor - 110) / 36.0 - it.iob / 1000.0) }
        fun other() {
            otherSince = time.currentTime
            pump.snapshot = BolusCalcDataSnapshotResponse(
                false, r.nextInt(110, 260), if (r.nextInt(3) == 0) r.nextLong(0, 3000) else pump.snapshot.iob, 142, 110, 36, true, 10_000, 25_000, 0, false, false, true,
            )
            note("numbers: ${pump.snapshot.correctionFactor} ${pump.snapshot.iob}, so ${truth()}")
        }

        fun latency(): Long = if (!lossy) 40 else when (r.nextInt(20)) { in 0..14 -> 40L + r.nextInt(300); in 15..18 -> 1000L + r.nextInt(5000); else -> 5000L + r.nextInt(25_000) }
        fun lost() = lossy && r.nextInt(15) == 0

        /** How often the watch app has been started. What an earlier one still wants to send goes nowhere. */
        var life = 0
        var bridge = watch()
        fun watch(): WatchBolusBridge {
            val mine = ++life
            return WatchBolusBridge(scope, isConnected = { phoneThere && pumpThere }, now = { now }, send = { path, data ->
                if (mine == life && !lost()) scope.launch { delay(latency()); if (phoneThere) onPhone(path, data) }
            })
        }
        fun toWatch(path: String, data: ByteArray) {
            if (lost()) return
            scope.launch {
                delay(latency())
                if (!phoneThere) return@launch
                val before = bridge.session.flow.stage
                bridge.onMessage(path, data)
                check(before, "$path")
            }
        }
        fun tell(m: Message) = toWatch(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(m))
        fun tell(path: String, s: String = "from_phone") = toWatch(path, s.toByteArray())

        fun forget(id: Int?) { if (id == null || stored?.bolusID == id) { stored = null; approved = false } }

        fun approve() {
            val q = stored ?: return
            if (approved) return
            val valid = if (auto > 0) auto + 30 else 60
            if (time.currentTime - storedAt > valid * 1000L) { forget(null); return tell(MessagePaths.TO_CLIENT_BOLUS_REJECTED) }
            if (!pumpThere) { forget(null); return tell(MessagePaths.TO_CLIENT_BOLUS_REJECTED) }
            approved = true
            note("phone approves ${q.bolusID}")
            val id = q.bolusID
            scope.launch { delay(20_500); if (stored?.bolusID == id && approved && id !in went) { note("phone: the watch did not answer"); forget(id) } }
            toWatch(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, InitiateConfirmedBolusSerializer.toBytes("s$secrets", q))
        }
        val went = mutableSetOf<Int>()

        fun onPhone(path: String, data: ByteArray) {
            when (path) {
                MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR -> {
                    stored = PumpMessageSerializer.fromBytes(data) as InitiateBolusRequest
                    storedAt = time.currentTime; approved = false; val n = ++secrets
                    note("phone has request ${stored!!.bolusID} ${stored!!.totalVolume}")
                    tell(MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD, "$threshold"); tell(MessagePaths.TO_CLIENT_WEAR_AUTO_APPROVE_TIMEOUT, "$auto")
                    if (threshold > 0) approve() else if (auto > 0) scope.launch { delay(auto * 1000L); if (secrets == n) approve() }
                }
                MessagePaths.TO_SERVER_BOLUS_CANCEL -> forget(String(data).toIntOrNull())
                MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS -> {
                    val back = InitiateConfirmedBolusSerializer.fromBytes("s$secrets", data)
                    val q = back.right as InitiateBolusRequest
                    if (!back.left) return tell(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)
                    if (stored?.cargo?.contentEquals(q.cargo) != true) return
                    went += q.bolusID
                    if (!pumpThere) return tell(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED)
                    if (confirmed[q.bolusID] != q.totalVolume) faults += "sent ${q.bolusID} ${q.totalVolume}, said yes to ${confirmed[q.bolusID]}"
                    val less = maxOf(0.0, (q.bolusIOB - pump.snapshot.iob) / 1000.0)
                    val more = q.totalVolume / 1000.0 - truth()
                    if (!lossy && q.bolusID in calculated && time.currentTime - otherSince > 7000 && (more > 0.061 || more < -0.061 - less)) faults += "an old dose went out, ${q.totalVolume}, now ${truth()}"
                    note("PUMP TAKES ${q.bolusID}")
                    tell(pump.take(q))
                }
                else -> for (m in PumpMessageSerializer.fromBulkBytes(data)) {
                    if (m is InitiateBolusRequest) faults += "unsigned"
                    if (!pumpThere) tell(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED) else pump.answer(m)?.let(::tell)
                }
            }
        }

        /** What the watch says must be true at the moment it begins to say it. */
        fun check(before: BolusStage, why: String) {
            val s = bridge.session.flow.stage
            if (s === before) return
            note("watch: ${s.javaClass.simpleName} ${(s as? BolusStage.Finished)?.outcome ?: ""} (${why.substringAfterLast('/')})")
            val f = s as? BolusStage.Finished ?: return
            val last = pump.given.lastOrNull { it.bolusID == f.bolusId }
            when (val o = f.outcome) {
                is BolusOutcome.NotGiven -> if (last != null && pump.takesBolus) faults += "says ${o.reason}, but the pump took ${f.bolusId}"
                is BolusOutcome.Delivered -> if (last != null && Math.round(o.units * 1000) != last.totalVolume) faults += "says delivered ${o.units}, asked ${last.totalVolume}"
                else -> {}
            }
        }

        var unseen = 0

        /** The pump gives insulin, everything is in reach, and the wrist shows an end and offers no stop. */
        fun looksAway() {
            val f = bridge.session.flow.stage as? BolusStage.Finished ?: return
            val c = pump.answer(CurrentBolusStatusRequest()) as CurrentBolusStatusResponse
            if (phoneThere && pumpThere && c.bolusId == f.bolusId) { unseen++; if (unseen == 3) note("RUNS UNSEEN ${f.outcome}") } else unseen = 0
            if (unseen == 3) faults += "runs unseen after ${f.outcome.javaClass.simpleName}"
        }

        fun step() {
            looksAway()
            val before = bridge.session.flow.stage
            val flow = bridge.session.flow
            if (r.nextInt(20) == 0) other()
            when (r.nextInt(16)) {
                0, 1 -> if (before is BolusStage.Confirming && before.permission is BolusPermission.Granted) {
                    confirmed[(before.permission as BolusPermission.Granted).bolusId] = Math.round(before.order.units * 1000)
                    if (!before.order.isTyped) calculated += (before.permission as BolusPermission.Granted).bolusId
                    flow.confirm()
                }
                2, 3, 4 -> approve()
                5 -> if (r.nextInt(3) == 0) { forget(null); tell(MessagePaths.TO_CLIENT_BOLUS_REJECTED) }
                6 -> if (r.nextInt(2) == 0) { note("tap stop"); bridge.stop() }
                7 -> if (lossy && r.nextInt(3) == 0) phoneThere = !phoneThere
                8 -> if (lossy && r.nextInt(4) == 0) pumpThere = !pumpThere
                9 -> if (r.nextInt(6) == 0) { // the watch app is killed and started again
                    note("watch app killed"); bridge = watch()
                    bridge.onMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
                }
                10 -> flow.backToEditing()
                11, 12, 13 -> if (before == BolusStage.Editing) {
                    if (!bridge.session.isOpen) bridge.open()
                    bridge.setUnits(listOf("0.50", "2.00", "5.65", "", "", "").random(r))
                    bridge.setCarbs("45")
                    bridge.session.deliver(bridge.plan(GlucoseUnit.MMOL, BolusGate(phoneThere && pumpThere, true)))
                } else if (before is BolusStage.Finished && r.nextInt(3) == 0) { flow.done(); bridge.session.close() }
                15 -> if (r.nextInt(3) == 0) { // a bolus of the phone, or one Control-IQ gives by itself
                    val c = pump.answer(CurrentBolusStatusRequest()) as CurrentBolusStatusResponse
                    if (c.bolusId == 0) {
                        val id = pump.nextId++; val byPhone = r.nextBoolean()
                        note("another bolus $id byPhone=$byPhone")
                        if (byPhone) { forget(null); secrets++ }
                        pump.start(id, 3000, if (byPhone) 8 else 7)
                        tell(InitiateBolusResponse(0, id, 0)); tell(pump.answer(CurrentBolusStatusRequest())!!)
                    }
                }
                14 -> { phoneThere = true; pumpThere = true }
            }
            check(before, "user")
        }
    }

    private fun run(lossy: Boolean, seeds: Iterable<Int>) {
        val all = sortedMapOf<String, MutableList<Int>>()
        var took = 0
        for (seed in seeds) {
            val w = World(Random(seed), lossy)
            repeat(120) {
                val before = w.bridge.session.flow.stage
                w.time.advanceTimeBy(500L + w.r.nextInt(3000)); w.time.runCurrent()
                w.check(before, "time")
                w.step()
            }
            w.phoneThere = true; w.pumpThere = true
            repeat(300) { val b = w.bridge.session.flow.stage; w.time.advanceTimeBy(1000); w.time.runCurrent(); w.check(b, "time") }
            took += w.pump.given.size
            if (w.bridge.session.flow.stage.isUnderWay) w.faults += "still under way: ${w.bridge.session.flow.stage.javaClass.simpleName}"
            val twice = w.pump.given.groupBy { it.bolusID }.filter { it.value.size > 1 }
            if (twice.isNotEmpty()) w.faults += "given twice"
            for (f in w.faults.toSet()) all.getOrPut(f.replace(Regex("\\d+(\\.\\d+)?"), "#")) { mutableListOf() } += seed
            if (w.faults.isNotEmpty() && all.values.sumOf { it.size } <= 3) println("SEED $seed ${w.faults}\n  " + w.log.joinToString("\n  "))
        }
        assertTrue("$all", all.isEmpty())
        assertTrue("$took", took > seeds.count() / 2)
    }

    @Test
    fun overAnOrdinaryPhone() = run(lossy = false, (1..seeds(400)) + listOf(1477, 1954)) // these two have found a dose that was ten seconds old

    @Test
    fun overABadPhone() = run(lossy = true, 1..seeds(800))

    /** More of them find rarer things: BOLUS_SEEDS=5000 in the environment. */
    private fun seeds(usual: Int) = System.getenv("BOLUS_SEEDS")?.toInt() ?: usual
}
