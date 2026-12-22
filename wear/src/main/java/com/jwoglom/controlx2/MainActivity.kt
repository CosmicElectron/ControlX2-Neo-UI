package com.jwoglom.controlx2

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.wearable.Wearable
import com.jwoglom.controlx2.messaging.WearHybridMessageBus
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.WearApp
import com.jwoglom.controlx2.presentation.navigation.PumpSetupStage
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.pump.pairing.PairingCodeEntry
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.presentation.ui.resetBolusDataStoreState
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.util.triggerAppReload
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.PumpQualifyingEventsSerializer
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.util.setupTimber
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.controlx2.shared.util.shortTime
import com.jwoglom.controlx2.shared.util.shortTimeAgo
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.controlx2.util.UpdateComplication
import com.jwoglom.controlx2.util.WearX2Complication
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse.SessionState
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse.TransmitterBatteryStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse.UserModeType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.ApControlStateIcon
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.BasalStatusIcon
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.CGMAlertIcon
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.qualifyingEvent.QualifyingEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

var dataStore = DataStore()
val LocalDataStore = compositionLocalOf { dataStore }

// CompositionLocal for the watch's HistoryLog repo. Provided by `MainActivity`
// so screens don't each construct their own `HistoryLogRepo(dao)` around the
// singleton Room database.
val LocalHistoryLogRepo = compositionLocalOf<com.jwoglom.controlx2.db.historylog.HistoryLogRepo> {
    error("LocalHistoryLogRepo not provided")
}

class MainActivity : ComponentActivity() {

    internal lateinit var navController: NavHostController
    private lateinit var messageBus: MessageBus
    private lateinit var messageListener: MessageListener

