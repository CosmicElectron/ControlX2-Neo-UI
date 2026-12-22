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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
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
import timber.log.Timber
import kotlin.coroutines.resume

/** How long a refresh waits for the pump to answer everything before the moving line stops. */
private const val REFRESH_TIMEOUT_MS = 12_000L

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

/** Whether a page is asking the pump right now, and how to ask it to. */
@Stable
class PumpRefresh internal constructor() {
    /** True while the page waits for the pump. Draw a thin line for it (CxPage does), never a cover. */
    var refreshing by mutableStateOf(true)
        internal set
    internal var pull: () -> Unit = {}

    /** What pulling the page down does: ask again for everything, past the cache. */
    fun refresh() = pull()
}

/**
 * Keeps a page's figures fresh. Asks when the page opens or comes back to the front, every [everySeconds], again for
 * what is still missing, after a reconnect, and when the user pulls the page down.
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
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val scope = rememberCoroutineScope()
    val send by rememberUpdatedState(sendPumpCommands)
    val currentCommands by rememberUpdatedState(commands)
    val currentFields by rememberUpdatedState(fields)
    val connected by ds.pumpConnected.observeAsState()
    val connectedAt by ds.pumpLastConnectionTimestamp.observeAsState()
    val state = remember { PumpRefresh() }

    fun fetch(type: SendType) {
        if (ds.pumpConnected.value != true) {
            state.refreshing = false
            return
        }
        send(type, currentCommands())
    }

    fun loadMissing() = scope.launch {
        if (!Prefs(context).serviceEnabled()) {
            state.refreshing = false
            return@launch
        }
        var sinceAsked = 0
        while (currentFields.any { it.value == null }) {
            if (sinceAsked >= 2500) {
                fetch(SendType.CACHED)
                sinceAsked = 0
            }
            delay(250)
            sinceAsked += 250
        }
        state.refreshing = false
    }

    state.pull = {
        if (Prefs(context).serviceEnabled() && ds.pumpConnected.value == true) {
            scope.launch {
                state.refreshing = true
                val answered = async { awaitRewritten(currentFields) }
                fetch(SendType.BUST_CACHE)
                answered.await()
                state.refreshing = false
            }
        }
    }

    LifecycleStateObserver(lifecycleOwner = LocalLifecycleOwner.current, onStop = {
        // Only what is running now. Cancelling the scope itself would leave refreshing dead for good.
        scope.coroutineContext.cancelChildren()
        state.refreshing = false
    }) {
        Timber.d("page opened or back in front: asking the pump")
        fetch(SendType.STANDARD)
        loadMissing()
    }

    LaunchedEffect(intervalOf(everySeconds)) { fetch(SendType.STANDARD) }

    LaunchedEffect(connected) {
        if (connected != true) state.refreshing = false
    }

    LaunchedEffect(connectedAt) { fetch(SendType.CACHED) }

    return state
}
