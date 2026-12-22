package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.shared.presentation.LifecycleStateObserver
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** How long a refresh waits for the pump to answer everything before the sign of it stops. */
private const val REFRESH_TIMEOUT_MS = 12_000L

/** How often a page asks again for what is still missing, before it leaves that to the refresh of every minute. */
internal const val MISSING_TRIES = 6
private const val MISSING_EVERY_MS = 2500L

/**
 * Suspends until every one of [fields] has been written again, whether or not its value changed. The old values stay
 * in place meanwhile, so a refresh never blanks the screen, least of all when the pump is out of reach.
 */
internal suspend fun awaitRewritten(fields: List<LiveData<*>>, timeoutMs: Long = REFRESH_TIMEOUT_MS): Boolean =
    withTimeoutOrNull(timeoutMs) {
        coroutineScope {
            fields.map { field ->
                async {
                    @Suppress("UNCHECKED_CAST")
                    val live = field as LiveData<Any?>
                    var observer: Observer<Any?>? = null
                    try {
                        suspendCancellableCoroutine { done ->
                            // LiveData repeats its current value to a new observer; that one does not count.
                            var skip = live.isInitialized
                            observer = Observer<Any?> {
                                if (skip) skip = false else if (done.isActive) done.resume(Unit)
                            }.also { live.observeForever(it) }
                        }
                    } finally {
                        observer?.let { live.removeObserver(it) }
                    }
                }
            }.awaitAll()
        }
        true
    } ?: false

/**
 * Asks again every 2.5 seconds, from what the phone already has, while something is [missing]. Gives up after
 * [MISSING_TRIES]: a sensor that never sends an arrow must not keep pump and watch awake for ever.
 */
internal suspend fun askForMissing(missing: () -> Boolean, ask: () -> Unit) {
    var tries = 0
    var waited = 0L
    while (missing()) {
        if (waited >= MISSING_EVERY_MS) {
            if (tries >= MISSING_TRIES) return
            ask()
            tries++
            waited = 0
        }
        delay(250)
        waited += 250
    }
}

/** Whether a page is asking the pump right now, and how to ask it to. */
@Stable
class PumpRefresh internal constructor() {
    /** True while the page waits for the pump. Show it with something small, never with a cover over the figures. */
    var refreshing by mutableStateOf(true)
        internal set
    internal var pull: () -> Unit = {}

    /** Ask again for everything, past the cache. */
    fun refresh() = pull()
}

/**
 * Keeps a page's figures fresh. Asks when the page opens or comes back to the front, every [everySeconds], again for
 * what is still missing, after a reconnect, and when the user asks for it.
 *
 * @param fields the values this page shows. As long as one of them is null the page counts as loading.
 */
@Composable
fun rememberPumpRefresh(
    fields: List<LiveData<*>>,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    everySeconds: Int = 60,
    commands: () -> List<Message>,
): PumpRefresh {
    val ds = LocalDataStore.current
    val scope = rememberCoroutineScope()
    val send by rememberUpdatedState(sendPumpCommands)
    val currentCommands by rememberUpdatedState(commands)
    val currentFields by rememberUpdatedState(fields)
    val connected by ds.pumpConnected.observeAsState()
    var wasConnected by remember { mutableStateOf(ds.pumpConnected.value) }
    val state = remember { PumpRefresh() }

    fun fetch(type: SendType) {
        if (ds.pumpConnected.value != true) {
            state.refreshing = false
            return
        }
        send(type, currentCommands())
    }

    fun loadMissing() = scope.launch {
        askForMissing({ currentFields.any { it.value == null } }) { fetch(SendType.CACHED) }
        state.refreshing = false
    }

    state.pull = {
        if (ds.pumpConnected.value == true) scope.launch {
            state.refreshing = true
            val answered = async { awaitRewritten(currentFields) }
            fetch(SendType.BUST_CACHE)
            answered.await()
            state.refreshing = false
        }
    }

    LifecycleStateObserver(lifecycleOwner = LocalLifecycleOwner.current, onStop = {
        // Only what is running now. Cancelling the scope itself would leave refreshing dead for good.
        scope.coroutineContext.cancelChildren()
        state.refreshing = false
    }) {
        fetch(SendType.STANDARD)
        loadMissing()
    }

    val minute = intervalOf(everySeconds)
    LaunchedEffect(minute) { if (minute > 0) fetch(SendType.STANDARD) }

    LaunchedEffect(connected) {
        if (connected == wasConnected) return@LaunchedEffect
        wasConnected = connected
        if (connected == true) {
            state.refreshing = currentFields.any { it.value == null }
            fetch(SendType.STANDARD)
            loadMissing()
        } else state.refreshing = false
    }

    return state
}