    /** Where to go once the pump is there. The home page, except when the app was opened to give a bolus. */
    private var initialRoute: String = Screen.Landing.route
    private var askedAtMs = 0L
    private var heardAtMs = 0L
    private val uiScope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val historyLogDb by lazy { HistoryLogDatabase.getDatabase(this) }
    private val historyLogRepo by lazy { HistoryLogRepo(historyLogDb.historyLogDao()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setTheme(R.style.MainTheme) // clean up from splash screen icon
        setupTimber("WA", context = this)

        initialRoute = intent?.getStringExtra("route") ?: Screen.Landing.route

        Timber.i("activity onCreate initialRoute=$initialRoute savedInstanceState=$savedInstanceState")

        // Seed dataStore.currentPumpSid from the persisted pref so screens that
        // observe it get the right initial value across process restarts.
        dataStore.currentPumpSid.value = WearPrefs(this).currentPumpSid()
        // The phone sends the unit only when the pump connects, which may have been hours ago. Without the one kept here,
        // a mmol/L user sees mg/dL.
        StatePrefs(this).let { kept ->
            if (dataStore.glucoseUnitPreference.value == null) kept.knownGlucoseUnit?.let { dataStore.glucoseUnitPreference.value = it }
            if (dataStore.pumpModel.value == null) dataStore.pumpModel.value = kept.pumpModel
        }

        setContent {
            navController = rememberSwipeDismissableNavController()

            val sendPumpCommands: (SendType, List<Message>) -> Unit = { type, msg ->
                this.sendPumpCommands(type, msg)
            }

            val sendPhoneConnectionCheck: () -> Unit = {
                this.askWhetherConnected("phone_connection_check")
            }

            val sendPhoneBolusRequest: (Int, BolusParameters, BolusCalcUnits, BolusCalcDataSnapshotResponse, TimeSinceResetResponse) -> Unit = { bolusId, params, unitBreakdown, dataSnapshot, timeSinceReset ->
                val numUnits = InsulinUnit.from1To1000(params.units)
                val numCarbs = params.carbsGrams
                val bgValue = params.glucoseMgdl

                val bolusTypes = mutableListOf(BolusDeliveryHistoryLog.BolusType.FOOD2)

                val foodVolume = InsulinUnit.from1To1000(unitBreakdown.fromCarbs)
                if (foodVolume > 0) {
                    bolusTypes.add(BolusDeliveryHistoryLog.BolusType.FOOD1)
                }

                var corrVolume = InsulinUnit.from1To1000(unitBreakdown.fromBG) + InsulinUnit.from1To1000(unitBreakdown.fromIOB)
                if (corrVolume > 0) {
                    bolusTypes.add(BolusDeliveryHistoryLog.BolusType.CORRECTION)
                } else {
                    corrVolume = 0 // negative correction volume is not passed through
                }

                val preCommands: MutableList<Message> = mutableListOf()
                if (bgValue > 0 && timeSinceReset.pumpTimeSecondsSinceReset > 0) {
                    val autopopBg = when {
                        !dataSnapshot.isAutopopAllowed -> false
                        dataSnapshot.correctionFactor == 0 -> false
                        bgValue != dataSnapshot.correctionFactor -> false
                        else -> true
                    }
                    val remoteBgRequest = RemoteBgEntryRequest(
                        bgValue,
                        false, // useForCgmCalibration
                        autopopBg,
                        timeSinceReset.pumpTimeSecondsSinceReset,
                        bolusId
                    )
                    Timber.i("sendPhoneBolusRequest: sending remoteBgRequest=$remoteBgRequest")
                    preCommands.add(remoteBgRequest)
                }

                if (numCarbs > 0 && timeSinceReset.pumpTimeSecondsSinceReset > 0) {
                    val remoteCarbRequest = RemoteCarbEntryRequest(
                        numCarbs,
                        timeSinceReset.pumpTimeSecondsSinceReset,
                        bolusId
                    )
                    Timber.i("sendPhoneBolusRequest: sending remoteCarbRequest=$remoteCarbRequest")
                    preCommands.add(remoteCarbRequest)
                }

                if (preCommands.isNotEmpty()) {
                    this.sendPumpCommands(SendType.STANDARD, preCommands)
                }

                val iobUnits = dataSnapshot.iob
                val bolusRequest = InitiateBolusRequest(
                    numUnits,
                    bolusId,
                    BolusDeliveryHistoryLog.BolusType.toBitmask(*bolusTypes.toTypedArray()),
                    foodVolume,
                    corrVolume,
                    numCarbs,
                    bgValue,
                    iobUnits
                )

                Timber.i("sendPhoneBolusRequest: numUnits=$numUnits numCarbs=$numCarbs bgValue=$bgValue foodVolume=$foodVolume corrVolume=$corrVolume iobUnits=$iobUnits: bolusRequest=$bolusRequest preCommands=$preCommands")
                this.sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR, PumpMessageSerializer.toBytes(bolusRequest))
            }

            val sendPhoneBolusCancel: () -> Unit = {
                this.sendMessage(MessagePaths.TO_SERVER_BOLUS_CANCEL, "".toByteArray())
            }

            val sendPhoneOpenActivity: () -> Unit = {
                val nodeClient = Wearable.getNodeClient(this)
                val phoneIntent = Intent(Intent.ACTION_VIEW)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .setData(Uri.parse("com_jwoglom_controlx2://controlx2/"))
                nodeClient.connectedNodes
                    .addOnSuccessListener { nodes ->
                        Timber.d("wear openActivity nodes: ${nodes}")
                        nodes.forEach { node ->
                            RemoteActivityHelper(this)
                                .startRemoteActivity(
                                    targetIntent = phoneIntent,
                                    targetNodeId = node.id
                                )
                        }
                    }
            }

            val sendPhoneOpenTconnect: () -> Unit = {
                val helper = RemoteActivityHelper(application, Dispatchers.IO.asExecutor())
                helper.startRemoteActivity(Intent("com.tandemdiabetes.tconnect"))
            }

            val sendPhoneCommand: (String) -> Unit = {cmd ->
                this.sendMessage("${MessagePaths.PREFIX_TO_SERVER}$cmd", "".toByteArray())
            }

            CompositionLocalProvider(LocalHistoryLogRepo provides historyLogRepo) {
                WearApp(
                    navController = navController,
                    sendPumpCommands = sendPumpCommands,
                    sendPhoneConnectionCheck = sendPhoneConnectionCheck,
                    sendPhoneBolusRequest = sendPhoneBolusRequest,
                    sendPhoneBolusCancel = sendPhoneBolusCancel,
                    sendPhoneCommand = sendPhoneCommand,
                    sendPhoneOpenActivity = sendPhoneOpenActivity,
                )
            }
        }

        messageBus = WearHybridMessageBus(
            context = this,
            deviceRole = StatePrefs(this).deviceRole(),
            identity = MessageBusSender.MOBILE_UI,
        )
        messageListener = object : MessageListener {
            override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
                handleMessage(path, data, sourceNodeId)
            }
        }
        messageBus.addMessageListener(messageListener)

