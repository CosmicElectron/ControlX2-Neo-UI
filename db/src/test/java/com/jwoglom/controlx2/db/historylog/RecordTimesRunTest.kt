package com.jwoglom.controlx2.db.historylog

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.TreeSet
import kotlin.math.abs
import kotlin.random.Random

/**
 * Made-up days of a pump and a phone: the pump's clock is set now and then, the phone is out of reach for minutes or for
 * hours, the history is read newest first, and an upload may ask for the times at any moment of that. Whatever it gets has
 * to be right, and the same the next time.
 */
class RecordTimesRunTest {
    private val zone = ZoneOffset.ofHours(8)

    private class Written(val seqId: Long, val at: Long, val shown: Long, val change: ClockChange?)

    private inner class Run(seed: Int) {
        val random = Random(seed)
        val name = "run $seed"
        var now = Instant.parse("2026-01-10T00:00:00Z").epochSecond
        var ahead = 8 * 3600L
        val pump = mutableListOf<Written>()
        val here = TreeSet<Long>()
        var readTo = -1L
        val spans = mutableListOf<PumpClockSpan>()
        val given = mutableMapOf<Long, Long>()

        fun write(change: Long? = null) {
            val seqId = pump.size.toLong()
            pump += Written(seqId, now, now + ahead - Dates.JANUARY_1_2008_UNIX_EPOCH, change?.let { ClockChange(seqId, it) })
        }

        fun setClock() {
            val by = listOf(60, 180, -60, -180, -120, 10, -10, 660, -660).random(random) * 60L
            ahead += by
            write(by)
        }

        fun answer() {
            val at = Instant.ofEpochSecond(now)
            val last = spans.lastOrNull()
            val span = clockSpan(last, 1, at.plusSeconds(ahead), at, zone, here.lastOrNull() ?: -1)
            if (last?.firstAt == span.firstAt) spans[spans.lastIndex] = span else spans += span
        }

        /** One request. @return whether anything is still missing */
        fun read(): Boolean {
            val from = pump.indices.lastOrNull { it.toLong() !in here } ?: return false.also { readTo = pump.lastIndex.toLong() }
            val count = if (random.nextInt(5) == 0) random.nextInt(1, 32) else 32
            var seqId = from.toLong()
            repeat(count) { if (seqId >= 0 && seqId !in here) here += seqId-- }
            return true
        }

        fun upload() = runBlocking {
            val ids = here.toList()
            val holes = (listOf(-1L) + ids).zipWithNext().filter { (a, b) -> b > a + 1 && b - 1 > readTo }.map { (a, b) -> HistoryLogHole(a, b) }
            val times = RecordTimes(spans.toList(), ids.mapNotNull { pump[it.toInt()].change }, holes, Instant.ofEpochSecond(now)) { from ->
                ids.filter { it >= from }.map { SeqAndTime(it, pump[it.toInt()].shown) }
            }
            for (id in ids) {
                val record = pump[id.toInt()]
                val time = times.of(id, record.shown)?.epochSecond ?: continue
                if (abs(time - record.at) > 120)
                    throw AssertionError("$name: record $id is ${(time - record.at) / 60} minutes off, spans $spans, changes ${pump.mapNotNull { it.change }}, holes $holes, now ${(now - record.at) / 60} minutes later")
                assertEquals("$name: record $id has another time than before", given.getOrPut(id) { time }, time)
            }
        }

        fun go() {
            repeat(300) { write(); now += 300 }
            var away = 0
            repeat(600) {
                now += 300
                repeat(random.nextInt(3)) { write(); now++ }
                if (random.nextInt(60) == 0) setClock()
                if (away > 0) away-- else if (random.nextInt(40) == 0) away = random.nextInt(1, 200)
                if (away == 0) {
                    val answerAfter = random.nextInt(4)
                    for (i in 0..random.nextInt(4, 60)) {
                        if (i == answerAfter) answer()
                        val more = read()
                        now++
                        if (random.nextInt(4) == 0) upload()
                        if (!more && i > answerAfter) break
                    }
                }
                if (random.nextInt(10) == 0) upload()
            }
            while (read()) Unit
            answer()
            upload()
            assertEquals("$name: all have a time in the end", pump.size, given.size)
        }
    }

    @Test
    fun `every time is right and stays, at whatever moment it is asked for`() = repeat(300) { Run(it).go() }
}
