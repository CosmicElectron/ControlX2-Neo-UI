package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.LinkState
import timber.log.Timber

/** What [PumpLinkLoop] needs of Bluetooth and of the pump library. */
interface LinkRadio {
    fun isOn(): Boolean
    fun isAllowed(): Boolean

    /** The pump has taken the saved code or keys before, so that using them again is no new pairing. */
    fun isPairingKnown(): Boolean

    /**
     * Has the library connect. It asks [PumpLinkLoop.mayConnect] a second later. A pump that is paired in Android is then waited for by Android itself,
     * without a limit. For any other the library searches.
     */
    fun connect()

    /** Listens closely for the pump that Android no longer waits for. */
    fun look()
    fun stopScan()

    /** Takes back that Android waits for the pump. True when it did wait, and then [PumpLinkLoop.lost] follows. */
    fun stopWaiting(): Boolean
    fun hangUp()
}

interface LinkClock {
    /** In milliseconds, also while the phone sleeps. */
    fun now(): Long

    /** There is only one of these: setting it does away with the one before. [wakes] the phone for it, or lets it be late while the phone sleeps. */
    fun set(ms: Long, wakes: Boolean = false, then: () -> Unit)
    fun cancel()

    /** Once, and nothing takes it back. */
    fun later(ms: Long, then: () -> Unit)

    /** The phone does not fall asleep before [maySleep], and for [ms] at most. Said again, it counts from then. */
    fun stayAwake(ms: Long)
    fun maySleep()
}

/**
 * Brings the link to the pump back. It is the only one who decides that something is tried again.
 *
 * The library has timers of its own that nobody can take back: it connects 5 s after a connection failed, 250 ms after one was lost if we say so, and 1 s
 * after Bluetooth came on. Before it connects to a paired pump it asks, and [mayConnect] says yes only while the loop is at a try. After a no the library
 * starts a search for every Tandem pump, and it does not ask at all when Android knows no pump. So the search is ended here whenever none is wanted.
 *
 * What a try is, and what it costs:
 * - For a pump paired in Android: Android's own waiting (autoConnect). It is done by the Bluetooth chip, has no limit, and needs neither a scan nor an awake
 *   phone. It can take minutes to notice a pump that is back. So the first [LOOK_MS] of a fresh try listen closely as well, and a pump that is heard is
 *   connected to directly. That costs about as much as the screen for these seconds, and happens once: when that does not work, waiting has to do.
 * - For any other pump: a search of [SEARCH_MS], with pauses that grow to [Setback.NOT_FOUND]'s limit, where it runs an eighth of the time.
 *
 * While it waits the phone may sleep. It is held awake for the moment in which a try begins, and from the first touch of the pump until the pump can be used.
 * The library and this app wait on timers there, which stand still while the phone sleeps: Android would not be told to wait for the pump, and a pump that
 * hears nothing hangs up after some seconds.
 *
 * All calls may come from any thread.
 */
