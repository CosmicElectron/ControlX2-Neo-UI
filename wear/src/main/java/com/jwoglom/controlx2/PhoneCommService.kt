package com.jwoglom.controlx2

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
import android.app.Service
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import com.jwoglom.controlx2.clientcomm.ClientConnectionState
import com.jwoglom.controlx2.clientcomm.ClientMessageHandler
import com.jwoglom.controlx2.clientcomm.ClientSideEffects
import com.jwoglom.controlx2.messaging.WearMessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.controlx2.util.UpdateComplication
import com.jwoglom.controlx2.util.WearX2Complication
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ApiVersionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import timber.log.Timber
import java.time.Instant


private val KEPT_FROM_THE_STREAM = listOf(TimeSinceResetResponse().opCode(), ApiVersionResponse().opCode(), HomeScreenMirrorResponse().opCode()).map(Byte::toInt).toSet()
private val OP_CODE = Regex("\"opCode\":(-?\\d+)[,}]")

/** Whether this is what the pump's clock shows, which version it speaks, or its arrow. Cheap, because the history comes by the thousand. */
internal fun isKeptFromTheStream(data: ByteArray): Boolean {
    val text = String(data)
    return OP_CODE.find(text)?.groupValues?.get(1)?.toIntOrNull() in KEPT_FROM_THE_STREAM && "\"CURRENT_STATUS\"" in text
}

class PhoneCommService : Service() {
    private var connectionState: ClientConnectionState = ClientConnectionState.UNKNOWN

    /** When the phone last said something about the pump. */
    private var heardAt: Instant? = null

    internal lateinit var messageBus: MessageBus
    private var hasAskedForTheUnit = false
    private lateinit var clientMessageHandler: ClientMessageHandler
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        setupTimber("WPC", context = this)
        Timber.d("wear service onCreate")

        // When the watch is PUMP_HOST, this CLIENT-mode service has no business
        // running and would conflict with WearPumpCommService. (It is started by
        // MainActivity, and by StartReceiver after a restart of the watch.)
        if (StatePrefs(applicationContext).deviceRole() != DeviceRole.CLIENT) {
            Timber.w("PhoneCommService short-circuiting because deviceRole is PUMP_HOST")
            stopSelf()
            return
        }

        messageBus = WearMessageBus(this)

        clientMessageHandler = ClientMessageHandler(
            stateStore = StatePrefs(this),
            sideEffects = object : ClientSideEffects {
                override fun onConnectionStateChanged(state: ClientConnectionState) {
                    connectionState = state
                    heardAt = Instant.now()
                    updateNotification()
                }
                override fun onPumpDataUpdated(key: String) {
                    // The pump's own figures only reach the phone while it is connected.
                    connectionState = ClientConnectionState.HOST_CONNECTED_PUMP_CONNECTED
                    heardAt = Instant.now()
                    updateNotification()
                    when (key) {
                        "pumpBattery" -> UpdateComplication(this@PhoneCommService, WearX2Complication.PUMP_BATTERY)
                        "pumpIOB" -> UpdateComplication(this@PhoneCommService, WearX2Complication.PUMP_IOB)
                        "cgmReading" -> UpdateComplication(this@PhoneCommService, WearX2Complication.CGM_READING)
                    }
                }
                override fun onGlucoseUnitUpdated() {
                    UpdateComplication(this@PhoneCommService, WearX2Complication.CGM_READING)
                }
                override fun onOpenActivityRequested() {
                    startActivity(
                        Intent(applicationContext, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                }
                override fun onBolusBlockedSignature() {
                    Timber.w("PhoneCommService: blocked bolus signature")
                }
                override fun onBolusNotEnabled() {
                    Timber.w("PhoneCommService: bolus not enabled")
                }
            },
            scope = serviceScope,
        )

        messageBus.addMessageListener(object : MessageListener {
            override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) = onMessage(path, data)
        })

        Timber.d("create: messageBus: $messageBus")

        updateNotification()
    }

