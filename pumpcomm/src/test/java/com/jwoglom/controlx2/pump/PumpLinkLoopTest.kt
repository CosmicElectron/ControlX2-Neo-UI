package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.LinkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A clock that only moves when it is told to, and the library with the timers it really has. */
class PumpLinkLoopTest {
    private class PretendClock : LinkClock {
        private class Due(val at: Long, val order: Int, val isTheOne: Boolean, val wakes: Boolean, val then: () -> Unit)

        private var time = 1_000_000L
        private var count = 0
        private val due = mutableListOf<Due>()
        val timers get() = due.count { it.isTheOne }
        val wakes get() = due.single { it.isTheOne }.wakes

        override fun now() = time
        override fun set(ms: Long, wakes: Boolean, then: () -> Unit) {
            cancel()
            due += Due(time + ms, count++, true, wakes, then)
        }
        override fun cancel() { due.removeAll { it.isTheOne } }
        override fun later(ms: Long, then: () -> Unit) { due += Due(time + ms, count++, false, false, then) }

        fun pass(ms: Long) {
            val end = time + ms
            while (true) {
                val next = due.filter { it.at <= end }.minWithOrNull(compareBy({ it.at }, { it.order })) ?: break
                due.remove(next)
                time = next.at
                next.then()
            }
            time = end
        }
    }

    /** As TandemBluetoothHandler 1.9.5 and blessed 2.4.0 behave, as far as the loop can tell. */
    private inner class PretendLibrary : LinkRadio {
        var on = true
        var allowed = true
        var pairingKnown = true
        var isBonded = true
        var isNear = false
        var failsAtOnce = false

        var starts = 0
        var connects = mutableListOf<Long>()
        var isWaiting = false
        var isScanning = false
        var scannedMs = 0L
        private var scanFrom = 0L

        override fun isOn() = on
        override fun isAllowed() = allowed
        override fun isPairingKnown() = pairingKnown
        override fun connect() {
            starts++
            clock.later(1000) { immediateConnect() }
        }
        override fun look() = scan()
        override fun stopScan() {
            if (isScanning) scannedMs += clock.now() - scanFrom
            isScanning = false
        }
        override fun stopWaiting(): Boolean {
            if (!isWaiting) return false
            clock.later(50) {
                isWaiting = false
                stopScan()
                if (loop.lost()) clock.later(250) { immediateConnect() }
            }
            return true
        }
        override fun hangUp() { clock.later(50) { drops() } }

        private fun scan() {
            stopScan()
            if (!on) return
            isScanning = true
            scanFrom = clock.now()
            if (isNear) clock.later(300) { if (isScanning) heard() }
        }

        fun heard() {
            if (!loop.mayConnect(isHeard = true)) return
            stopScan()
            if (isWaiting) return // blessed: already connecting
            reach()
        }

        /** Every try to reach the pump, however it came about. */
        private fun reach() {
            connects += clock.now()
            if (failsAtOnce) clock.later(100) { fails() }
        }

        private fun immediateConnect() {
            if (!on) return
            if (isBonded && loop.mayConnect(isHeard = false)) {
                if (!isWaiting) {
                    isWaiting = true
                    reach()
                }
            }
            scan() // for the one pump, or after a no for all of them
        }

        fun fails() {
            isWaiting = false
            clock.later(5000) { immediateConnect() }
            loop.failed()
        }

        fun connected() {
            isWaiting = false
            stopScan()
            assertTrue(loop.linked())
        }

        fun drops() {
            isWaiting = false
            stopScan()
            if (loop.lost()) clock.later(250) { immediateConnect() }
        }

        fun switchesBluetooth(isOn: Boolean) {
            on = isOn
            loop.bluetooth(isOn)
            if (isOn) connect().also { starts-- } else drops()
        }
    }

    private val clock = PretendClock()
    private val library = PretendLibrary()
    private val told = mutableListOf<LinkState>()
    private val loop = PumpLinkLoop(library, clock) { told += it }

    private fun ready() {
        library.connected()
        loop.ready()
    }

    // --- The pump is away ---

    @Test
    fun `Android waits for a pump that is away for hours, and nothing else goes on`() {
        loop.start()
        clock.pass(8 * 3600_000L)
        assertTrue("Android waits", library.isWaiting)
        assertEquals("tried once", 1, library.connects.size)
        assertFalse(library.isScanning)
        assertTrue("listened for ${library.scannedMs} ms", library.scannedMs <= PumpLinkLoop.LOOK_MS)
        assertEquals("no timer runs", 0, clock.timers)
        assertEquals("and the pages may say so", LinkState.TRYING, loop.state)

        ready()
        assertEquals(LinkState.CONNECTED, loop.state)
        assertEquals(0, clock.timers)
    }

    /** The chip goes on listening while the phone sleeps, and a timer of the phone stands still. */
    @Test
    fun `a sleeping phone is woken to end the listening`() {
        fun check(what: String) = assertTrue(what, library.isScanning && clock.wakes)
        loop.start()
        clock.pass(2000)
        check("beside Android's waiting")
        ready()
        clock.pass(60_000)
        library.drops()
        clock.pass(1000)
        check("after a loss")
        library.switchesBluetooth(false)
        library.switchesBluetooth(true)
        clock.pass(4000)
        check("after Bluetooth came on")
        loop.stop()
        library.isBonded = false
        loop.start()
        clock.pass(2000)
        check("the search for a pump that Android does not know")
        clock.pass(60_000)
        check("and the rest of it")
    }

