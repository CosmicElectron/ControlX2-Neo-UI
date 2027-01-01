package com.jwoglom.controlx2.pump

import android.content.Context
import android.os.PowerManager
import java.time.Duration

/** Keeps the phone awake for the few seconds in which something is decided, and never while it only waits. */
class Awake(context: Context, name: String) {
    private var isMade = false
    private val lock by lazy {
        isMade = true
        context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ControlX2:$name")?.apply { setReferenceCounted(false) }
    }

    @Synchronized
    fun hold(atMost: Duration) {
        lock?.acquire(atMost.toMillis())
    }

    @Synchronized
    fun release() {
        if (isMade) lock?.let { if (it.isHeld) it.release() }
    }
}
