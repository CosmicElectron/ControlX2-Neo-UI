package com.jwoglom.controlx2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.pump.BolusManager
import com.jwoglom.controlx2.pump.bolusIntentData
import com.jwoglom.controlx2.pump.clearBolusNotification
import com.jwoglom.controlx2.pump.showBolusProblem
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import timber.log.Timber
import java.time.Instant

/**
 * The answers to the question whether a bolus may be given, and the stop button of its notification.
 *
 * The same broadcast comes from the notification, from the question in the app, from the timer that approves a bolus of
 * the watch by itself, for one of the watch so small that nobody is asked, and for one of this phone that was confirmed on
 * its page. Whatever the way, the checks here come before
 * anything is sent. How the bolus goes from then on is the business of [PhoneBolus].
 */
class BolusNotificationBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.getStringExtra("action")
        val bolusId = intent.getIntExtra("bolusId", 0)
        Timber.i("bolus answer: %s for bolus %d", action, bolusId)
        when (action) {
            "INITIATE" -> approve(context, intent)
            "REJECT" -> reject(context, bolusId)
            "CANCEL" -> PhoneBolus.stop(bolusId, intent.getDoubleExtra("units", 0.0))
            else -> Timber.w("not an answer to a bolus: %s", action)
        }
    }

    private fun approve(context: Context, intent: Intent) {
        BolusManager.cancelAutoApproveStatic(context)
        val prefs = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
        val request = intent.getByteArrayExtra("request")?.let { PumpMessageSerializer.fromBytes(it) } as? InitiateBolusRequest
        val source = prefs.getString("initiateBolusSource", null)
        val secret = prefs.getString("initiateBolusSecret", null)
        if (request == null || secret.isNullOrEmpty() || !BolusManager.isStored(context, request)) {
            Timber.w("bolus not sent, it is not the one that is waiting: %s", request)
            val onPage = PhoneBolus.isPageInSight(request?.bolusID)
            request?.let { PhoneBolus.notSent(it.bolusID, NotGivenReason.NOT_SENT) }
            // Last, because the end of the bolus clears the notification.
            if (!onPage) showBolusProblem(context, "Nothing was sent", "This request no longer counts. Start again if you still need the bolus.", short = "Start again if still needed.")
            return
        }
        // The question stands in the app and in the notification. The second yes to it must not send the bolus again.
        if (prefs.getBoolean("initiateBolusApproved", false)) {
            Timber.w("bolus %d has been approved before", request.bolusID)
            return
        }

        val age = Instant.now().toEpochMilli() - prefs.getLong("initiateBolusTime", 0L)
        when {
            age > PhoneBolus.approvalSeconds(context) * 1000L ->
                refuse(
                    context, request, source, "Too late to approve", "The request had run out, so nothing was sent. Start again if you still need the bolus.",
                    short = "Nothing was sent. Start again if needed.", reason = NotGivenReason.NOT_APPROVED_IN_TIME,
                )
            // The setting, and not what the library was told: an answer in the notification can be what starts this process.
            !Prefs(context).insulinDeliveryActions() ->
                refuse(
                    context, request, source, "Nothing was sent", "Insulin delivery actions are off in this app. You can turn them on in Settings.",
                    "Boluses are off in Settings.", MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED, NotGivenReason.SWITCHED_OFF,
                )
            !PhoneBolus.isConnected ->
                refuse(context, request, source, "Nothing was sent", "The pump is out of reach. No insulin was delivered.", "The pump is out of reach.", reason = NotGivenReason.OUT_OF_REACH)
            else -> {
                prefs.edit().putBoolean("initiateBolusApproved", true).commit()
                PhoneBolus.approved(request, fromWatch = source == "wear")
                // A bolus of the watch goes back there first, and the watch checks it against what was asked for on it.
                send(
                    context, if (source == "wear") MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS else MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS,
                    InitiateConfirmedBolusSerializer.toBytes(secret, request),
                )
            }
        }
    }

    private fun refuse(
        context: Context, request: InitiateBolusRequest, source: String?, title: String, text: String, short: String,
        tellWatch: String = MessagePaths.TO_CLIENT_BOLUS_REJECTED, reason: NotGivenReason = NotGivenReason.NOT_APPROVED,
    ) {
        Timber.w("bolus not sent: %s %s", title, request)
        val onPage = PhoneBolus.isPageInSight(request.bolusID)
        BolusManager.forget(context, request.bolusID)
        PhoneBolus.notSent(request.bolusID, reason)
        // Last, because the end of the bolus clears the notification. The page in front of the user says it itself.
        if (!onPage) showBolusProblem(context, title, text, short)
        if (source == "wear") send(context, tellWatch, "from_phone".toByteArray())
    }

    private fun reject(context: Context, bolusId: Int) {
        BolusManager.cancelAutoApproveStatic(context)
        // First, because after that the notification may have something else to say.
        clearBolusNotification(context)
        BolusManager.forget(context, bolusId)
        PhoneBolus.notSent(bolusId)
        send(context, MessagePaths.TO_CLIENT_BOLUS_REJECTED, "from_phone".toByteArray())
    }

    private fun send(context: Context, path: String, data: ByteArray) =
        MessageBusFactory.createMessageBus(context).sendMessage(path, data, MessageBusSender.MOBILE_UI)

    companion object {
        /** A yes or a no to [request]. */
        fun answer(context: Context, request: InitiateBolusRequest, yes: Boolean): Intent =
            intent(context, request.bolusID, if (yes) "INITIATE" else "REJECT").apply {
                if (yes) putExtra("request", PumpMessageSerializer.toBytes(request))
            }

        fun stop(context: Context, bolusId: Int, units: Double): Intent = intent(context, bolusId, "CANCEL").putExtra("units", units)

        private fun intent(context: Context, bolusId: Int, action: String) =
            Intent(context, BolusNotificationBroadcastReceiver::class.java).apply {
                data = bolusIntentData(bolusId, action)
                putExtra("action", action)
                putExtra("bolusId", bolusId)
            }
    }
}
