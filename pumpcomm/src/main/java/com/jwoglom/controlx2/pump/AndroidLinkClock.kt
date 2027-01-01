package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import timber.log.Timber
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The one timer of [PumpLinkLoop], on the thread of the service. A handler stands still while the phone sleeps, so a pause is also set as an alarm. It is an inexact one
 * that needs no permission, and in deep sleep Android lets it through about every nine minutes. Nothing keeps the phone awake in between, only while the link is being made ([stayAwake]).
 */
internal class AndroidLinkClock(private val context: Context, private val service: Handler) : LinkClock {
    private class Entry(val then: () -> Unit) : Runnable {
        private val isDone = AtomicBoolean()
        override fun run() { if (isDone.compareAndSet(false, true)) then() }
        fun drop() = isDone.set(true)
    }

    private val main = Handler(Looper.getMainLooper())
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val alarm = PendingIntent.getBroadcast(
        context, 0, Intent(ACTION).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    private var entry: Entry? = null
    private var isListening = false
    private val awake = Awake(context, "link")

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val due = synchronized(this@AndroidLinkClock) { entry } ?: return
            // The library starts a second after it was told to. Android keeps the phone awake until this is finished.
            val awake = goAsync()
            service.post(due)
            main.postDelayed({ awake?.finish() }, AWAKE_MS)
        }
    }

    override fun now() = SystemClock.elapsedRealtime()

    @Synchronized
    override fun set(ms: Long, wakes: Boolean, then: () -> Unit) {
        cancel()
        val new = Entry(then)
        entry = new
        service.postDelayed(new, ms)
        if (!wakes) return
        listen()
        if (isListening) alarms?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now() + ms, alarm)
    }

    @Synchronized
    override fun cancel() {
        entry?.let {
            it.drop()
            service.removeCallbacks(it)
        }
        entry = null
        if (isListening) {
            alarms?.cancel(alarm)
            context.unregisterReceiver(receiver)
        }
        isListening = false
    }

    /** On the main thread, where the library's timers run, and also after the service has ended. */
    override fun later(ms: Long, then: () -> Unit) {
        main.postDelayed(then, ms)
    }

    override fun stayAwake(ms: Long) = awake.hold(Duration.ofMillis(ms))
    override fun maySleep() = awake.release()

    /** Never exported, by the same rule as `BroadcastMessageBus`: ContextCompat brings it to Android 12 and older, where such a receiver is open to every app. */
    private fun listen() {
        try {
            ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            isListening = true
        } catch (e: RuntimeException) {
            // The timer of the service is left. It only waits longer while the phone sleeps.
            Timber.e(e, "link: nobody listens for the alarm")
        }
    }

    private companion object {
        const val ACTION = "com.jwoglom.controlx2.TRY_THE_PUMP_AGAIN"
        const val AWAKE_MS = 4_000L
    }
}