    @Test
    fun `a pump that is heard while Android waits is connected to directly`() {
        library.isNear = true
        loop.start()
        clock.pass(3_000)
        assertFalse("Android no longer waits", library.isWaiting)
        assertEquals("the waiting, and then the connection", 2, library.connects.size)
        ready()
        assertFalse(library.isScanning)
    }

    @Test
    fun `when that does not work, Android waits again, and it is not done a second time`() {
        library.isNear = true
        loop.start()
        clock.pass(3_000)
        library.fails()
        clock.pass(60_000)
        assertTrue(library.isWaiting)
        assertEquals(3, library.connects.size)
        assertFalse(library.isScanning)
    }

    @Test
    fun `a pump that falls silent before it is connected to directly is waited for`() {
        library.isNear = true
        loop.start()
        clock.pass(1_310)
        library.isNear = false
        clock.pass(60_000)
        assertTrue(library.isWaiting)
    }

    @Test
    fun `a pump that Android does not know is searched for in short stretches`() {
        library.isBonded = false
        loop.start()
        clock.pass(12 * 3600_000L)
        val share = library.scannedMs / (12 * 3600_000.0)
        assertTrue("listened $share of the time", share in 0.05..0.15)
        assertEquals(LinkState.TRYING, loop.state)
    }

    // --- It fails ---

    @Test
    fun `a failure is followed by a new try`() {
        loop.start()
        clock.pass(1_000)
        library.fails()
        clock.pass(5_500)
        assertEquals("not at once, and not when the library wants it", 1, library.connects.size)
        clock.pass(3_000)
        assertEquals(2, library.connects.size)
        assertTrue(library.isWaiting)
    }

    @Test
    fun `ten failures make ten new tries, further and further apart`() {
        library.failsAtOnce = true
        loop.start()
        clock.pass(1_000)
        while (library.connects.size < 11) clock.pass(1_000)
        val pauses = library.connects.zipWithNext { a, b -> (b - a) / 1000 }
        assertEquals(listOf(7L, 13L, 25L, 49L, 97L, 121L, 121L, 121L, 121L, 121L), pauses)
    }

    /** A day of nothing but failures. The library alone would make some 17000 tries. */
    @Test
    fun `however long it fails, only one timer runs and nothing is left listening`() {
        library.failsAtOnce = true
        loop.start()
        repeat(24 * 60) {
            clock.pass(60_000)
            assertEquals(1, clock.timers)
        }
        assertTrue("${library.connects.size} tries", library.connects.size in 700..730)
        assertTrue("listened for ${library.scannedMs} ms", library.scannedMs < 15 * 60_000)
    }

    @Test
    fun `the search the library starts by itself after a failure is ended, also when it does not ask`() {
        library.isBonded = false
        loop.start()
        clock.pass(1_000)
        // Heard, connected to, failed. Three times, so that the pause is longer than the library's own five seconds.
        repeat(3) {
            val before = library.connects.size
            while (library.connects.size == before) {
                clock.pass(100)
                if (library.isScanning) library.heard()
            }
            library.fails()
        }
        clock.pass(5_200)
        assertTrue("the library searches", library.isScanning)
        clock.pass(800)
        assertFalse("nobody waits for what it finds", library.isScanning)
    }

    // --- It works ---

    @Test
    fun `a success ends it, and the next loss is tried at once`() {
        library.failsAtOnce = true
        loop.start()
        clock.pass(10 * 60_000)
        library.failsAtOnce = false
        clock.pass(2 * 60_000)
        ready()
        val before = library.connects.size
        clock.pass(3600_000)
        assertEquals(before, library.connects.size)
        assertEquals(0, clock.timers)

        library.drops()
        clock.pass(300)
        assertEquals(before + 1, library.connects.size)
        assertEquals(LinkState.TRYING, loop.state)
    }

    @Test
    fun `a link that falls again and again is taken up more slowly each time`() {
        loop.start()
        clock.pass(1_000)
        repeat(12) {
            while (!library.isWaiting) clock.pass(1_000)
            ready()
            clock.pass(2_000)
            library.drops()
        }
        assertEquals("ten minutes at most", 600_000L, PumpLinkLoop.pauseAfter(12, 600_000))
        val pauses = library.connects.zipWithNext { a, b -> b - a }
        assertTrue("$pauses", pauses.first() < 10_000 && pauses.last() > 500_000)
    }

    @Test
    fun `a link on which nothing happens is given up`() {
        loop.start()
        clock.pass(1_000)
        library.connected()
        clock.pass(119_000)
        assertFalse(library.isWaiting)
        clock.pass(10_000)
        assertTrue("and tried again", library.isWaiting)
    }

    // --- The user, and Bluetooth ---

