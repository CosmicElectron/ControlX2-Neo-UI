package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.MutableLiveData
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import com.jwoglom.controlx2.shared.profiles.toProfiles
import com.jwoglom.controlx2.shared.profiles.awaitsSlots

/** A request without an answer is sent again after this long, and not earlier. */
internal const val ASK_AGAIN_MS = 4_000L

/** With nothing new from the pump for this long, the page says so. */
internal const val GIVE_UP_MS = 20_000L

/** While the page stays open it reads everything again after this long, because profiles can be changed on the pump. */
internal val READ_AGAIN_AFTER: Duration = Duration.ofMinutes(5)

private const val TICK_MS = 250L

/**
 * Reads every profile with all its segments from the pump, as IDPManager.nextMessages() asks for them: first the list,
 * then each profile's settings, then its segments.
 *
 * [profiles] keeps the last complete set while a new one is on its way, so the page never goes blank.
 */
@Stable
class ProfilesReader(
    private val scope: CoroutineScope,
    private val store: MutableLiveData<IDPManager>,
    private val send: (SendType, List<Message>) -> Unit,
    private val connected: () -> Boolean,
    private val clock: () -> Instant = Instant::now,
) {
    enum class Phase { IDLE, READING, NO_ANSWER }

    /** What was there before this page was opened. */
    private val leftOver = store.value

    var profiles by mutableStateOf(leftOver?.toProfiles())
        private set

    /** When the pump had sent all of [profiles]. Null when that was before this page was opened. */
    var readAt by mutableStateOf<Instant?>(null)
        private set

    var phase by mutableStateOf(Phase.IDLE)
        private set

    private var job: Job? = null

    /** Starts over and reads everything. */
    fun read(type: SendType) {
        if (!connected()) return
        store.value = null
        ask(type)
    }

    fun readUnlessReading() {
        if (phase != Phase.READING) read(SendType.STANDARD)
    }

    /** Once a minute: tries again what went unanswered, and reads anew what has become old. */
    fun tick() {
        val age = readAt?.let { Duration.between(it, clock()) }
        when {
            phase == Phase.NO_ANSWER -> resume()
            phase == Phase.IDLE && age != null && age >= READ_AGAIN_AFTER -> read(SendType.STANDARD)
        }
    }

    /** The page is out of sight. */
    fun stop() {
        job?.cancel()
        if (phase == Phase.READING) phase = Phase.IDLE
    }

    /** The store has a new value. */
    fun onStoreChanged() {
        val manager = store.value ?: return
        if (manager === leftOver) return
        val complete = manager.toProfiles()
        if (complete != null) {
            job?.cancel()
            profiles = complete
            readAt = clock()
            phase = Phase.IDLE
        } else if (!manager.awaitsSlots() && phase == Phase.IDLE) {
            // Another profile was made active, from the watch for one. The rest has to be read again.
            resume()
        }
    }

    /** Asks for what is still missing. */
    private fun resume() {
        if (connected()) ask(SendType.STANDARD)
    }

    private fun ask(first: SendType) {
        job?.cancel()
        phase = Phase.READING
        job = scope.launch {
            val askedAt = mutableMapOf<String, Long>()
            var now = 0L
            var lastNews = 0L
            var missing = emptySet<String>()
            var type = first
            while (true) {
                if (!connected()) {
                    phase = Phase.IDLE
                    return@launch
                }
                val next = (store.value ?: IDPManager()).nextMessages()
                val keys = next.map { it.key() }.toSet()
                if (keys != missing) {
                    missing = keys
                    lastNews = now
                }
                if (now - lastNews >= GIVE_UP_MS) {
                    phase = Phase.NO_ANSWER
                    return@launch
                }
                val due = next.filter { message -> askedAt[message.key()].let { it == null || now - it >= ASK_AGAIN_MS } }
                if (due.isNotEmpty()) {
                    due.forEach { askedAt[it.key()] = now }
                    send(type, due)
                    type = SendType.STANDARD
                }
                delay(TICK_MS)
                now += TICK_MS
            }
        }
    }

    /** What is asked for. Two request objects for the same thing are the same request. */
    private fun Message.key() = javaClass.simpleName + cargo.joinToString()
}
