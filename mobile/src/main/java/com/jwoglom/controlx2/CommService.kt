package com.jwoglom.controlx2

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.widget.Toast
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryReadTo
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.util.ShouldLogToFile
import com.jwoglom.controlx2.pump.BleChangeReceiver
import com.jwoglom.controlx2.pump.TandemApp
import com.jwoglom.controlx2.pump.TandemAppReceiver
import com.jwoglom.controlx2.pump.BolusManager
import com.jwoglom.controlx2.pump.BolusNotifier
import com.jwoglom.controlx2.pump.CardTrial
import com.jwoglom.controlx2.pump.CommServiceCallbacks
import com.jwoglom.controlx2.pump.PumpCommHandler
import com.jwoglom.controlx2.pump.PumpCommState
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.pump.PumpFinderCommHandler
import com.jwoglom.controlx2.pump.PumpHistoryLogFetcher
import com.jwoglom.controlx2.pump.PumpHistoryLogSyncWorker
import com.jwoglom.controlx2.pump.PumpCardKeeper
import com.jwoglom.controlx2.widget.WidgetKeeper
import com.jwoglom.controlx2.pump.PumpLastsKeeper
import com.jwoglom.controlx2.pump.PumpNotificationContent
import com.jwoglom.controlx2.pump.NightAlertKeeper
import com.jwoglom.controlx2.pump.NightEnds
import com.jwoglom.controlx2.pump.PhoneNoticeKeeper
import com.jwoglom.controlx2.pump.PumpContact
import com.jwoglom.controlx2.pump.nightEnds
import com.jwoglom.controlx2.pump.PumpNumbers
import com.jwoglom.controlx2.pump.PumpTrouble
import com.jwoglom.controlx2.pump.PumpSession
import com.jwoglom.controlx2.pump.Shade
import com.jwoglom.controlx2.pump.pumpNotification
import com.jwoglom.controlx2.pump.pumpNotificationContent
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncWorker
import com.jwoglom.controlx2.sync.xdrip.XdripMessageDispatcher
import com.jwoglom.controlx2.util.DataClientState
import com.jwoglom.controlx2.util.HistoryLogFetcher
import com.jwoglom.controlx2.util.HistoryLogSyncWorker
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.controlx2.shared.CommServiceCodes
import com.jwoglom.controlx2.shared.FeatureFlags
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.controlx2.shared.util.registerAppReloadShutdownHook
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.controlx2.shared.util.reloadAppWhen
import com.jwoglom.controlx2.shared.util.triggerAppReload
import com.jwoglom.controlx2.shared.util.unregisterAppReloadShutdownHook
import com.jwoglom.controlx2.util.AppVersionCheck
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.CurrentBatteryRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.AlarmStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.AlertStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQIOBRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogStreamResponse
import com.welie.blessed.BluetoothPeripheral
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Instant


class CommService : Service(), CommServiceCallbacks {
    override val supervisorJob = SupervisorJob()
    private val scope = CoroutineScope(supervisorJob + Dispatchers.Main.immediate)

    private var serviceLooper: Looper? = null
    private var pumpCommHandler: PumpCommHandler? = null
    private var pumpFinderCommHandler: PumpFinderCommHandler? = null