    @Test
    fun `opening the app cuts a long pause short, but not more often than every six seconds`() {
        library.failsAtOnce = true
        loop.start()
        clock.pass(20 * 60_000)
        while (clock.now() - library.connects.last() < 20_000) clock.pass(1_000)
        val before = library.connects.size
        loop.wake()
        clock.pass(1_100)
        assertEquals("at once", before + 1, library.connects.size)
        repeat(20) { loop.wake() }
        clock.pass(1_000)
        assertEquals(before + 1, library.connects.size)
        assertEquals(1, clock.timers)
        clock.pass(6_000)
        assertEquals("and the pauses are short again", before + 2, library.connects.size)
    }

    @Test
    fun `opening the app listens for a pump that Android has been waiting for`() {
        loop.start()
        clock.pass(3600_000)
        library.isNear = true
        loop.wake()
        clock.pass(3_000)
        assertFalse("connected to directly", library.isWaiting)
        assertEquals(2, library.connects.size)
    }

    @Test
    fun `opening the app changes nothing about a link that stands or is being made`() {
        loop.start()
        clock.pass(1_000)
        library.connected()
        loop.wake()
        loop.ready()
        loop.wake()
        clock.pass(60_000)
        assertEquals(1, library.starts)
        assertEquals(LinkState.CONNECTED, loop.state)
    }

    @Test
    fun `Bluetooth off is said, and on starts it once`() {
        loop.start()
        clock.pass(1_000)
        ready()
        clock.pass(60_000)
        library.switchesBluetooth(false)
        assertEquals(LinkState.BLUETOOTH_OFF, loop.state)
        clock.pass(3600_000)
        assertEquals("nothing is tried meanwhile", 1, library.connects.size)
        assertEquals(0, clock.timers)

        library.switchesBluetooth(true)
        assertEquals(LinkState.TRYING, loop.state)
        clock.pass(60_000)
        assertEquals(2, library.connects.size)
        assertTrue(library.isWaiting)
        assertEquals("the library had started already", 1, library.starts)
        assertFalse(library.isScanning)
    }

    @Test
    fun `Bluetooth on starts it also when the library does not`() {
        library.on = false
        loop.start()
        assertEquals(listOf(LinkState.BLUETOOTH_OFF), told)
        library.on = true
        loop.bluetooth(true)
        clock.pass(5_000)
        assertTrue(library.isWaiting)
    }

    @Test
    fun `without the permission nothing is tried until the app is opened with it`() {
        library.allowed = false
        loop.start()
        clock.pass(3600_000)
        assertEquals(LinkState.NOT_ALLOWED, loop.state)
        assertEquals(0, library.starts)
        library.allowed = true
        loop.wake()
        clock.pass(2_000)
        assertTrue(library.isWaiting)
    }

    // --- The end ---

    @Test
    fun `a stop ends it, whatever the library still has in mind`() {
        library.failsAtOnce = true
        loop.start()
        clock.pass(1_200)
        loop.stop()
        val before = library.connects.size
        clock.pass(3600_000)
        loop.wake()
        clock.pass(3600_000)
        assertEquals(before, library.connects.size)
        assertFalse(library.isScanning)
        assertEquals(0, clock.timers)
        assertEquals(LinkState.STOPPED, loop.state)
        assertFalse("a connection that still comes is not wanted", loop.linked())
    }

    @Test
    fun `a refused pairing is never repeated by itself`() {
        loop.start()
        clock.pass(1_000)
        library.connected()
        loop.refused()
        library.drops()
        val before = library.connects.size
        clock.pass(3600_000)
        loop.wake()
        library.switchesBluetooth(false)
        library.switchesBluetooth(true)
        clock.pass(24 * 3600_000L)
        loop.stop()
        assertEquals(before, library.connects.size)
        assertFalse(library.isScanning)
        assertEquals("the reason stays", LinkState.CODE_REFUSED, loop.state)

        loop.start()
        clock.pass(1_000)
        assertEquals("the user has typed another code", before + 1, library.connects.size)
    }

    /** A write that failed while the keys were checked is taken for a link that stands. When the pump then never answers, the library gives up. */
    @Test
    fun `a link that only seemed to stand is taken up again too`() {
        loop.start()
        clock.pass(1_000)
        ready()
        library.isWaiting = false
        assertTrue(loop.gaveUp(isPairedInAndroid = true))
        assertEquals(LinkState.TRYING, loop.state)
        clock.pass(10_000)
        assertTrue(library.isWaiting)
    }

    @Test
    fun `a pump that does not answer is tried again only when it has taken the keys before`() {
        loop.start()
        clock.pass(1_000)
        library.connected()
        library.isWaiting = false
        assertTrue(loop.gaveUp(isPairedInAndroid = true))
        clock.pass(10_000)
        assertTrue(library.isWaiting)

        library.connected()
        library.pairingKnown = false
        assertFalse(loop.gaveUp(isPairedInAndroid = true))
        assertEquals(LinkState.WAITS_FOR_USER, loop.state)
        val before = library.connects.size
        loop.wake()
        clock.pass(3600_000)
        assertEquals("a first pairing is the user's to repeat", before, library.connects.size)
    }
}