class PumpLinkLoop(
    private val radio: LinkRadio,
    private val clock: LinkClock,
    private val tell: (LinkState) -> Unit,
) {
    /** Why the last try did not lead to a link that stands, and how far the pauses may grow. */
    private enum class Setback(val longestPauseMs: Long) {
        FAILED(2 * 60_000L),

        /** The pump was reached, but the link did not get as far as being used, or fell at once. Each time the saved keys are checked by the pump. */
        UNSTEADY(10 * 60_000L),
        NOT_FOUND(15 * 60_000L),
    }

    private enum class Phase {
        /** For the reason in [state]. */
        HALTED,

        /** Bluetooth is off or not allowed. */
        BLOCKED,

        /** The next try is set. */
        PAUSE,

        /** The library was told to connect. */
        TRYING,

        /** The pump was heard while Android waited for it. The waiting is taken back, to connect directly. */
        SWITCHING,

        /** ... and now it is listened for once more, because only a pump just heard can be connected to directly. */
        LOOKING,
        CONNECTING,

        /** Connected, but not ready: the keys are being checked, or the user has to answer something. */
        LINKED,
        READY,
    }

    private var phase = Phase.HALTED
    private var setbacks = 0
    private var mayGoDirect = false

    /** Android waits for the pump. */
    private var isAwaited = false
    private var isListening = false
    private var triedAt = Long.MIN_VALUE / 2
    private var readyAt = 0L
    private var told: LinkState? = null

    var state: LinkState = LinkState.STOPPED
        private set

    // --- What is wanted ---

    /** From the beginning, for a service that starts or a code that was just typed. */
    @Synchronized
    fun start() {
        if (phase == Phase.LINKED || phase == Phase.READY) return
        fresh()
        attempt()
    }

    /** The app is in front of the user. When the link should be there and is not, it is tried at once. */
    @Synchronized
    fun wake() {
        when (phase) {
            Phase.PAUSE -> {
                fresh()
                val since = clock.now() - triedAt
                if (since >= FIRST_PAUSE_MS) attempt() else clock.set(FIRST_PAUSE_MS - since) { next(Phase.PAUSE) { attempt() } }
            }
            // Android waits already, and goes on with it. What this adds is the closer look. Not more often than Android allows an app to scan.
            Phase.TRYING -> if (isAwaited && !isListening && clock.now() - triedAt >= LOOK_MS) {
                fresh()
                attempt()
            }
            Phase.BLOCKED -> {
                fresh()
                attempt()
            }
            Phase.HALTED -> if (state == LinkState.WAITS_FOR_USER && radio.isPairingKnown()) {
                fresh()
                attempt()
            }
            else -> {}
        }
    }

    @Synchronized
    fun bluetooth(isOn: Boolean) {
        if (!isOn) {
            if (phase != Phase.HALTED) block(LinkState.BLUETOOTH_OFF)
            return
        }
        // The library starts by itself now, whether that is wanted or not.
        sweep()
        val isWanted = phase == Phase.BLOCKED || phase == Phase.PAUSE || phase == Phase.HALTED && state == LinkState.WAITS_FOR_USER && radio.isPairingKnown()
        if (!isWanted) return
        fresh()
        begin()
        // Its start is the try, and a second one beside it is not needed.
        clock.set(LIBRARY_START_MS) { next(Phase.TRYING) { if (isAwaited) listenFor(LOOK_MS) { lookIsOver() } else attempt() } }
    }

    @Synchronized
    fun stop() = halt(state.takeIf { it == LinkState.CODE_REFUSED || it == LinkState.CODE_MISSING } ?: LinkState.STOPPED)

    // --- What happens ---

    /**
     * The library asks whether to connect to the pump.
     *
     * @param isHeard the pump was heard just now. Otherwise the library only knows that it is paired in Android, wherever it may be.
     */
    @Synchronized
    fun mayConnect(isHeard: Boolean): Boolean {
        if (isHeard && phase in atATry) clock.stayAwake(AWAKE_MS)
        when (phase) {
            Phase.TRYING -> {
                if (!isHeard) {
                    isAwaited = true
                    return true
                }
                if (isAwaited && mayGoDirect) {
                    mayGoDirect = false
                    if (radio.stopWaiting()) {
                        Timber.i("link: the pump is near, connecting to it directly")
                        isAwaited = false
                        phase = Phase.SWITCHING
                        // If that leads to nothing, Android waits again.
                        clock.set(DIRECT_MS, wakes = true) { next(Phase.SWITCHING, Phase.LOOKING) { attempt() } }
                        return false
                    }
                }
                isListening = false // the library ends its scan
                if (!isAwaited) goDirect()
                return true
            }
            Phase.LOOKING -> if (isHeard) {
                goDirect()
                return true
            }
            Phase.CONNECTING -> return true
            else -> {}
        }
        searchBegins()
        return false
    }

    /** After a no the library searches for every pump. Unless the loop is just listening for one, that ends at once. */
    fun searchBegins() = clock.later(0) { quiet() }

    /** Android has a link to the pump, whoever asked for it. The library says so only when it has looked the pump over. */
    @Synchronized
    fun reached() {
        if (phase in atATry) clock.stayAwake(AWAKE_MS)
    }

    /** Connected. What follows can still go wrong. False when nobody wants this link any more. */
    @Synchronized
    fun linked(): Boolean {
        if (phase == Phase.HALTED) return false
        if (phase == Phase.LINKED || phase == Phase.READY) return true
        phase = Phase.LINKED
        clock.stayAwake(AWAKE_MS)
        isListening = false
        isAwaited = false
        clock.set(STUCK_MS) {
            next(Phase.LINKED) {
                Timber.w("link: connected, but nothing came of it")
                radio.hangUp()
                // The library says that it is lost. If not:
                clock.set(FIRST_PAUSE_MS) { next(Phase.LINKED) { setback(Setback.UNSTEADY) } }
            }
        }
        return true
    }

    /** The user is asked for something, which takes as long as it takes. */
    @Synchronized
    fun waitsForAnswer() {
        if (phase != Phase.LINKED) return
        clock.cancel()
        clock.maySleep()
    }

    /** The pump has taken the keys, and can be used. */
    @Synchronized
    fun ready() {
        phase = Phase.READY
        isListening = false
        isAwaited = false
        readyAt = clock.now()
        clock.cancel()
        clock.stayAwake(FIRST_QUESTIONS_MS)
        say(LinkState.CONNECTED)
    }

    /** The library's word that a connection failed. It connects by itself in 5 s, whether that is wanted or not. */
    @Synchronized
    fun failed() {
        sweep()
        if (phase == Phase.TRYING || phase == Phase.LOOKING || phase == Phase.CONNECTING) setback(Setback.FAILED)
    }

    /** A connection has ended, or the waiting for one was taken back. True when the library shall connect again right now. */
    @Synchronized
    fun lost(): Boolean {
        when (phase) {
            Phase.HALTED, Phase.BLOCKED, Phase.PAUSE -> return false
            Phase.SWITCHING -> {
                phase = Phase.LOOKING
                isListening = true
                radio.look()
                return false
            }
            Phase.READY -> if (radio.isOn() && clock.now() - readyAt >= STEADY_MS) {
                fresh()
                begin()
                listenFor(LOOK_MS) { lookIsOver() }
                return true
            } else setback(Setback.UNSTEADY)
            Phase.LINKED -> setback(Setback.UNSTEADY)
            Phase.TRYING, Phase.LOOKING, Phase.CONNECTING -> setback(Setback.FAILED)
        }
        return false
    }

    /** The library has stopped trying after a pump that did not answer, or a question of Android that was missed. False when it ends here too. */
    @Synchronized
    fun gaveUp(isPairedInAndroid: Boolean): Boolean {
        if (phase != Phase.LINKED && phase != Phase.READY) return phase != Phase.HALTED
        if (isPairedInAndroid && radio.isPairingKnown()) {
            setback(Setback.UNSTEADY)
            return true
        }
        halt(LinkState.WAITS_FOR_USER)
        return false
    }

    /** The pump said no, or there is no code to give to it. It is not asked again before the user has done something about it. */
    @Synchronized
    fun refused(isCodeMissing: Boolean = false) = halt(if (isCodeMissing) LinkState.CODE_MISSING else LinkState.CODE_REFUSED)

    /** Nothing can be tried before the user has done something in Android's settings. */
    @Synchronized
    fun waitForUser() = halt(LinkState.WAITS_FOR_USER)

    // --- How it goes on ---

    private fun fresh() {
        setbacks = 0
        mayGoDirect = true
    }

    private fun begin() {
        phase = Phase.TRYING
        isAwaited = false
        isListening = true
        triedAt = clock.now()
        clock.stayAwake(START_MS)
        say(LinkState.TRYING)
    }

    /** Has the library start anew. When Android waits for the pump already, that goes on, and only the closer look is new. */
    private fun attempt() {
        if (!radio.isAllowed()) return block(LinkState.NOT_ALLOWED)
        if (!radio.isOn()) return block(LinkState.BLUETOOTH_OFF)
        begin()
        listenFor(LOOK_MS) { lookIsOver() }
        Timber.i("link: try ${setbacks + 1}")
        try {
            radio.connect()
        } catch (e: SecurityException) {
            Timber.w(e, "link: not allowed")
            block(LinkState.NOT_ALLOWED)
        }
    }

    /** The end of listening wakes the phone. While it sleeps the chip listens on, at the cost of a lit screen, and a timer that waits for the phone could take hours. */
    private fun listenFor(ms: Long, then: () -> Unit) = clock.set(ms, wakes = true) { next(Phase.TRYING, action = then) }

    private fun lookIsOver() {
        if (isAwaited) {
            isListening = false
            radio.stopScan()
        } else listenFor(SEARCH_MS - LOOK_MS) { setback(Setback.NOT_FOUND) }
    }

    private fun goDirect() {
        phase = Phase.CONNECTING
        isListening = false
        // Android gives up after 30 s, and the library tries once more.
        clock.set(CONNECT_MS) { next(Phase.CONNECTING) { setback(Setback.FAILED) } }
    }

    private fun setback(why: Setback) {
        if (!radio.isOn()) return block(LinkState.BLUETOOTH_OFF)
        setbacks++
        mayGoDirect = false
        phase = Phase.PAUSE
        val pause = pauseAfter(setbacks, why.longestPauseMs)
        Timber.i("link: $why, setback $setbacks, next try in $pause ms")
        rest()
        say(LinkState.TRYING)
        clock.set(pause, wakes = true) { next(Phase.PAUSE) { attempt() } }
    }

    private fun block(why: LinkState) {
        phase = Phase.BLOCKED
        rest()
        clock.cancel()
        say(why)
    }

    private fun halt(why: LinkState) {
        phase = Phase.HALTED
        rest()
        clock.cancel()
        sweep()
        say(why)
    }

    private fun rest() {
        clock.maySleep()
        isAwaited = false
        if (isListening) radio.stopScan()
        isListening = false
    }

    private fun say(new: LinkState) {
        state = new
        if (told == new) return
        told = new
        tell(new)
    }

    /** By the time a timer runs, something else may have happened. */
    @Synchronized
    private fun next(vararg during: Phase, action: () -> Unit) {
        if (phase in during) action()
    }

    @Synchronized
    private fun quiet() {
        if (!isListening) radio.stopScan()
    }

    /** Ends the search that the library starts without asking, after its longest timer. */
    private fun sweep() = clock.later(LIBRARY_RETRY_MS) { quiet() }

    companion object {
        private val atATry = setOf(Phase.TRYING, Phase.SWITCHING, Phase.LOOKING, Phase.CONNECTING)

        /** The library starts a quarter of a second after a loss, and a whole one after it was told to. */
        internal const val START_MS = 3_000L

        /** From the first touch until the pump can be used takes three to six seconds. */
        internal const val AWAKE_MS = 20_000L

        /** ... and then the service asks it for its version and its time, with pauses of its own. */
        internal const val FIRST_QUESTIONS_MS = 5_000L

        /** A little longer than the library's own five seconds, so that its uninvited start never falls into a try of ours. */
        const val FIRST_PAUSE_MS = 6_000L
        const val LOOK_MS = 30_000L
        const val SEARCH_MS = 120_000L

        /** A link that stood this long worked. One that falls sooner has not brought the pauses back to their beginning. */
        const val STEADY_MS = 30_000L
        private const val DIRECT_MS = 20_000L
        private const val CONNECT_MS = 90_000L
        private const val STUCK_MS = 120_000L
        private const val LIBRARY_START_MS = 3_000L
        private const val LIBRARY_RETRY_MS = 5_500L

        internal fun pauseAfter(setbacks: Int, longest: Long): Long = minOf(FIRST_PAUSE_MS shl (setbacks - 1).coerceIn(0, 20), longest)
    }
}
