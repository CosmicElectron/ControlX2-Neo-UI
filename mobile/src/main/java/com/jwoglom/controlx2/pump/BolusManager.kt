package com.jwoglom.controlx2.pump

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Bytes
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.shared.Hex
import timber.log.Timber
import java.time.Instant

/**
 * Keeps a bolus back until it is approved. Only the latest request counts. One of the bolus page of this phone has its yes already, given
 * in the question there. Everything else is asked about, but for small ones of the watch, when the user wants it so.
 */
class BolusManager(
    private val context: Context,
    private val sendWearCommMessage: (String, ByteArray) -> Unit,
) {
    enum class BolusRequestSource(val id: String) {
        PHONE("phone"),
        WEAR("wear")
    }

    fun confirmBolusRequest(request: InitiateBolusRequest, source: BolusRequestSource) {
        val units = InsulinUnit.from1000To1(request.totalVolume)
        Timber.i("confirmBolusRequest %s u from the %s: %s", units, source.id, request)
        // A timer that approves an earlier request by itself must not outlive that request.
        cancelAutoApproveStatic(context)
        val stored = prefs(context).edit()
            .putString("initiateBolusRequest", Hex.encodeHexString(PumpMessageSerializer.toBytes(request)))
            .putString("initiateBolusSecret", Hex.encodeHexString(Bytes.getSecureRandom10Bytes()))
            .putString("initiateBolusSource", source.id)
            .putLong("initiateBolusTime", Instant.now().toEpochMilli())
            .remove("initiateBolusApproved")
            .commit()
        if (!stored) Timber.e("synchronous preference write failed in confirmBolusRequest")

        val threshold = Prefs(context).bolusConfirmationInsulinThreshold()
        val autoApproveSeconds = if (source == BolusRequestSource.WEAR) Prefs(context).wearBolusAutoApproveTimeoutSeconds() else 0
        sendWearCommMessage(MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD, "$threshold".toByteArray())
        sendWearCommMessage(MessagePaths.TO_CLIENT_WEAR_AUTO_APPROVE_TIMEOUT, "$autoApproveSeconds".toByteArray())

        val isSmall = source == BolusRequestSource.WEAR && threshold != 0.0 && units < threshold
        if (isSmall || source == BolusRequestSource.PHONE && PhoneBolus.wasConfirmed(request)) {
            Timber.i("nobody is asked: %s", if (isSmall) "$units u is less than $threshold" else "it was confirmed on the page")
            approve(request)
            return
        }
        PhoneBolus.askApproval(request, fromWatch = source == BolusRequestSource.WEAR, autoApproveSeconds)
        if (autoApproveSeconds > 0) scheduleAutoApprove(autoApproveSeconds, request)
    }

    private fun approve(request: InitiateBolusRequest) =
        context.sendBroadcast(BolusNotificationBroadcastReceiver.answer(context, request, yes = true))

    private fun scheduleAutoApprove(timeoutSeconds: Int, request: InitiateBolusRequest) {
        val handler = Handler(Looper.getMainLooper())
        _autoApproveHandler = handler
        val runnable = Runnable {
            Timber.i("Auto-approving bolus after ${timeoutSeconds}s timeout")
            approve(request)
            _autoApproveRunnable = null
            _autoApproveHandler = null
            letSleep()
        }
        _autoApproveRunnable = runnable
        handler.postDelayed(runnable, timeoutSeconds * 1000L)
        // The timer stands still while the phone sleeps. The watch would count to nought and nothing would come of it, or too late.
        awake = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ControlX2:bolus")?.apply {
            setReferenceCounted(false)
            acquire(timeoutSeconds * 1000L + 5_000)
        }
    }

    /** Whether this is the request that is stored and has not been withdrawn. */
    fun isStillWanted(message: Message): Boolean = isStored(context, message)

    /** Withdraws the request. Without an id: whichever it is. */
    fun forget(bolusId: Int?) = forget(context, bolusId)

    companion object {
        @Volatile
        private var _autoApproveHandler: Handler? = null
        @Volatile
        private var _autoApproveRunnable: Runnable? = null

        private var awake: PowerManager.WakeLock? = null

        private fun letSleep() {
            awake?.takeIf { it.isHeld }?.release()
            awake = null
        }

        fun cancelAutoApproveStatic(context: Context?) {
            letSleep()
            _autoApproveRunnable?.let { runnable ->
                _autoApproveHandler?.removeCallbacks(runnable)
                Timber.i("Auto-approve timer cancelled")
            }
            _autoApproveRunnable = null
            _autoApproveHandler = null
        }

        private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)

        private fun stored(context: Context): Message? = try {
            prefs(context).getString("initiateBolusRequest", null)?.takeIf { it.isNotEmpty() }?.let { PumpMessageSerializer.fromBytes(Hex.decodeHex(it)) }
        } catch (e: Exception) {
            Timber.w(e, "the stored bolus request cannot be read")
            null
        }

        fun isStored(context: Context, message: Message): Boolean = stored(context)?.cargo?.contentEquals(message.cargo) == true

        /** Which bolus is stored and has not been withdrawn. */
        fun waitingBolusId(context: Context): Int? = (stored(context) as? InitiateBolusRequest)?.bolusID

        fun forget(context: Context, bolusId: Int?) {
            val waiting = waitingBolusId(context)
            if (bolusId != null && waiting != null && waiting != bolusId) {
                Timber.i("bolus %d is not forgotten: another one, %d, is waiting", bolusId, waiting)
                return
            }
            // With the request go the timer that would approve it by itself and the question about it.
            cancelAutoApproveStatic(context)
            prefs(context).edit().remove("initiateBolusRequest").remove("initiateBolusTime").remove("initiateBolusApproved").apply()
            if (waiting != null) PhoneBolus.withdrawn(waiting)
        }
    }
}

/** Makes the intents of two boluses different for Android, which does not look at extras. */
internal fun bolusIntentData(bolusId: Int, what: String): Uri = Uri.fromParts("bolus", "$bolusId", what)