    private lateinit var messageBus: MessageBus
    private val messageListener = object : MessageListener {
        override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
            handleMessageReceived(path, data, sourceNodeId)
        }
    }
    var httpDebugApiService: HttpDebugApiService? = null
        private set

    @androidx.annotation.VisibleForTesting
    internal fun setMessageBusForTesting(bus: MessageBus) {
        messageBus = bus
    }

    @androidx.annotation.VisibleForTesting
    internal fun simulateConnectedPump(peripheral: BluetoothPeripheral) {
        pumpCommHandler!!.simulateConnectedPump(peripheral)
    }

    private lateinit var bolusManager: BolusManager

    // Hook used by triggerAppReload to give pumpx2 a chance to drop the GATT
    // link cleanly before Runtime.exit(0). Held as a field so we can
    // unregister in onDestroy and avoid duplicate registrations on
    // service-restart cycles.
    private val appReloadShutdownHook: (Long) -> Unit = { timeoutMs ->
        try {
            val ok = pumpCommHandler?.shutdownAndAwaitDisconnect(timeoutMs) ?: false
            Timber.i("appReloadShutdownHook: graceful BLE shutdown ok=$ok timeoutMs=$timeoutMs")
        } catch (t: Throwable) {
            Timber.w(t, "appReloadShutdownHook: graceful BLE shutdown threw")
        }
    }

    @Volatile private var serviceStatusAcknowledged = false
    /** Started by a restart of the phone there may be no page for days, and nobody to answer. A page that opens starts it again. */
    @Volatile private var serviceStatusReportsLeft = SERVICE_STATUS_REPORTS
    private val serviceStatusTask = object : Runnable {
        override fun run() {
            if (!serviceStatusAcknowledged && serviceStatusReportsLeft > 0) {
                serviceStatusReportsLeft--
                Timber.i("Periodically sending service status (not yet acknowledged)")
                if (Prefs(applicationContext).pumpFinderServiceEnabled()) {
                    sendWearCommMessage(MessagePaths.TO_SERVER_PUMP_FINDER_STARTED, "".toByteArray())
                } else {
                    sendWearCommMessage(MessagePaths.TO_SERVER_COMM_STARTED, "".toByteArray())
                }
                serviceLooper?.let { looper ->
                    Handler(looper).postDelayed(this, 2000)
                }
            }
        }
    }

    @androidx.annotation.VisibleForTesting
    override val pumpCommState = PumpCommState()

    val historyLogDb by lazy { HistoryLogDatabase.getDatabase(this) }
    val historyLogRepo by lazy { HistoryLogRepo(historyLogDb.historyLogDao()) }


    // PumpCommHandler extracted to pump/PumpCommHandler.kt
    // PumpFinderCommHandler extracted to pump/PumpFinderCommHandler.kt

    override fun sendWearCommMessage(path: String, message: ByteArray) {
        Timber.i("service sendMessage: $path ${String(message)}")
        messageBus.sendMessage(path, message, MessageBusSender.COMM_SERVICE)
    }

    // BleChangeReceiver and BondState extracted to pump/BleChangeReceiver.kt
    private val bleChangeReceiver = BleChangeReceiver(
        onBluetooth = { isOn ->
            pumpCommHandler?.onBluetooth(isOn)
            mainHandler.post { if (!isOver && started) lookAgain() }
        },
        onReached = { pumpCommHandler?.onReached(it) },
    )

    /** Tandem's own app was stopped, and the pump may be free: the next try can be ten minutes away. An app that goes on says now and then that something in it has changed. */
    private val tandemAppReceiver = TandemAppReceiver {
        if (TandemApp.allInTheWay(this).isEmpty()) pumpCommHandler?.wake()
        mainHandler.post { lookAtDataAgain() }
    }

    private val periodicUpdateIntervalMs: Long = 1000 * 60 * 5 // 5 minutes
    private var periodicUpdateTask: Runnable = Runnable {}
    init {
        periodicUpdateTask = Runnable {
            pumpCommHandler?.postDelayed(periodicUpdateTask, periodicUpdateIntervalMs)

            fun apiVersion(): ApiVersion {
                var apiVersion = PumpState.getPumpAPIVersion()
                if (apiVersion == null) {
                    apiVersion = KnownApiVersion.API_V2_5.get()
                }
                return apiVersion
            }

            Timber.i("running periodicUpdateTask")
            sendPumpCommMessages(PumpMessageSerializer.toBulkBytes(listOf(
                CurrentBatteryRequestBuilder.create(apiVersion()),
                ControlIQIOBRequest(),
                InsulinStatusRequest(),
                HistoryLogStatusRequest(),
                // For what goes to xDrip+. The pump tells of a bolus only while it is connected, so one that was given out
                // of reach is found here, and its time can only be read with the time the pump's clock shows.
                CurrentBasalStatusRequest(),
                TimeSinceResetRequest(),
                LastBolusStatusRequestBuilder.create(apiVersion()),
                // For the notification: glucose, and the arrow to it. The home page asks for the same.
                CurrentEGVGuiDataRequest(),
                HomeScreenMirrorRequest(),
                // For the notice that data has stopped: whether a sensor session runs, and whether Control-IQ is on.
                CGMStatusRequest(),
                ControlIQInfoRequestBuilder.create(apiVersion()),
                // The pump tells of an alarm by itself. This is for the end of one that was missed.
                AlarmStatusRequest(),
                AlertStatusRequest(),
            )))
        }
    }

    fun isPumpReadyForHistoryFetch(): Boolean {
        return pumpCommHandler?.isPumpReadyForHistoryFetch() == true
    }

    fun getPumpSession(): PumpSession? {
        return pumpCommHandler?.currentSession
    }

    private val checkForUpdatesDelayMs: Long = 1000 * 30 // 30 seconds
    private var checkForUpdatesTask: Runnable = Runnable {
        if (Prefs(applicationContext).checkForUpdates()) {
            AppVersionCheck(applicationContext)
        }
    }

    override fun onCreate() {
        super.onCreate()

        // Timber already set in up MUA, but for good measure:
        setupTimber("MWC",
            context = this,
            logToFile = true,
            shouldLog = ShouldLogToFile(this),
            writeCharacteristicFailedCallback = handleWriteCharacteristicFailedCallback)
        Timber.i("service onCreate")

        registerAppReloadShutdownHook(appReloadShutdownHook)

        // The Wear data layer auto-starts CommService whenever a /to-phone or
        // /from-pump message arrives (see AndroidManifest intent-filter). When
        // the phone is in CLIENT mode the watch is the pump-host and CommService
        // must NOT scan/bond — otherwise the OS pairing popup keeps appearing
        // and the pump's bond stays on the phone, blocking watch-side pairing.
        if (Prefs(applicationContext).deviceRole() != DeviceRole.PUMP_HOST) {
            Timber.w("commService is short-circuiting because deviceRole is CLIENT")
            stopSelf()
            return
        }

        // Listen to BLE state changes
        bleChangeReceiver.listen(this)
        tandemAppReceiver.listen(this)

        if (!Prefs(applicationContext).tosAccepted()) {
            Timber.w("commService is short-circuiting because first TOS not accepted")
            return
        } else if (!Prefs(applicationContext).serviceEnabled()) {
            Timber.w("commService is short-circuiting because service not enabled")
            return
        }

        // Start up the thread running the service. Note that we create a
        // separate thread because the service normally runs in the process's
        // main thread, which we don't want to block. We also make it
        // background priority so CPU-intensive work will not disrupt our UI.
        val handlerThread = HandlerThread("PumpCommServiceThread", Process.THREAD_PRIORITY_FOREGROUND)
        handlerThread.start()
        Timber.d("service thread start")

        // Get the HandlerThread's Looper and use it for our Handler
        serviceLooper = handlerThread.looper

        messageBus = MessageBusFactory.createMessageBus(this)
        messageBus.addMessageListener(messageListener)

        bolusManager = BolusManager(applicationContext, ::sendWearCommMessage)
        PhoneBolus.serve(applicationContext, bolusLine, bolusNotifier::onStage)
        bolusNotifier.pickUp()

        // Initialize and start HTTP Debug API service
        httpDebugApiService = HttpDebugApiService(applicationContext)
        httpDebugApiService?.getCurrentPumpDataCallback = { getCurrentPumpDataJson() }
        httpDebugApiService?.getCurrentPumpSidCallback = { pumpCommHandler?.getPumpSid() ?: Prefs(applicationContext).currentPumpSid() }
        httpDebugApiService?.sendPumpMessagesCallback = { data -> sendPumpCommMessages(data) }
        httpDebugApiService?.sendMessagingCallback = { path, data -> sendWearCommMessage(path, data) }
        httpDebugApiService?.onHistoryLogInsertedCallback = { item -> httpDebugApiService?.onHistoryLogInserted(item) }
        httpDebugApiService?.start()

        if (Prefs(applicationContext).pumpFinderServiceEnabled()) {
            pumpFinderCommHandler = PumpFinderCommHandler(serviceLooper!!, this)
        } else {
            pumpCommHandler = PumpCommHandler(serviceLooper!!, this)

            pumpCommHandler?.postDelayed(periodicUpdateTask, periodicUpdateIntervalMs)
            pumpCommHandler?.postDelayed(checkForUpdatesTask, checkForUpdatesDelayMs)
        }


        // Start periodic status sender (will stop when acknowledged)
        serviceLooper?.let { looper ->
            Handler(looper).postDelayed(serviceStatusTask, 500)
        }
    }

    override fun onBind(intent: Intent?) = null

    @androidx.annotation.VisibleForTesting
    internal fun handleMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
        // Ignore noisy loopback logs for pump-originated broadcasts.
        if (!path.startsWith(MessagePaths.PREFIX_FROM_PUMP)) {
            Timber.d("service messageReceived: $path ${String(data)} from $sourceNodeId")
        }
        httpDebugApiService?.onMessagingReceived(path, data, sourceNodeId)
        when (path) {
            MessagePaths.TO_SERVER_FORCE_RELOAD -> {
                Timber.i("force-reload, now: %s", !PhoneBolus.needsLink)
                reloadAppWhen(applicationContext) { !PhoneBolus.needsLink }
            }
            MessagePaths.TO_SERVER_WIZARD_PEER_RESCUED -> {
                if (!com.jwoglom.controlx2.shared.FeatureFlag.enabled(
                        applicationContext,
                        com.jwoglom.controlx2.shared.FeatureFlag.BTHostSwitch,
                    )) {
                    Timber.w("peer-rescued ignored: BTHostSwitch feature flag disabled")
                } else {
                    Timber.i("peer-rescued: peer is taking pump-host, flipping to CLIENT")
                    com.jwoglom.controlx2.util.applyPeerRescueFromService(
                        applicationContext, becomeClient = true,
                    )
                }
            }
            MessagePaths.TO_SERVER_SET_PAIRING_CODE -> {
                Timber.i("set-pairing-code received in service")
            }
            MessagePaths.TO_SERVER_STOP_PUMP_FINDER -> {
                Timber.i("stop-pump-finder")
                sendStopPumpFinderComm()
                if (String(data) == "init_comm") {
                    pumpFinderCommHandler = null
                    endPumpComm()
                    pumpCommHandler = PumpCommHandler(serviceLooper!!, this)
                    val filterToMac = Prefs(applicationContext).pumpFinderPumpMac().orEmpty()
                    val pairingCodeType = Prefs(applicationContext).pumpFinderPairingCodeType().orEmpty()
                    val pairingCodeTypeEnum = if (pairingCodeType.isNotEmpty())
                        PairingCodeType.fromLabel(pairingCodeType)
                    else
                        PairingCodeType.SHORT_6CHAR
                    Prefs(applicationContext).setPumpFinderServiceEnabled(false)
                    Prefs(applicationContext).setUnbondOnNextCommInitMac(filterToMac)
                    Timber.i("stop-pump-finder-next: filterToMac=$filterToMac pairingCodeType=$pairingCodeType")

                    pumpCommHandler?.postDelayed(periodicUpdateTask, periodicUpdateIntervalMs)
                    pumpCommHandler?.postDelayed(checkForUpdatesTask, checkForUpdatesDelayMs)
                    sendInitPumpComm(pairingCodeTypeEnum, filterToMac)
                    sendWearCommMessage(MessagePaths.TO_SERVER_COMM_STARTED, "".toByteArray())
                }
            }
            MessagePaths.TO_SERVER_RESTART_PUMP_FINDER -> {
                Timber.i("restart-pump-finder")
                sendStopPumpFinderComm()
                endPumpComm()
                pumpCommHandler = PumpCommHandler(serviceLooper!!, this)
                Prefs(applicationContext).setPumpFinderServiceEnabled(true)
                Timber.i("restart-pump-finder")
                triggerAppReload(applicationContext)
                //sendInitPumpComm()
            }
            MessagePaths.TO_SERVER_CHECK_PUMP_FINDER_FOUND_PUMPS -> {
                Timber.i("check-pump-finder-found-pumps")
                sendCheckPumpFinderFoundPumps()
            }
            MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS -> {
                Timber.i("request-service-status received, responding with current status")
                if (Prefs(applicationContext).pumpFinderServiceEnabled()) {
                    sendWearCommMessage(MessagePaths.TO_SERVER_PUMP_FINDER_STARTED, "".toByteArray())
                } else {
                    sendWearCommMessage(MessagePaths.TO_SERVER_COMM_STARTED, "".toByteArray())
                }
            }
            MessagePaths.TO_SERVER_REFRESH_HISTORY_LOG_SYNC -> {
                Timber.i("refresh-history-log-sync received")
                pumpCommHandler?.refreshHistoryLogSyncWorker(triggerImmediateSync = true)
            }
            MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS -> {
                // Soft-apply preference changes to the live pump session so the
                // caller does not have to trigger a process-killing app reload
                // (which leaves the BLE link in a "peer vanished" state and
                // breaks the next CONFIRM-mode JPAKE handshake — see post-pair
                // pairing-failure repro). pumpx2 only exposes one-way enables
                // for these statics, so we can move off→on at runtime; off is
                // still left to the legacy reload path.
                val prefs = Prefs(applicationContext)
                if (prefs.insulinDeliveryActions() && !PumpState.actionsAffectingInsulinDeliveryEnabled()) {
                    Timber.i("apply-runtime-prefs: enabling actionsAffectingInsulinDelivery")
                    PumpState.enableActionsAffectingInsulinDelivery()
                }
                if (FeatureFlags.ConnectionSharing && prefs.connectionSharingEnabled()) {
                    if (!PumpState.tconnectAppConnectionSharing) {
                        Timber.i("apply-runtime-prefs: enabling tconnectAppConnectionSharing")
                        PumpState.tconnectAppConnectionSharing = true
                    }
                    if (!PumpState.sendSharedConnectionResponseMessages) {
                        Timber.i("apply-runtime-prefs: enabling sendSharedConnectionResponseMessages")
                        PumpState.sendSharedConnectionResponseMessages = true
                    }
                }
                if (prefs.onlySnoopBluetoothEnabled() && !PumpState.onlySnoopBluetooth) {
                    Timber.i("apply-runtime-prefs: enabling onlySnoopBluetooth")
                    PumpState.onlySnoopBluetooth = true
                }
                // Rebuild the ongoing notification so toggled quick-action buttons
                // (bolus / temp-rate, issue #152) appear or disappear immediately.
                updateNotification()
                lookAgain()
            }
            MessagePaths.TO_SERVER_SERVICE_STATUS_ACKNOWLEDGED -> {
                Timber.i("service-status acknowledged, stopping periodic sender")
                serviceStatusAcknowledged = true
            }
            MessagePaths.TO_SERVER_STOP_COMM -> {
                Timber.w("stop-comm")
                sendStopPumpComm()
            }
            MessagePaths.TO_SERVER_IS_PUMP_CONNECTED -> {
                // The first question of everyone who comes later than the choice of the unit and the link to the pump, such as a new watch app.
                prefGlucoseUnit()?.let { sendWearCommMessage(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, it.name.toByteArray()) }
                sendCheckPumpConnected(isRepeated = String(data) == MessagePaths.ASKED_AGAIN)
            }
            MessagePaths.TO_PUMP_PAIR -> {
                sendPumpPairingMessage()
            }
            MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR -> {
                bolusManager.confirmBolusRequest(PumpMessageSerializer.fromBytes(data) as InitiateBolusRequest, BolusManager.BolusRequestSource.WEAR)
            }
            MessagePaths.TO_SERVER_BOLUS_REQUEST_PHONE -> {
                bolusManager.confirmBolusRequest(PumpMessageSerializer.fromBytes(data) as InitiateBolusRequest, BolusManager.BolusRequestSource.PHONE)
            }
            MessagePaths.TO_SERVER_BOLUS_CANCEL -> {
                Timber.i("bolus state cancelled")
                bolusManager.forget(String(data).toIntOrNull())
            }
            MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS -> {
                // removed: initialized check
                val secretKey = prefs(this)?.getString("initiateBolusSecret", "") ?: ""
                val confirmedBolus =
                    InitiateConfirmedBolusSerializer.fromBytes(secretKey, data)

                val messageOk = confirmedBolus.left
                val initiateMessage = confirmedBolus.right
                if (!messageOk) {
                    Timber.e("invalid message -- blocked signature $messageOk $initiateMessage")
                    sendWearCommMessage(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE,
                        "CommService".toByteArray()
                    )
                    return
                }

                // The approval takes a moment to get here. "Cancel" in that moment throws the stored request away, and what
                // is no longer stored is no longer wanted.
                if (!bolusManager.isStillWanted(initiateMessage)) {
                    Timber.w("confirmed bolus was cancelled before it was sent: $initiateMessage")
                    return
                }

                Timber.i("sending confirmed bolus request: $initiateMessage")
                (initiateMessage as? InitiateBolusRequest)?.let { PhoneBolus.goesOut(it.bolusID) }
                sendPumpCommBolusMessage(data)
            }
            MessagePaths.TO_SERVER_WRITE_CHARACTERISTIC_FAILED_CALLBACK -> {
                Timber.i("writeCharacteristicFailedCallback from message")
                handleWriteCharacteristicFailedCallback(String(data))
            }
            MessagePaths.TO_PUMP_COMMAND -> {
                sendPumpCommMessage(data)
            }
            MessagePaths.TO_PUMP_COMMANDS -> {
                sendPumpCommMessages(data)
            }
            MessagePaths.TO_PUMP_DEBUG_COMMANDS -> {
                sendPumpCommDebugMessages(data)
            }
            MessagePaths.TO_PUMP_COMMANDS_BUST_CACHE -> {
                sendPumpCommMessagesBustCache(data)
            }
            MessagePaths.TO_PUMP_CACHED_COMMANDS -> {
                handleCachedCommandsRequest(data)
            }
            MessagePaths.TO_PUMP_DEBUG_MESSAGE_CACHE -> {
                handleDebugGetMessageCache()
            }
            MessagePaths.TO_PUMP_DEBUG_HISTORYLOG_CACHE -> {
                handleDebugGetHistoryLogCache()
            }
            MessagePaths.TO_PUMP_DEBUG_WRITE_BT_CHARACTERISTIC -> {
                sendDebugWriteBtCharacteristic(data)
            }
        }
    }

    // --- Preference accessors ---
    override fun prefAutoFetchHistoryLogs() = Prefs(applicationContext).autoFetchHistoryLogs()
    override fun prefConnectionSharingEnabled() = Prefs(applicationContext).connectionSharingEnabled()
    override fun prefOnlySnoopBluetoothEnabled() = Prefs(applicationContext).onlySnoopBluetoothEnabled()
    override fun prefInsulinDeliveryActions() = Prefs(applicationContext).insulinDeliveryActions()
    override fun prefQualifyingEventToastsEnabled() = Prefs(applicationContext).qualifyingEventToastsEnabled()
    override fun prefGlucoseUnit(): GlucoseUnit? = Prefs(applicationContext).glucoseUnit()
    override fun isPumpSetUp() = Prefs(applicationContext).pumpSetupComplete()
    override fun prefSetPumpModelName(name: String) {
        Prefs(applicationContext).setPumpModelName(name)
        com.jwoglom.controlx2.pump.PhoneShortcuts.update(applicationContext)
    }
    override fun prefSetCurrentPumpSid(sid: Int) { Prefs(applicationContext).setCurrentPumpSid(sid) }
    override fun prefPumpFinderPumpMac(): String? = Prefs(applicationContext).pumpFinderPumpMac()
    override fun prefUnbondOnNextCommInitMac(): String? = Prefs(applicationContext).unbondOnNextCommInitMac()
    override fun prefSetUnbondOnNextCommInitMac(mac: String?) { Prefs(applicationContext).setUnbondOnNextCommInitMac(mac) }

    // --- Sync/dispatch callbacks ---
    override fun onPumpConnectedSync(pumpSid: Int) {
        val ctx = applicationContext
        NightscoutSyncWorker.startIfEnabled(ctx, ctx.getSharedPreferences("controlx2", Context.MODE_PRIVATE), pumpSid)
    }

    private val xdripMessageDispatcher by lazy { XdripMessageDispatcher(applicationContext) }

    override fun dispatchExternalMessage(message: com.jwoglom.pumpx2.pump.messages.Message) {
        xdripMessageDispatcher.onReceiveMessage(message)
    }

    override fun updateComplicationData(key: String, value: String, timestamp: Instant) {
        val state = DataClientState(applicationContext)
        val pair = Pair(value, timestamp)
        when (key) {
            "pumpBattery" -> state.pumpBattery = pair
            "pumpIOB" -> state.pumpIOB = pair
            "pumpCartridgeUnits" -> state.pumpCartridgeUnits = pair
            "pumpCurrentBasal" -> state.pumpCurrentBasal = pair
            "cgmReading" -> state.cgmReading = pair
        }
    }

    // --- Debug API callbacks ---
    override fun onPumpMessageReceived(message: com.jwoglom.pumpx2.pump.messages.Message, source: SendType) {
        // The history comes in by the thousand and says nothing about the bolus of this moment.
        if (message !is HistoryLogStreamResponse) mainHandler.post { PhoneBolus.fromService(message) }
        httpDebugApiService?.onPumpMessageReceived(message, source = source)
    }

    override fun onPumpCriticalError(error: TandemError, source: SendType) {
        val presentation = PumpCriticalErrorClassifier.classify(error)
        mainHandler.post { PhoneBolus.fromService(presentation) }
        httpDebugApiService?.onPumpCriticalError(error, source = source)
    }

    // --- The bolus ---
    private val mainHandler = Handler(Looper.getMainLooper())

    /** The way to the pump for the phone's bolus. It is there for as long as the service, with the app open or not. */
    private val bolusLine = object : PhoneBolus.Line {
        override fun isConnected() = pumpCommHandler?.currentSession != null
        override fun send(type: SendType, messages: List<com.jwoglom.pumpx2.pump.messages.Message>) {
            val bytes = PumpMessageSerializer.toBulkBytes(messages)
            if (type == SendType.BUST_CACHE) sendPumpCommMessagesBustCache(bytes) else sendPumpCommMessages(bytes)
        }
        override fun requestBolus(request: InitiateBolusRequest) = bolusManager.confirmBolusRequest(request, BolusManager.BolusRequestSource.PHONE)
        override fun forgetRequest(bolusId: Int) = bolusManager.forget(bolusId)
    }
    private val bolusNotifier by lazy { BolusNotifier(applicationContext, isConnected = bolusLine::isConnected) }

    // Every answer of the pump reaches the bolus through onPumpMessageReceived.
    override fun broadcastBolusInitiateResponse(responseBytes: ByteArray) {}
    override fun broadcastBolusStatusUpdate(statusBytes: ByteArray) {}

    // --- History log factories ---
    override fun createHistoryLogFetcher(
        pumpSid: Int,
        pumpSession: PumpSession,
        autoFetchEnabled: () -> Boolean,
    ): PumpHistoryLogFetcher {
        return HistoryLogFetcher(
            historyLogRepo = historyLogRepo,
            pumpSid = pumpSid,
            pumpSession = pumpSession,
            autoFetchEnabled = autoFetchEnabled,
            broadcastCallback = { item ->
                httpDebugApiService?.onHistoryLogInsertedCallback?.invoke(item)
                pumpCard.onRecord(item)
            },
            onHistoryRead = {
                HistoryReadTo(applicationContext).set(pumpSid, it)
                pumpCard.readHistory()
            },
        )
    }

    override fun createHistoryLogSyncWorker(requestSync: () -> Unit): PumpHistoryLogSyncWorker {
        return HistoryLogSyncWorker(requestSync = requestSync)
    }

    /** What the notification says while there is no link. */
    @Volatile private var linkState: LinkState? = null

    override fun onLinkState(state: LinkState) {
        linkState = state
        if (started && !isOver) night.linkChanges()
        mainHandler.post {
            if (isOver || !started) return@post
            showPumpNotification(Because.NEWS)
            lookAgain()
        }
    }

    override fun markConnectionTime() {
        currentPumpData.connectionTime = Instant.now()
        if (bolusLine.isConnected()) currentPumpData.run {
            // Connected again. What was heard before that may be hours old, and nothing of it is known to hold still.
            iobUnits = null
            cartridgeRemainingUnits = null
            batteryPercent = null
        }
    }

    /** The numbers of the notification at once. The next regular round is up to five minutes away. */
    override fun onPumpReady() {
        pumpTrouble.forget()
        sendPumpCommMessages(PumpMessageSerializer.toBulkBytes(listOf(
            CurrentBatteryRequestBuilder.create(PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()),
            ControlIQIOBRequest(),
            InsulinStatusRequest(),
            CurrentEGVGuiDataRequest(),
            HomeScreenMirrorRequest(),
            AlarmStatusRequest(),
            AlertStatusRequest(),
        )))
    }

    override fun showToast(text: String, duration: Int) {
        Toast.makeText(this, text, duration).show()
    }

    override fun getWearPrefs(): SharedPreferences? {
        return getSharedPreferences("WearX2", MODE_PRIVATE)
    }

    private var started = false
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Timber.i("CommService onStartCommand $intent $flags $startId")

        if (started) {
            Timber.w("CommService onStartCommand when already running, ignoring")
            if (!serviceStatusAcknowledged && serviceStatusReportsLeft == 0) {
                serviceStatusReportsLeft = SERVICE_STATUS_REPORTS
                serviceLooper?.let { Handler(it).post(serviceStatusTask) }
            }
            return START_STICKY
        }

        started = true

        cardTrial.start()
        updateNotification("Initializing...")
        if (isRefusedByAndroid) {
            // Without its permission the search would throw, and Android would only start this service again to fail again.
            Timber.w("CommService may not run, giving up until the app is opened")
            // The bell of the night does not come back with it.
            NightAlertKeeper.leaveToNotification(this)
            return START_NOT_STICKY
        }
        pumpCard.start()
        night.start()
        notices.start()

        Timber.i("CommService onStartCommand has pumpFinderCommHandler=${pumpFinderCommHandler} pumpCommHandler=${pumpCommHandler}")

        // For each start request, send a message to start a job and deliver the
        // start ID so we know which request we're stopping when we finish the job
        if (Prefs(applicationContext).pumpFinderServiceEnabled()) {
            Timber.i("Starting CommService in PumpFinder mode")
            sendInitPumpFinderComm()
        } else {
            val pairingCodeType = Prefs(applicationContext).pumpFinderPairingCodeType().orEmpty()
            val pairingCodeTypeEnum = if (!pairingCodeType.isEmpty())
                PairingCodeType.fromLabel(pairingCodeType)
            else
                PairingCodeType.SHORT_6CHAR
            val filterToMac = Prefs(applicationContext).pumpFinderPumpMac().orEmpty()
            Timber.i("Starting CommService in standard mode: filterToMac=$filterToMac pairingCodeType=$pairingCodeType")

            sendInitPumpComm(pairingCodeTypeEnum, filterToMac)
        }

        // If we get killed, after returning from here, restart
        return START_STICKY
    }

    /** Android did not let the service run in the foreground: "Nearby devices" was taken away, or it was no moment to start. */
    private var isRefusedByAndroid = false

    private fun startForegroundWrapped(id: Int, notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(id, notification, FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(id, notification)
            }
            true
        } catch (e: SecurityException) {
            Timber.e(e, "Unable to start foreground service: missing connectedDevice permissions")
            Toast.makeText(
                this,
                "ControlX2 needs Bluetooth permissions before starting the background service",
                Toast.LENGTH_LONG
            ).show()
            isRefusedByAndroid = true
            stopSelf()
            false
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException, from Android 12 on
            Timber.e(e, "Unable to start foreground service: not allowed at this moment")
            isRefusedByAndroid = true
            stopSelf()
            false
        }
    }


    override fun updateNotification(statusText: String?) {
        if (statusText != null) {
            currentPumpData.statusText = statusText
            mainHandler.post {
                bolusNotifier.refresh()
                if (bolusLine.isConnected()) PhoneBolus.lookForRunning()
            }
        }
        showPumpNotification(Because.ASKED)
    }

    /** The glucose of the notification, and when the notification has to be shown again only because time went by. */
    private val pumpCard by lazy {
        PumpCardKeeper(
            this, scope,
            rows = { types, since -> historyLogRepo.getItemsForTypesSince(Prefs(applicationContext).currentPumpSid(), types, since).first() },
            refresh = { onlyTime -> showPumpNotification(if (onlyTime) Because.TIME_WENT_BY else Because.NEWS) },
        )
    }
    /** An alarm of the pump, for the same notification. */
    private val pumpTrouble = PumpTrouble()
    /** How long insulin and battery last, for the opened notification. */
    private val pumpLasts by lazy {
        PumpLastsKeeper(
            scope, historyLogRepo,
            pumpSid = { Prefs(applicationContext).currentPumpSid() },
            isConnected = bolusLine::isConnected,
            isWatched = PumpLastsKeeper.screenIsOn(this),
            // Its answer follows the news of the pump, which have shown the notification already. It does not bring back one that was swiped away.
            refresh = { mainHandler.post { if (!isOver) showPumpNotification(Because.TIME_WENT_BY) } },
        )
    }
    /** The widget says what the notification says. */
    private val glucoseWidget by lazy { WidgetKeeper(this) { mainHandler.post { if (!isOver) showPumpNotification(Because.NEWS) } } }
    private var shownContent: PumpNotificationContent? = null

    /** "Data has stopped" and the note about Control-IQ's boluses, each with a switch. */
    private val notices by lazy {
        PhoneNoticeKeeper(
            this,
            isConnected = bolusLine::isConnected,
            // The pump has been silent although the link is up: the questions of the notification, which the next regular round would ask too.
            ask = {
                sendPumpCommMessages(PumpMessageSerializer.toBulkBytes(listOf(
                    TimeSinceResetRequest(), CurrentEGVGuiDataRequest(), CGMStatusRequest(),
                )))
            },
            contact = pumpContact,
            pumpIsTold = { night.hasToldOfThePump },
        )
    }

    /** When something was last heard of the pump, for both of the next. */
    private val pumpContact by lazy { PumpContact(Instant.now()) }

    /** The bedtime check, and the alarms for a pump that is off or insulin that is stopped. */
    private val night by lazy {
        NightAlertKeeper(
            this, pumpContact,
            isConnected = bolusLine::isConnected,
            ask = {
                sendPumpCommMessages(PumpMessageSerializer.toBulkBytes(listOf(
                    HomeScreenMirrorRequest(), CurrentBatteryRequestBuilder.create(PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()),
                    InsulinStatusRequest(), AlarmStatusRequest(), AlertStatusRequest(),
                )))
            },
            workOut = { done ->
                scope.launch(Dispatchers.Default) {
                    val ends = try {
                        nightEnds(pumpLasts.forecast())
                    } catch (e: RuntimeException) {
                        Timber.w(e, "how long insulin and battery last cannot be worked out for the night")
                        NightEnds()
                    }
                    if (!isOver) done(ends)
                }
            },
            trouble = pumpTrouble::now,
            onTold = { mainHandler.post { lookAtDataAgain() } },
        )
    }

    private fun lookAtDataAgain() {
        if (!isOver && started) notices.lookAgain()
    }

    /** The night first: what it tells, "Data has stopped" does not. */
    private fun lookAgain() {
        night.lookAgain()
        notices.lookAgain()
    }

    /** After an installation the notification is a plain one, until Android has shown that it can draw the card. */
    private val cardTrial by lazy {
        CardTrial(this, card = { pumpNotification(applicationContext, notificationContent(), asCard = true) }, onPassed = { showPumpNotification(Because.ASKED) })
    }

    private enum class Because { ASKED, NEWS, TIME_WENT_BY }

    /** Shows it again, unless it would only say the same. */
    @Synchronized
    private fun showPumpNotification(why: Because) {
        val content = notificationContent()
        glucoseWidget.onContent(content, onlyTime = why == Because.TIME_WENT_BY)
        if (why != Because.NEWS) Shade.tidy(applicationContext)
        if (why != Because.ASKED && (!started || content == shownContent)) return
        // Android lets the user swipe it away. Then it must not be back within the minute.
        if (why == Because.TIME_WENT_BY && getSystemService(NotificationManager::class.java)?.activeNotifications?.none { it.id == PUMP_NOTIFICATION_ID } == true) return
        if (startForegroundWrapped(PUMP_NOTIFICATION_ID, pumpNotification(applicationContext, content))) shownContent = content
    }

    /** The size of the text, or 12 and 24 hours. Light and dark Android does by itself. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (started) showPumpNotification(Because.ASKED)
    }

    /**
     * The app was swiped away. Only its pages are gone: the link to the pump goes on, and with it the notification, the watch and the way to stop
     * a bolus. The app used to end itself here and start anew, which dropped the pump each time and made the next opening a slow one.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Timber.i("CommService onTaskRemoved: the service goes on")
    }

    private data class DisplayablePumpData(
        var statusText: String = "Initializing...",
        var connectionTime: Instant? = null,
        var lastMessageTime: Instant? = null,
        var batteryPercent: Int? = null,
        var iobUnits: Double? = null,
        var cartridgeRemainingUnits: Int? = null,
    )

    private val currentPumpData: DisplayablePumpData = DisplayablePumpData()

    private fun getCurrentPumpDataJson(): String {
        return """{"statusText":"${currentPumpData.statusText}","connectionTime":"${currentPumpData.connectionTime}","lastMessageTime":"${currentPumpData.lastMessageTime}","batteryPercent":${currentPumpData.batteryPercent},"iobUnits":${currentPumpData.iobUnits},"cartridgeRemainingUnits":${currentPumpData.cartridgeRemainingUnits}}"""
    }

    override fun updateNotificationWithPumpData(message: com.jwoglom.pumpx2.pump.messages.Message) {
        pumpLasts.onMessage(message)
        if (pumpTrouble.onMessage(message)) pumpCard.refreshSoon()
        night.onMessage(message)
        notices.onMessage(message)
        var changed = false
        when (message) {
            is CurrentBatteryAbstractResponse -> {
                changed = currentPumpData.batteryPercent != message.batteryPercent
                currentPumpData.batteryPercent = message.batteryPercent
            }
            is ControlIQIOBResponse -> {
                changed = currentPumpData.iobUnits != InsulinUnit.from1000To1(message.pumpDisplayedIOB)
                currentPumpData.iobUnits = InsulinUnit.from1000To1(message.pumpDisplayedIOB)
            }
            is InsulinStatusResponse -> {
                changed = currentPumpData.cartridgeRemainingUnits != message.currentInsulinAmount
                currentPumpData.cartridgeRemainingUnits = message.currentInsulinAmount
            }
        }

        if (message is CurrentBatteryAbstractResponse || message is ControlIQIOBResponse || message is InsulinStatusResponse) {
            // Once they are old the notification says so, and that ends with an answer that brings the same numbers.
            val now = Instant.now()
            val isOld = currentPumpData.lastMessageTime?.isBefore(now.minusSeconds(60)) ?: true
            currentPumpData.lastMessageTime = now
            if (changed || isOld) pumpCard.refreshSoon()
        } else pumpCard.onMessage(message)
    }

    private fun sendInitPumpFinderComm() {
        pumpFinderCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.INIT_PUMP_FINDER_COMM.ordinal
            pumpFinderCommHandler?.sendMessage(msg)
        }
    }

    private fun sendStopPumpFinderComm() {
        pumpFinderCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.STOP_PUMP_FINDER_COMM.ordinal
            pumpFinderCommHandler?.sendMessage(msg)
        }
    }

    private fun sendCheckPumpFinderFoundPumps() {
        pumpFinderCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.CHECK_PUMP_FINDER_FOUND_PUMPS.ordinal
            pumpFinderCommHandler?.sendMessage(msg)
        }
    }

    private fun sendInitPumpComm(pairingCodeType: PairingCodeType, filterToBluetoothMac: String) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.INIT_PUMP_COMM.ordinal
            if (filterToBluetoothMac.length > 0) {
                msg.obj = "${pairingCodeType.label} $filterToBluetoothMac"
            } else {
                msg.obj = "${pairingCodeType.label}"
            }
            pumpCommHandler?.sendMessage(msg)
        }
    }
    
    /** Before another handler takes its place. Otherwise there would be two that try to reach the pump. */
    private fun endPumpComm() {
        pumpCommHandler?.stopHistoryLogSyncWorker()
        pumpCommHandler?.release()
        pumpCommHandler?.removeCallbacksAndMessages(null)
    }

    private fun sendCheckPumpConnected(isRepeated: Boolean) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.CHECK_PUMP_CONNECTED.ordinal
            msg.arg1 = if (isRepeated) 1 else 0
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private fun sendPumpPairingMessage() {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.SEND_PUMP_PAIRING_MESSAGE.ordinal
            pumpCommHandler?.sendMessage(msg)
        }
    }
    private fun sendPumpCommMessage(pumpMsgBytes: ByteArray) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.SEND_PUMP_COMMAND.ordinal
            msg.obj = pumpMsgBytes
            pumpCommHandler?.sendMessage(msg)
        }
    }
    override fun sendPumpCommMessages(pumpMsgBytes: ByteArray) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.SEND_PUMP_COMMANDS_BULK.ordinal
            msg.obj = pumpMsgBytes
            pumpCommHandler?.sendMessage(msg)
        }
    }
    private fun sendPumpCommDebugMessages(pumpMsgBytes: ByteArray) {
        try {
            val messages = PumpMessageSerializer.fromBulkBytes(pumpMsgBytes)
            synchronized(pumpCommState.debugPromptResponseCounts) {
                messages.forEach {
                    val key = Pair(it.characteristic, it.responseOpCode)
                    pumpCommState.debugPromptResponseCounts[key] = (pumpCommState.debugPromptResponseCounts[key] ?: 0) + 1
                }
            }
            Timber.i("Registered ${messages.size} debug-prompt request(s) for stream tagging")
        } catch (e: Exception) {
            Timber.w(e, "Failed to register debug-prompt requests")
        }
        sendPumpCommMessages(pumpMsgBytes)
    }
    private fun sendPumpCommMessagesBustCache(pumpMsgBytes: ByteArray) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.SEND_PUMP_COMMANDS_BUST_CACHE_BULK.ordinal
            msg.obj = pumpMsgBytes
            pumpCommHandler?.sendMessage(msg)
        }
    }
    private fun handleCachedCommandsRequest(rawBytes: ByteArray) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.CACHED_PUMP_COMMANDS_BULK.ordinal
            msg.obj = rawBytes
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private fun consumeDebugPromptResponse(characteristic: Characteristic, opCode: Byte): Boolean {
        return pumpCommState.consumeDebugPromptResponse(characteristic, opCode)
    }
    private fun sendPumpCommBolusMessage(initiateConfirmedBolusBytes: ByteArray) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.SEND_PUMP_COMMAND_BOLUS.ordinal
            msg.obj = initiateConfirmedBolusBytes
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private val handleWriteCharacteristicFailedCallback: (String) -> Unit = { uuid ->
        Timber.i("handleWriteCharacteristicFailedCallback($uuid)")
        // The log belongs to the whole process, and calls the service that set it up. A later one has to hear of it too.
        if (isOver) MessageBusFactory.createMessageBus(applicationContext)
            .sendMessage(MessagePaths.TO_SERVER_WRITE_CHARACTERISTIC_FAILED_CALLBACK, uuid.toByteArray(), MessageBusSender.COMM_SERVICE)
        else pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.WRITE_CHARACTERISTIC_FAILED_CALLBACK.ordinal
            msg.obj = uuid
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private fun handleDebugGetMessageCache() {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.DEBUG_GET_MESSAGE_CACHE.ordinal
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private fun handleDebugGetHistoryLogCache() {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.DEBUG_GET_HISTORYLOG_CACHE.ordinal
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private fun sendDebugWriteBtCharacteristic(jsonBlobBytes: ByteArray) {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.DEBUG_WRITE_BT_CHARACTERISTIC.ordinal
            msg.obj = jsonBlobBytes
            pumpCommHandler?.sendMessage(msg)
        }
    }

    private fun sendStopPumpComm() {
        pumpCommHandler?.obtainMessage()?.also { msg ->
            msg.what = CommServiceCodes.STOP_PUMP_COMM.ordinal
            pumpCommHandler?.sendMessage(msg)
        }
    }


    companion object {
        private const val PUMP_NOTIFICATION_ID = 1
        /** One every two seconds. */
        private const val SERVICE_STATUS_REPORTS = 30

        fun cancelAutoApproveStatic(context: Context?) {
            BolusManager.cancelAutoApproveStatic(context)
        }
    }

    private var isOver = false

    override fun onDestroy() {
        super.onDestroy()
        isOver = true
        bleChangeReceiver.stop()
        tandemAppReceiver.stop()
        PhoneBolus.stopServing(bolusLine)
        bolusNotifier.stop()
        pumpCard.stop()
        night.stop()
        notices.stop()
        glucoseWidget.stop()
        pumpLasts.stop()
        cardTrial.stop()
        unregisterAppReloadShutdownHook(appReloadShutdownHook)
        pumpCommHandler?.stopHistoryLogSyncWorker()
        scope.cancel()
        // The bus belongs to the whole process. The activity and the next service in this process go on using it.
        if (::messageBus.isInitialized) messageBus.removeMessageListener(messageListener)
        httpDebugApiService?.stop()
        // Otherwise this service would go on telling the pages every few seconds how it is doing.
        pumpCommHandler?.release()
        serviceLooper?.quitSafely()
    }

    private fun notificationContent(): PumpNotificationContent {
        val connected = bolusLine.isConnected()
        val numbers = PumpNumbers(currentPumpData.iobUnits, currentPumpData.cartridgeRemainingUnits, currentPumpData.batteryPercent)
        return pumpNotificationContent(
            applicationContext, connected, numbers, link = linkState,
            // Next to numbers this is their age, and connecting does not make them any younger.
            lastHeard = if (connected && numbers != PumpNumbers()) currentPumpData.lastMessageTime
            else listOfNotNull(currentPumpData.lastMessageTime, currentPumpData.connectionTime).maxOrNull(),
            glucose = pumpCard.glucose(), chart = pumpCard.chart(), lasts = pumpLasts.lasts(), trouble = pumpTrouble.now(),
        )
    }

    private fun prefs(context: Context): SharedPreferences? {
        return context.getSharedPreferences("WearX2", MODE_PRIVATE)
    }

}