        when (StatePrefs(this).deviceRole()) {
            DeviceRole.PUMP_HOST -> startWearPumpCommService()
            DeviceRole.CLIENT -> startPhoneCommService()
        }
        onConnected(savedInstanceState)
    }

    private fun startPhoneCommService() {
        Timber.i("starting PhoneCommService (client mode)")
        val intent = Intent(applicationContext, PhoneCommService::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            applicationContext.startForegroundService(intent)
        } else {
            applicationContext.startService(intent)
        }
        applicationContext.bindService(intent, commServiceConnection, BIND_AUTO_CREATE)
    }

    private fun startWearPumpCommService() {
        Timber.i("starting WearPumpCommService (pump-host mode)")
        val intent = Intent(applicationContext, WearPumpCommService::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            applicationContext.startForegroundService(intent)
        } else {
            applicationContext.startService(intent)
        }
        applicationContext.bindService(intent, commServiceConnection, BIND_AUTO_CREATE)
    }

    private val commServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            //retrieve an instance of the service here from the IBinder returned
            //from the onBind method to communicate with
            Timber.i("PhoneCommService onServiceConnected")
        }

        override fun onServiceDisconnected(name: ComponentName) {
            Timber.i("PhoneCommService onServiceDisconnected")
        }
    }

    override fun onResume() {
        super.onResume()
        askWhetherConnected("onResume")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val asked = intent.getStringExtra("route")
        Timber.i("activity onNewIntent asked: $asked")
        if (inWaitingState()) {
            initialRoute = asked ?: Screen.Landing.route
            return
        }
        when (afterNewIntent(asked, navController.currentDestination?.route)) {
            NewIntentStep.STAY -> {}
            NewIntentStep.OPEN_BOLUS -> openBolusFromOutside()
            NewIntentStep.OPEN_ROUTE -> navController.navigateClearBackStack(asked!!)
        }
    }

    /** From the watch face or the bolus icon. A pump reply left over from an earlier bolus must not end up in this one. */
    private fun openBolusFromOutside() {
        resetBolusDataStoreState(dataStore)
        navController.navigateClearBackStack(Screen.Landing.route)
        navController.navigate(Screen.Bolus.route)
    }

    /** The pump is there: from a waiting screen to where the user wanted to go. */
    private fun leaveWaiting() {
        val to = initialRoute
        initialRoute = Screen.Landing.route
        when (to) {
            Screen.Landing.route -> navController.navigateClearBackStack(to)
            Screen.Bolus.route -> openBolusFromOutside()
            else -> {
                navController.navigateClearBackStack(Screen.Landing.route)
                navController.navigate(to)
            }
        }
    }

    fun onConnected(bundle: Bundle?) {
        Timber.i("wear onConnected: $bundle")
        sendMessage(MessagePaths.TO_SERVER_CONNECTED, "wear_launched".toByteArray())
        askWhetherConnected("onConnected")
    }

    /**
     * Asks for the state of the link. The answer is one of the pump-connected, pump-disconnected and pump-not-connected
     * messages. When not even one of those comes, the phone itself is out of reach, and everything on screen is old.
     */
    private fun askWhetherConnected(why: String) {
        askedAtMs = SystemClock.elapsedRealtime()
        sendMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED, why.toByteArray())
        uiScope.launch {
            val asked = askedAtMs
            kotlinx.coroutines.delay(PHONE_ANSWER_MS)
            if (heardAtMs < asked && dataStore.phoneAnswers.value != false) dataStore.phoneAnswers.value = false
        }
    }

    override fun onDestroy() {
        if (::messageBus.isInitialized && ::messageListener.isInitialized) {
            messageBus.removeMessageListener(messageListener)
        }
        uiScope.cancel()
        super.onDestroy()
    }

    private fun sendPumpCommand(msg: Message) {
        sendMessage(MessagePaths.TO_PUMP_COMMAND, PumpMessageSerializer.toBytes(msg))
    }

    private fun sendPumpCommands(type: SendType, msgs: List<Message>) {
        sendMessage("${MessagePaths.PREFIX_TO_PUMP}${type.slug}", PumpMessageSerializer.toBulkBytes(msgs))
    }

    private fun sendMessage(path: String, message: ByteArray) {
        Timber.i("wear sendMessage: $path ${String(message)}")
        messageBus.sendMessage(path, message, MessageBusSender.MOBILE_UI)
    }

    private fun inWaitingState(): Boolean {
        return when (navController.currentDestination?.route) {
            Screen.WaitingForPhone.route,
            Screen.WaitingToFindPump.route,
            Screen.ConnectingToPump.route,
            Screen.PairingToPump.route,
            Screen.MissingPairingCode.route,
            Screen.PumpDisconnectedReconnecting.route,
            Screen.PumpFinderSelect.route,
            Screen.PairingCodeEntry.route,
            Screen.PairingUnsupportedOnWatch.route -> true
            else -> false
        }
    }

    private fun onPumpMessageReceived(message: Message, cached: Boolean) {
        if (!cached) {
            PumpAnswers.deliver(message)
            StatePrefs(applicationContext).remember(message)
        }
        if (IDPManager.isIDPManagerResponse(message)) {
            synchronized(dataStore.idpManager) {
                // processMessage returns an instance of itself: ensures that watchers get the updated values
                val isComplete = dataStore.idpManager.value?.isComplete == true
                dataStore.idpManager.value = (dataStore.idpManager.value ?: IDPManager()).processMessage(message)
                // re-create self when complete to trigger state update via object change
                if (isComplete != dataStore.idpManager.value?.isComplete) {
                    dataStore.idpManager.value = IDPManager(dataStore.idpManager.value)
                }
            }
        }
        if (NotificationBundle.isNotificationResponse(message)) {
            synchronized(dataStore.notificationBundle) {
                val updated = (dataStore.notificationBundle.value ?: NotificationBundle()).add(message)
                // Re-create the bundle to trigger LiveData state-change observers; mirrors mobile MainActivity.kt:820-825.
                dataStore.notificationBundle.value = NotificationBundle(updated)
            }
        }
        when (message) {
            is CurrentBatteryAbstractResponse -> {
                dataStore.batteryPercent.value = message.batteryPercent
            }
            is ControlIQIOBResponse -> {
                dataStore.iobUnits.value = InsulinUnit.from1000To1(message.pumpDisplayedIOB)
            }
            is ControlIQInfoAbstractResponse -> {
                dataStore.controlIQMode.value = when (message.currentUserModeType) {
                    UserModeType.STANDARD -> UserMode.NONE
                    UserModeType.SLEEP -> UserMode.SLEEP
                    UserModeType.EXERCISE -> UserMode.EXERCISE
                    else -> UserMode.UNKNOWN
                }
            }
            is InsulinStatusResponse -> {
                dataStore.cartridgeRemainingUnits.value = message.currentInsulinAmount
            }
            is LastBolusStatusAbstractResponse -> {
                // No bolus yet: the pump sends time zero.
                dataStore.lastBolusStatus.value = if (message.timestamp > 0)
                    "${twoDecimalPlaces1000Unit(message.deliveredVolume)}u at ${shortTime(pumpTimeToLocalTz(message.timestampInstant))}"
                else null
                dataStore.lastBolus.value = message
                dataStore.lastBolusStatusResponse.value = message
            }
            is HomeScreenMirrorResponse -> {
                dataStore.controlIQStatus.value = when (message.apControlStateIcon) {
                    ApControlStateIcon.STATE_GRAY -> "On"
                    ApControlStateIcon.STATE_GRAY_RED_BIQ_CIQ_BASAL_SUSPENDED -> "Suspended"
                    ApControlStateIcon.STATE_GRAY_BLUE_CIQ_INCREASE_BASAL -> "Increase"
                    ApControlStateIcon.STATE_GRAY_ORANGE_CIQ_ATTENUATION_BASAL -> "Reduced"
                    else -> "CIQ Off"
                }
                dataStore.cgmStatusText.value = when (message.cgmAlertIcon) {
                    CGMAlertIcon.STARTUP_1, CGMAlertIcon.STARTUP_2, CGMAlertIcon.STARTUP_3, CGMAlertIcon.STARTUP_4 -> "Starting up"
                    CGMAlertIcon.CALIBRATE, CGMAlertIcon.STARTUP_CALIBRATE, CGMAlertIcon.CHECKMARK_BLOOD_DROP -> "Calibration Needed"
                    CGMAlertIcon.ERROR_HIGH_WEDGE, CGMAlertIcon.ERROR_LOW_WEDGE -> "Error"
                    CGMAlertIcon.REPLACE_SENSOR -> "Replace Sensor"
                    CGMAlertIcon.REPLACE_TRANSMITTER -> "Replace Transmitter"
                    CGMAlertIcon.OUT_OF_RANGE -> "Out Of Range"
                    CGMAlertIcon.FAILED_SENSOR -> "Sensor Failed"
                    CGMAlertIcon.TRIPLE_DASHES -> "---"
                    else -> ""
                }
                dataStore.cgmHighLowState.value = when (message.cgmAlertIcon) {
                    CGMAlertIcon.LOW -> "LOW"
                    CGMAlertIcon.HIGH -> "HIGH"
                    else -> "IN_RANGE"
                }
                dataStore.cgmDeltaArrow.value = message.cgmTrendIcon.arrow()
                dataStore.basalStatus.value = when (message.basalStatusIcon) {
                    BasalStatusIcon.BASAL -> BasalStatus.ON
                    BasalStatusIcon.ZERO_BASAL -> BasalStatus.ZERO
                    BasalStatusIcon.TEMP_RATE -> BasalStatus.TEMP_RATE
                    BasalStatusIcon.ZERO_TEMP_RATE -> BasalStatus.ZERO_TEMP_RATE
                    BasalStatusIcon.SUSPEND -> BasalStatus.PUMP_SUSPENDED
                    BasalStatusIcon.HYPO_SUSPEND_BASAL_IQ -> BasalStatus.BASALIQ_SUSPENDED
                    BasalStatusIcon.INCREASE_BASAL -> BasalStatus.CONTROLIQ_INCREASED
                    BasalStatusIcon.ATTENUATED_BASAL -> BasalStatus.CONTROLIQ_REDUCED
                    else -> BasalStatus.UNKNOWN
                }
                dataStore.cartridgeRemainingEstimate.value = message.remainingInsulinPlusIcon
            }
            is CurrentBasalStatusResponse -> {
                dataStore.basalRate.value = "${twoDecimalPlaces1000Unit(message.currentBasalRate)}u"
            }
            is TempRateResponse -> {
                dataStore.tempRateActive.value = message.active
                dataStore.tempRateDetails.value = message
            }
            is CGMStatusResponse -> {
                dataStore.cgmSessionState.value = when (message.sessionState) {
                    SessionState.SESSION_ACTIVE -> "Active"
                    SessionState.SESSION_STOPPED -> "Stopped"
                    SessionState.SESSION_START_PENDING -> "Starting"
                    SessionState.SESSION_STOP_PENDING -> "Stopping"
                    else -> "Unknown"
                }
                dataStore.cgmSensorStarted.value = message.sensorStartedTimestamp.takeIf { it > 0 }?.let {
                    pumpTimeToLocalTz(message.sensorStartedTimestampInstant)
                }
                dataStore.cgmSessionExpireRelative.value = when (message.sessionState) {
                    SessionState.SESSION_ACTIVE -> shortTimeAgo(
                        pumpTimeToLocalTz(message.sensorStartedTimestampInstant)
                            .plus(10, ChronoUnit.DAYS),
                        suffix = "left")
                    else -> ""
                }
                dataStore.cgmSessionExpireExact.value = when (message.sessionState) {
                    SessionState.SESSION_ACTIVE -> shortTime(
                        pumpTimeToLocalTz(message.sensorStartedTimestampInstant)
                            .plus(10, ChronoUnit.DAYS))
                    else -> ""
                }
                dataStore.cgmTransmitterStatus.value = when (message.transmitterBatteryStatus) {
                    TransmitterBatteryStatus.ERROR -> "Error"
                    TransmitterBatteryStatus.EXPIRED -> "Expired"
                    TransmitterBatteryStatus.OK -> "OK"
                    TransmitterBatteryStatus.OUT_OF_RANGE -> "OOR"
                    else -> "Unknown"
                }
            }
            is CurrentEGVGuiDataResponse -> {
                // Time and state first: whoever watches the number must find them in place.
                dataStore.cgmReadingTime.value = message.bgReadingTimestampSeconds.takeIf { it > 0 }?.let {
                    pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(it))
                }
                dataStore.cgmReadingStatus.value = message.egvStatus
                dataStore.cgmReading.value = message.cgmReading
                dataStore.cgmDelta.value = message.trendRate
                UpdateComplication(applicationContext, WearX2Complication.CGM_READING)
            }
            is BolusCalcDataSnapshotResponse -> {
                dataStore.bolusCalcDataSnapshot.value = message
                dataStore.maxCarbAmount.value = (InsulinUnit.from1000To1(message.maxBolusAmount.toLong()) * InsulinUnit.from1000To1(message.carbRatio)).roundToInt()
            }
            is LastBGResponse -> {
                dataStore.bolusCalcLastBG.value = message
            }
            is GlobalMaxBolusSettingsResponse -> {
                dataStore.maxBolusAmount.value = InsulinUnit.from1000To1(message.maxBolus.toLong())
            }
            is BolusPermissionResponse -> {
                dataStore.bolusPermissionResponse.value = message
            }
            is RemoteCarbEntryResponse -> {
                dataStore.bolusCarbEntryResponse.value = message
            }
            is InitiateBolusResponse -> {
                dataStore.bolusInitiateResponse.value = message
            }
            is CancelBolusResponse -> {
                if (dataStore.bolusCancelResponse.value == null || message.wasCancelled()) {
                    dataStore.bolusCancelResponse.value = message
                } else {
                    Timber.w("skipping population of bolusCancelResponse: $message because a successful cancellation already existed in the state: ${dataStore.bolusCancelResponse.value}");
                }
            }
            is CurrentBolusStatusResponse -> {
                dataStore.bolusCurrentResponse.value = message
            }
            is TimeSinceResetResponse -> {
                dataStore.timeSinceResetResponse.value = message
            }
        }
    }

    private fun onPumpQualifyingEventReceived(events: Set<QualifyingEvent>) {
        events.forEach { event ->
            when (event) {
                else -> {}
            }
        }
    }

    private fun handleMessage(path: String, data: ByteArray, sourceNodeId: String) {
        Timber.d("wear handleMessage: $path")
        heardAtMs = SystemClock.elapsedRealtime()
        if (dataStore.phoneAnswers.value != true) dataStore.phoneAnswers.value = true
        when (path) {
            MessagePaths.TO_CLIENT_CONNECTED -> {
                if (inWaitingState()) {
                    runOnUiThread {
                        navController.navigateClearBackStack(Screen.WaitingToFindPump.route)
                    }
                    askWhetherConnected("on-phone-connected")
                }
                dataStore.connectionStatus.value = "Waiting to find pump"
            }
            MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD -> {
                dataStore.bolusMinNotifyThreshold.value = String(data).toDoubleOrNull()
            }
            MessagePaths.TO_CLIENT_WEAR_AUTO_APPROVE_TIMEOUT -> {
                dataStore.wearAutoApproveTimeout.value = String(data).toIntOrNull() ?: 0
            }
            MessagePaths.TO_CLIENT_GLUCOSE_UNIT -> {
                val unitName = String(data)
                val unit = com.jwoglom.controlx2.shared.enums.GlucoseUnit.fromName(unitName)
                if (unit != null) {
                    dataStore.glucoseUnitPreference.value = unit
                    com.jwoglom.controlx2.util.StatePrefs(applicationContext).glucoseUnit = unit
                    com.jwoglom.controlx2.util.UpdateComplication(this, com.jwoglom.controlx2.util.WearX2Complication.CGM_READING)
                }
            }
            MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS -> {
                uiScope.launch {
                    if (inWaitingState()) {
                        Timber.e("in invalid state for initiate-confirmed-bolus")
                        navController.navigate(Screen.BolusBlocked.route)
                        return@launch
                    }

                    if (navController.currentDestination?.route != Screen.Bolus.route) {
                        Timber.e("in non-bolus state for initiate-confirmed-bolus")
                        navController.navigate(Screen.BolusBlocked.route)
                        return@launch
                    }

                    val dataStoreUnits = dataStore.bolusFinalParameters.value?.units
                    val initiateBolusRequest = withContext(Dispatchers.Default) {
                        val confirmedBolus = InitiateConfirmedBolusSerializer.fromBytes("IGNORED_BY_WEAR", data)
                        confirmedBolus.right as InitiateBolusRequest
                    }

                    if (initiateBolusRequest.totalVolume != InsulinUnit.from1To1000(dataStoreUnits)) {
                        Timber.e("blocked bolus with different volume amount $initiateBolusRequest vs $dataStoreUnits")
                        navController.navigate(Screen.BolusBlocked.route)
                        return@launch
                    }

                    Timber.i("sending initiate-confirmed-bolus from wearable to phone")
                    sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, data)
                }
            }
            MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE -> {
                Timber.w("blocked bolus signature")
                runOnUiThread {
                    navController.navigate(Screen.BolusBlocked.route)
                }
            }
            MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED -> {
                Timber.w("bolus not enabled")
                runOnUiThread {
                    navController.navigate(Screen.BolusNotEnabled.route)
                }
            }
            MessagePaths.TO_CLIENT_BOLUS_REJECTED -> {
                Timber.w("bolus rejected")
                runOnUiThread {
                    resetBolusDataStoreState(dataStore)
                    navController.navigate(Screen.BolusRejectedOnPhone.route)
                }
            }
            MessagePaths.FROM_PUMP_PUMP_MODEL -> {
                KnownDeviceModel.values().firstOrNull { it.name == String(data) }?.let(::rememberPumpModel)
                if (inWaitingState()) {
                    runOnUiThread {
                        navController.navigateClearBackStack(Screen.ConnectingToPump.route)
                    }
                    askWhetherConnected("on-pump-model")
                }
                // It may also come after the connection stands. Then there is nothing to say.
                if (dataStore.pumpConnected.value != true) dataStore.connectionStatus.value = "Connecting to pump"
            }
            MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE -> {
                if (inWaitingState()) {
                    runOnUiThread {
                        navController.navigateClearBackStack(Screen.PairingToPump.route)
                    }
                    askWhetherConnected("on-entered-pairing-code")
                }
                dataStore.connectionStatus.value = "Pairing to pump"
            }
            MessagePaths.FROM_PUMP_MISSING_PAIRING_CODE -> {
                if (StatePrefs(applicationContext).deviceRole() == DeviceRole.PUMP_HOST) {
                    val codeType = dataStore.setupPairingCodeType.value ?: PairingCodeType.SHORT_6CHAR
                    if (codeType == PairingCodeType.LONG_16CHAR) {
                        dataStore.pumpSetupStage.value = PumpSetupStage.PAIRING_UNSUPPORTED
                        runOnUiThread {
                            navController.navigateClearBackStack(Screen.PairingUnsupportedOnWatch.route)
                        }
                    } else {
                        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE
                        runOnUiThread {
                            if (navController.currentDestination?.route != Screen.PairingCodeEntry.route) {
                                navController.navigateClearBackStack(Screen.PairingCodeEntry.route)
                            }
                        }
                    }
                } else {
                    // CLIENT role: defer to the phone, show waiting screen.
                    if (inWaitingState()) {
                        runOnUiThread {
                            navController.navigateClearBackStack(Screen.MissingPairingCode.route)
                        }
                        askWhetherConnected("on-missing-pairing-code")
                    }
                    dataStore.connectionStatus.value = "Missing pairing code"
                }
            }
            MessagePaths.FROM_PUMP_PUMP_CONNECTED -> {
                if (inWaitingState()) {
                    runOnUiThread {
                        setTurnScreenOn(true)
                        leaveWaiting()
                    }
                }
                determinePumpModel(String(data))?.let(::rememberPumpModel)
                dataStore.connectionStatus.value = ""
                dataStore.pumpConnected.value = true
                dataStore.pumpLastConnectionTimestamp.value = Instant.now()
            }
            MessagePaths.FROM_PUMP_PUMP_DISCONNECTED -> {
                if (inWaitingState()) {
                    runOnUiThread {
                        navController.navigateClearBackStack(Screen.PumpDisconnectedReconnecting.route)
                    }
                } else {
                    if (dataStore.connectionStatus.value == "") {
                        runOnUiThread {
                            Toast.makeText(applicationContext, "Pump disconnected", Toast.LENGTH_SHORT)
                                .show()
                        }
                    }
                }
                dataStore.connectionStatus.value = "Reconnecting"
                dataStore.pumpConnected.value = false
            }
            MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED -> {
                // The answer to a connection check while the pump is away. So the phone is there, and the pump is not.
                if (navController.currentDestination?.route == Screen.WaitingForPhone.route) {
                    navController.navigateClearBackStack(Screen.PumpDisconnectedReconnecting.route)
                }
                if (dataStore.connectionStatus.value.isNullOrEmpty()) dataStore.connectionStatus.value = "Reconnecting"
                dataStore.pumpConnected.value = false
            }
            MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR -> {
                // Payload is a JSON-encoded ErrorPresentation — show only the headline on watch.
                val payload = String(data)
                val text = try {
                    val error = com.jwoglom.controlx2.pump.ErrorPresentation.fromJson(payload)
                    // The pump's no to a request that is on the screen right now is told there.
                    if (PumpAnswers.deliver(error)) return
                    error.headline
                } catch (e: Exception) {
                    payload
                }
                dataStore.connectionStatus.value = "Error: $text"
            }
            MessagePaths.FROM_PUMP_RECEIVE_QUALIFYING_EVENT -> {
                uiScope.launch {
                    val pumpEvents = withContext(Dispatchers.Default) {
                        PumpQualifyingEventsSerializer.fromBytes(data)
                    }
                    onPumpQualifyingEventReceived(pumpEvents)
                }
            }
            MessagePaths.FROM_PUMP_RECEIVE_MESSAGE -> {
                dataStore.pumpLastMessageTimestamp.value = Instant.now()
                uiScope.launch {
                    if (inWaitingState()) leaveWaiting()
                    val pumpMessage = withContext(Dispatchers.Default) {
                        PumpMessageSerializer.fromBytes(data)
                    }
                    onPumpMessageReceived(pumpMessage, false)
                }
            }
            MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE -> {
                dataStore.pumpLastMessageTimestamp.value = Instant.now()
                uiScope.launch {
                    if (inWaitingState()) leaveWaiting()
                    val pumpMessage = withContext(Dispatchers.Default) {
                        PumpMessageSerializer.fromBytes(data)
                    }
                    onPumpMessageReceived(pumpMessage, true)
                }
            }

            // --- Watch-as-pump-host pairing flow (DeviceRole.PUMP_HOST only) ---

            MessagePaths.FROM_PUMP_PUMP_FINDER_FOUND_PUMPS -> {
                if (StatePrefs(applicationContext).deviceRole() == DeviceRole.PUMP_HOST) {
                    val pumps = String(data).split(";")
                        .filter { it.isNotBlank() }
                        .map { Pair(it.substringBefore("="), it.substringAfter("=")) }
                    dataStore.pumpFinderPumps.value = pumps
                    if (dataStore.pumpSetupStage.value != PumpSetupStage.PUMP_FINDER_SELECT_PUMP) {
                        dataStore.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SELECT_PUMP
                    }
                    runOnUiThread {
                        if (navController.currentDestination?.route != Screen.PumpFinderSelect.route) {
                            navController.navigateClearBackStack(Screen.PumpFinderSelect.route)
                        }
                    }
                }
            }

            MessagePaths.FROM_PUMP_PUMP_FINDER_PUMP_DISCOVERED -> {
                if (StatePrefs(applicationContext).deviceRole() == DeviceRole.PUMP_HOST) {
                    val payload = String(data)
                    val discoveredKey = payload.substringBefore(";;")
                    val discoveredName = discoveredKey.substringBefore("=")
                    val readyStateRaw = payload.substringAfter(";;", "UNKNOWN")
                    val readyState = try {
                        PumpReadyState.valueOf(readyStateRaw)
                    } catch (_: IllegalArgumentException) {
                        PumpReadyState.UNKNOWN
                    }
                    if (dataStore.setupDeviceName.value == null || dataStore.setupDeviceName.value == discoveredName) {
                        dataStore.setupDeviceName.value = discoveredName
                        dataStore.pumpReadyState.value = readyState
                    }
                }
            }

            MessagePaths.FROM_PUMP_INVALID_PAIRING_CODE -> {
                if (StatePrefs(applicationContext).deviceRole() == DeviceRole.PUMP_HOST) {
                    Timber.w("watch pump-host: invalid pairing code, prompting re-entry")
                    com.jwoglom.pumpx2.pump.PumpState.setPairingCode(applicationContext, "")
                    dataStore.pumpPairingError.value = "Invalid code, try again"
                    dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE
                    sendMessage(MessagePaths.TO_SERVER_STOP_COMM, "invalid_pairing_code".toByteArray())
                    runOnUiThread {
                        navController.navigateClearBackStack(Screen.PairingCodeEntry.route)
                    }
                }
            }

            MessagePaths.FROM_PUMP_PUMP_BONDED_NEEDS_MANUAL_UNBOND -> {
                if (StatePrefs(applicationContext).deviceRole() == DeviceRole.PUMP_HOST) {
                    // Payload is "name=mac". Surface the name so the UI can
                    // name the pump the user needs to unpair.
                    val payload = String(data)
                    val name = payload.substringBefore("=", missingDelimiterValue = "")
                    if (name.isNotBlank()) {
                        dataStore.setupDeviceName.value = name
                    }
                    Timber.w("watch pump-host: pump still bonded, needs manual unbond: $payload")
                    runOnUiThread {
                        navController.navigateClearBackStack(Screen.PumpBondedNeedsUnbond.route)
                    }
                }
            }

            MessagePaths.FROM_PUMP_INITIAL_PUMP_CONNECTION -> {
                if (StatePrefs(applicationContext).deviceRole() == DeviceRole.PUMP_HOST) {
                    dataStore.setupDeviceName.value = String(data)
                }
            }

            MessagePaths.TO_SERVER_APP_RELOAD -> {
                triggerAppReload(applicationContext)
            }

            else -> {
                Timber.w("wear activity unhandled receive: ${path} ${String(data)}")
            }
        }
    }

    private fun rememberPumpModel(model: KnownDeviceModel) {
        dataStore.pumpModel.value = model
        StatePrefs(applicationContext).pumpModel = model
    }

    /**
     * Disables the pump-host background service and triggers a force-reload
     * so the service stops cleanly. Mirrors the mobile disable path in
     * `Debug.kt`: set pref false, wait 250 ms, send [MessagePaths.TO_SERVER_FORCE_RELOAD].
     * No-op unless the watch is in [DeviceRole.PUMP_HOST].
     */
    internal fun stopPumpService() {
        if (StatePrefs(applicationContext).deviceRole() != DeviceRole.PUMP_HOST) return
        WearPrefs(applicationContext).setServiceEnabled(false)
        uiScope.launch {
            kotlinx.coroutines.delay(250)
            sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
        }
    }

    /**
     * Re-enables the pump-host background service using mobile's canonical
     * three-step sequence from `ServiceDisabledMessage.kt`: set pref true,
     * 250 ms, [MessagePaths.TO_SERVER_FORCE_RELOAD], 250 ms,
     * [MessagePaths.TO_SERVER_APP_RELOAD] as a fallback.
     */
    internal fun reEnablePumpService() {
        if (StatePrefs(applicationContext).deviceRole() != DeviceRole.PUMP_HOST) return
        WearPrefs(applicationContext).setServiceEnabled(true)
        forceReloadService()
    }

    /**
     * Two-message reload sequence used by settings screens when a config
     * change (e.g. xDrip enable toggle) needs the service to pick up new
     * values. Matches mobile `XdripSettings.kt:62-68` — dispatches only the
     * reload messages, does not touch `serviceEnabled`.
     */
    internal fun forceReloadService() {
        if (StatePrefs(applicationContext).deviceRole() != DeviceRole.PUMP_HOST) return
        uiScope.launch {
            kotlinx.coroutines.delay(250)
            sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
            kotlinx.coroutines.delay(250)
            sendMessage(MessagePaths.TO_SERVER_APP_RELOAD, "".toByteArray())
        }
    }

    /**
     * Called from [com.jwoglom.controlx2.presentation.ui.PairingCodeEntryScreen]
     * after the user enters a 6-digit pairing code via the system input UI.
     * Routes through [PairingCodeEntry] which persists the code and dispatches
     * the correct next message based on [dataStore.pumpSetupStage].
     */
    internal fun submitPairingCode(code: String) {
        when (dataStore.pumpSetupStage.value) {
            PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP -> {
                // Flip pump-finder-enabled false before the TO_SERVER_STOP_PUMP_FINDER
                // message hits the service, so the restarted service path picks the
                // PumpComm handler branch.
                WearPrefs(applicationContext).setPumpFinderServiceEnabled(false)
                PairingCodeEntry.applyForInitialPumpComm(
                    context = applicationContext,
                    code = code,
                    sendMessage = ::sendMessage,
                )
            }
            PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE -> {
                PairingCodeEntry.applyForRePair(
                    context = applicationContext,
                    code = code,
                    sendMessage = ::sendMessage,
                )
            }
            else -> {
                Timber.w(
                    "submitPairingCode: unexpected stage=%s, ignoring",
                    dataStore.pumpSetupStage.value,
                )
            }
        }
        dataStore.pumpPairingError.value = null
    }
}

