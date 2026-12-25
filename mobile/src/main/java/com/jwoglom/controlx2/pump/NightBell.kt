package com.jwoglom.controlx2.pump

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import com.jwoglom.controlx2.R
import timber.log.Timber
import java.time.Duration

/** What it is to Android: heard at the alarm volume, and let through by Do Not Disturb where that lets alarms through. */
internal val AS_AN_ALARM: AudioAttributes =
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

/** During a call it rings into the call, as Android's own clock does. */
internal const val IN_A_CALL = 0.125f

/** Without a sound after this long, the notification rings. */
internal val BELL_BEGINS_WITHIN: Duration = Duration.ofSeconds(8)

private val TRIES_AGAIN_AFTER: Duration = Duration.ofSeconds(2)
private val LOOKS_EVERY: Duration = Duration.ofSeconds(1)

/** The app's own, for a phone that has no other. docs/redesign/changes/night-alerts.md has the script that made it. */
internal fun ownSound(context: Context): Uri = Uri.parse("android.resource://${context.packageName}/${R.raw.night_alarm}")

/** What the user has set for the alarm in Android, then the ringtone, then the app's own. "None" as the phone's alarm sound is passed over. */
internal fun bellSounds(context: Context): List<Uri> {
    fun isSet(type: Int) = try {
        RingtoneManager.getActualDefaultRingtoneUri(context, type) != null
    } catch (e: RuntimeException) {
        true
    }
    val set = alarmChannel(context)?.sound?.takeIf { it != RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) || isSet(RingtoneManager.TYPE_ALARM) }
    val ringtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE).takeIf { isSet(RingtoneManager.TYPE_RINGTONE) }
    return listOfNotNull(set, ringtone, ownSound(context)).distinct()
}

/**
 * The bell of the alarm for the night. The app rings by itself, as an alarm clock does: the sound of a notification ends with the next message of any other
 * app, with the shade that is pulled down, and with a watch that mutes the phone.
 *
 * - It rings until [stop], or for as long as it was told. The notification beside it is silent.
 * - A sound that cannot be opened or breaks off gives way to the next of [bellSounds]. When none is left all are tried once more, and then the notification
 *   rings. So one of the two always rings, and never both.
 * - Where the user has switched the alarm off or taken its sound away in Android, it is left to the notification, which is as quiet as that.
 * - It keeps the phone awake only while it rings. Its player lives on a thread of its own, because a sound that hangs must not hold up anything else.
 *
 * Android 17 lets an app sound from the background with a foreground service that is not a short one (CommService, connectedDevice), and with the
 * permission for exact alarms and this usage it does not matter how that service was started.
 *
 * @param show shows the notification of the alarm, without a sound of its own or with it
 */