    /** Everything the phone sends comes through here, whether the app is open or not. */
    internal fun onMessage(path: String, data: ByteArray) {
        if (path == MessagePaths.TO_CLIENT_WIZARD_PEER_RESCUED) {
            if (!com.jwoglom.controlx2.shared.FeatureFlag.enabled(
                    applicationContext,
                    com.jwoglom.controlx2.shared.FeatureFlag.BTHostSwitch,
                )) {
                Timber.w("PhoneCommService: peer-rescued ignored (BTHostSwitch off)")
            } else {
                Timber.i("PhoneCommService: peer-rescued received while CLIENT — clearing stale state")
                com.jwoglom.controlx2.util.applyPeerRescueFromService(
                    applicationContext, becomeClient = false,
                )
            }
            return
        }
        val kept = StatePrefs(applicationContext)
        // The phone names the unit when somebody chooses it and when the pump connects. A watch app that came later has to ask, or a face shows
        // mg/dL to someone who reads mmol/L. Only once, because an older phone app has no answer.
        if (kept.knownGlucoseUnit == null && path != MessagePaths.TO_CLIENT_GLUCOSE_UNIT && !hasAskedForTheUnit) {
            hasAskedForTheUnit = true
            messageBus.sendMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED, MessagePaths.ASKED_AGAIN.toByteArray())
        }
        if (path == MessagePaths.FROM_PUMP_PUMP_CONNECTED && kept.pumpIs(String(data))) WearX2Complication.entries.forEach { UpdateComplication(this, it) }
        // First, so that it is there when clientMessageHandler asks the watch face to draw itself again:
        // the handler passes on the number, but not the pump's word on whether it can be used. What the pump's
        // clock shows and its arrow come only on the way that everything takes, which is mostly history.
        if (path == MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE || (path == MessagePaths.FROM_PUMP_RECEIVE_MESSAGE && isKeptFromTheStream(data))) {
            try {
                if (kept.remember(PumpMessageSerializer.fromBytes(data))) UpdateComplication(this@PhoneCommService, WearX2Complication.CGM_READING)
            } catch (e: Exception) {
                Timber.w(e, "PhoneCommService: could not keep a pump message")
            }
        }
        clientMessageHandler.handleMessage(path, data)
    }

    private fun startForegroundWrapped(id: Int, notification: Notification) {
        startForeground(id, notification, FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    private fun updateNotification() {
        var notification = createNotification()
        startForegroundWrapped(1, notification)
    }

    private fun createNotification(): Notification {
        val notificationChannelId = "ControlX2 Background Notification"

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager;
        val channel = NotificationChannel(
            notificationChannelId,
            "Listening to the phone",
            NotificationManager.IMPORTANCE_NONE
        ).let {
            it.description = "Android asks for it while the app listens in the background"
            it.setShowBadge(false)
            it.lockscreenVisibility = 0

            it
        }
        notificationManager.createNotificationChannel(channel)

        val pendingIntent: PendingIntent =
            Intent(this, MainActivity::class.java).let { notificationIntent ->
                PendingIntent.getActivity(this, 0, notificationIntent,
                    PendingIntent.FLAG_IMMUTABLE)
            }

        val builder: NotificationCompat.Builder = NotificationCompat.Builder(
            this,
            notificationChannelId
        )

        val title = when (connectionState) {
            ClientConnectionState.HOST_CONNECTED_PUMP_CONNECTED -> "Pump connected"
            ClientConnectionState.HOST_CONNECTED_PUMP_DISCONNECTED -> "Pump not connected"
            ClientConnectionState.HOST_DISCONNECTED -> "Phone not connected"
            ClientConnectionState.UNKNOWN -> "ControlX2 is running"
        }
        return builder
            .setContentTitle(title)
            // This stands for hours, and nobody says when the phone goes away. So it names the time.
            .setContentText(heardAt?.let { "Last heard ${clockWords(it)}" })
            .setContentIntent(pendingIntent)
            .setSmallIcon(IconCompat.createWithResource(this, R.drawable.pump))
            .setTicker(title)
            .setPriority(NotificationCompat.PRIORITY_MAX) // for under android 26 compatibility
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null
}