/** How long the phone gets to answer a connection check. */
private const val PHONE_ANSWER_MS = 10_000L

/** Goes to [route] and leaves nothing behind it, so that a swipe back leaves the app. */
internal fun NavController.navigateClearBackStack(route: String) {
    navigate(route) {
        launchSingleTop = true
        restoreState = false
        popUpTo(graph.id) {
            inclusive = false
            saveState = false
        }
    }
}

/** What to do when the app is opened again while it is running. */
internal enum class NewIntentStep { STAY, OPEN_BOLUS, OPEN_ROUTE }

private val bolusFlow = setOf(
    Screen.Bolus.route, Screen.BolusSelectUnitsScreen.route, Screen.BolusSelectCarbsScreen.route, Screen.BolusSelectBGScreen.route,
)

/**
 * A tap on the watch face or an app icon must never throw away a bolus that is half entered or on its way, and must
 * always lead to where it says.
 *
 * @param asked the page the tap asks for, null when it only opens the app
 */
internal fun afterNewIntent(asked: String?, current: String?): NewIntentStep = when {
    asked == null || asked == current || current in bolusFlow -> NewIntentStep.STAY
    asked == Screen.Bolus.route -> NewIntentStep.OPEN_BOLUS
    else -> NewIntentStep.OPEN_ROUTE
}