internal class NightBell(
    private val context: Context,
    private val newLooper: () -> Looper = { HandlerThread("night-bell").apply { start() }.looper },
    private val show: (isSilent: Boolean) -> Unit,
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private var round: Round? = null

    /** It was told to ring, and that is not over. */
    val isOn: Boolean @Synchronized get() = round != null

    /** The bell could not ring, so the notification does. */
    val isLeftToNotification: Boolean @Synchronized get() = round?.isLeft == true

    @Synchronized
    fun ring(lasts: Duration) {
        stop()
        val next = Round(lasts)
        round = next
        try {
            next.begin()
        } catch (e: RuntimeException) {
            Timber.w(e, "night bell")
            next.leaveToNotification("it cannot begin")
        }
    }

    /** The notification is gone and has to stand there again. It is loud only where the bell has just been left to it. */
    @Synchronized
    fun showAgain() {
        round?.let { show(!it.isLeft) }
    }

    /** Nothing is heard of it any more. The notification is for the caller to take away. */
    @Synchronized
    fun stop() {
        round?.end()
        round = null
    }

    private inner class Round(private val lasts: Duration) {
        private val looper = newLooper()
        private val thread = Handler(looper)
        private val main = Handler(Looper.getMainLooper())
        private val starting = Awake(context, "night-bell")
        private val tooLate = Runnable { leaveToNotification("no sound in time") }

        // Only on the thread.
        private var player: MediaPlayer? = null
        private var sounds = emptyList<Uri>()
        private var isSecondTry = false
        private var isScreenOn = power.isInteractive
        private var vibratesAgain = 0
        /** Without the last word Android turns the player down for as long as a message of another app sounds. It only says that this one sees to it by itself. */
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AS_AN_ALARM)
            .setOnAudioFocusChangeListener({}, thread).setWillPauseWhenDucked(true).build()

        @Volatile var isLeft = false
            private set
        private val isMine get() = round === this && !isLeft

        fun begin() {
            thread.postDelayed({ over() }, lasts.toMillis())
            if (!canBeHeard(context)) return leaveToNotification("switched off in Android")
            try {
                show(true)
            } catch (e: RuntimeException) {
                // Whoever has to be woken is woken without its words too.
                Timber.e(e, "night bell: its notification")
            }
            isBeginning()
            vibrate()
            thread.post {
                // Asked for so that music makes room. It rings without it too.
                try {
                    audio.requestAudioFocus(focus)
                } catch (e: RuntimeException) {
                    Timber.w(e, "night bell: no audio focus")
                }
                sounds = bellSounds(context)
                next()
            }
        }

        /** It makes no sound at this moment: the phone must not fall asleep over it, and it must not take long. */
        private fun isBeginning() {
            starting.hold(BELL_BEGINS_WITHIN.multipliedBy(2))
            main.removeCallbacks(tooLate)
            main.postDelayed(tooLate, BELL_BEGINS_WITHIN.toMillis())
        }

        private fun next() {
            letGo()
            if (!isHeldByBell()) {
                main.removeCallbacks(tooLate)
                starting.release()
                return
            }
            val sound = sounds.firstOrNull()
            if (sound == null) {
                if (isSecondTry) return leaveToNotification("no sound can be played")
                isSecondTry = true
                sounds = bellSounds(context)
                thread.postDelayed({ next() }, TRIES_AGAIN_AFTER.toMillis())
                return
            }
            sounds = sounds.drop(1)
            try {
                val p = MediaPlayer()
                player = p
                fun isBroken(why: String) {
                    if (player !== p) return
                    Timber.w("night bell: %s", why)
                    breaksOff()
                }
                p.setOnErrorListener { _, what, extra ->
                    isBroken("error $what, $extra")
                    true
                }
                p.setOnCompletionListener { isBroken("it does not repeat") }
                p.setAudioAttributes(AS_AN_ALARM)
                p.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
                p.setDataSource(context, sound)
                p.isLooping = true
                p.prepare()
                fitToCall(p)
                // It may have hung for so long that the notification rings.
                if (!isHeldByBell()) return letGo()
                p.start()
                if (!isHeldByBell()) return letGo()
                main.removeCallbacks(tooLate)
                starting.release()
                thread.postDelayed(look, LOOKS_EVERY.toMillis())
            } catch (e: Exception) {
                Timber.w(e, "night bell: a sound cannot be played")
                next()
            }
        }

        /** It rang until now. */
        private fun breaksOff() {
            isBeginning()
            next()
        }

        private val look = object : Runnable {
            override fun run() {
                val p = player ?: return
                if (!canBeHeard(context)) return leaveToNotification("switched off in Android")
                val plays = try {
                    fitToCall(p)
                    p.isPlaying
                } catch (e: IllegalStateException) {
                    false
                }
                keepVibrating()
                if (plays) thread.postDelayed(this, LOOKS_EVERY.toMillis()) else breaksOff()
            }
        }

        /** Android ends the vibration of an app when the power button switches the screen off, which is what a hand does half asleep. Older ones do it a moment later, so twice. */
        private fun keepVibrating() {
            val isOn = power.isInteractive
            if (isScreenOn && !isOn) vibratesAgain = 2
            isScreenOn = isOn
            if (vibratesAgain == 0) return
            vibratesAgain--
            // Not beside the button that ends it: nobody would end this one.
            synchronized(this@NightBell) { if (isMine) vibrate() }
        }

        private fun fitToCall(p: MediaPlayer) {
            val volume = if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) IN_A_CALL else 1f
            p.setVolume(volume, volume)
        }

        private fun vibrate() {
            val channel = alarmChannel(context)
            if (channel?.shouldVibrate() != true) return
            try {
                @Suppress("DEPRECATION") // The new way is there from Android 13 on only.
                vibrator?.vibrate(VibrationEffect.createWaveform(channel.vibrationPattern?.takeIf { it.any { ms -> ms > 0 } } ?: ALARM_VIBRATES, 0), AS_AN_ALARM)
            } catch (e: RuntimeException) {
                Timber.w(e, "night bell: it does not vibrate")
            }
        }

        private fun isHeldByBell() = synchronized(this@NightBell) { isMine }

        /** From the thread, or from the main one when the thread hangs. */
        fun leaveToNotification(why: String) = synchronized(this@NightBell) {
            if (!isMine) return@synchronized
            Timber.w("night bell: %s. It is left to the notification.", why)
            isLeft = true
            release()
            try {
                show(false)
            } catch (e: RuntimeException) {
                Timber.e(e, "night bell: the notification cannot ring")
            }
        }

        private fun over() = synchronized(this@NightBell) { if (round === this) stop() }

        fun end() {
            if (!isLeft) release()
            thread.removeCallbacksAndMessages(null)
            thread.post(::cleanUp)
            if (looper !== Looper.getMainLooper()) looper.quitSafely()
        }

        private fun release() {
            main.removeCallbacks(tooLate)
            thread.post(::cleanUp)
            vibrator?.cancel()
            starting.release()
        }

        /** On the thread, so that nothing it was about to do comes after it. */
        private fun cleanUp() {
            letGo()
            audio.abandonAudioFocusRequest(focus)
        }

        private fun letGo() {
            val p = player ?: return
            player = null
            thread.removeCallbacks(look)
            try {
                p.release()
            } catch (e: RuntimeException) {
                Timber.w(e, "night bell: the player")
            }
        }
    }
}
