package com.jwoglom.controlx2.pump

import androidx.annotation.VisibleForTesting
import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanResult
import android.content.Context
import java.util.concurrent.CountDownLatch
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.widget.Toast
import com.jwoglom.controlx2.shared.CommServiceCodes
import com.jwoglom.controlx2.shared.FeatureFlags
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.extractPumpSid
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import com.jwoglom.pumpx2.pump.bluetooth.TandemConfig
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.jwoglom.pumpx2.pump.messages.Packetize
import com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic
import com.jwoglom.pumpx2.pump.messages.bluetooth.CharacteristicUUID
import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import com.jwoglom.pumpx2.pump.messages.bluetooth.ServiceUUID
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.SupportedDevices
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ApiVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.authentication.AbstractCentralChallengeResponse
import com.jwoglom.pumpx2.pump.messages.response.authentication.AbstractPumpChallengeResponse
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.qualifyingEvent.QualifyingEvent
import com.jwoglom.pumpx2.shared.Hex
import com.welie.blessed.BluetoothPeripheral
import com.welie.blessed.ConnectionState
import com.welie.blessed.HciStatus
import com.welie.blessed.WriteType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.json.JSONObject
import timber.log.Timber
import java.security.Security
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.function.Supplier

const val CacheSeconds = 30

/**
 * What the pump is asked when it says that something happened. With a new reading that is the reading and the arrow, and the
 * arrow comes after the reading it is about: the library keeps the questions in a set, in an order of chance.
 *
 * The library suggests the same questions for every pump. One that this [model] does not know is left out: a t:slim X2 answers the question for
 * its loading state with an error and ends the link.
 *
 * When insulin stops or runs again the library asks for levels only. Whether it runs is in the sign on the home screen, and the alarm for stopped insulin goes by that.
 */
internal fun questionsAfter(events: Set<QualifyingEvent>, model: KnownDeviceModel?): List<com.jwoglom.pumpx2.pump.messages.Message> =
    events.flatMap { it.suggestedHandlers }.mapNotNull { it.get() }
        .filter { val devices = it.props().supportedDevices; devices == SupportedDevices.ALL || model != null && devices.supports(model) }
        .let { if ((QualifyingEvent.PUMP_SUSPEND in events || QualifyingEvent.PUMP_RESUME in events) && it.none { q -> q is HomeScreenMirrorRequest }) it + HomeScreenMirrorRequest() else it }
        .sortedBy { it is HomeScreenMirrorRequest }

/**
 * Handler for pump communication. Manages the TandemPump connection lifecycle,
 * message routing, response caching, and bolus command handling.
 *
 * Extracted from CommService's inner class to enable independent testing.
 */
class PumpCommHandler(
    looper: Looper,
    private val callbacks: CommServiceCallbacks
) : Handler(looper) {
    private lateinit var pump: Pump
    private lateinit var tandemBTHandler: TandemBluetoothHandler
    var currentSession: PumpSession? = null
        internal set

    private var historyLogFetcher: PumpHistoryLogFetcher? = null

    /** What the pump's clock last showed on this connection. It says so before there is anyone who reads the history. */
    @Volatile private var pumpTime: PumpTime? = null
    private var historyLogSyncWorker: PumpHistoryLogSyncWorker? = null

    /** Whatever is tried again is tried by it. */
    private val link = PumpLinkLoop(Radio(), AndroidLinkClock(callbacks.getApplicationContext(), this)) {
        callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_LINK_STATE, it.name.toByteArray())
        callbacks.onLinkState(it)
    }

    /** From the receiver of the service, which hears of it on every phone. */
    fun onBluetooth(isOn: Boolean) = link.bluetooth(isOn)

    /** What stood between the app and the pump may be gone. A try that waits for its time need not wait any longer. */
    fun wake() {
        if (this::pump.isInitialized) link.wake()
    }

    /** From the receiver for Bluetooth, for every device. */
    fun onReached(address: String) {
        if (this::pump.isInitialized && address.equals(pump.connectingTo?.address, ignoreCase = true)) link.reached()
    }

    /** The service has let go. What it had asked for before that must not start anything any more. */
    private var isOver = false
    private val ending = Any()

    private inner class Radio : LinkRadio {
        private val context get() = callbacks.getApplicationContext()
        private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

        override fun isOn() = adapter?.isEnabled == true

        override fun isAllowed() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN).all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        override fun isPairingKnown() = this@PumpCommHandler::pump.isInitialized && pump.isPairingKnown()

        override fun connect() {
            if (!this@PumpCommHandler::tandemBTHandler.isInitialized || isStopped) openLibrary()
            Timber.i("pumpCommHandler: Starting scan...")
            tandemBTHandler.startScan()
        }

        override fun look() {
            val address = pump.connectingTo?.address ?: return
            guarded("look") { tandemBTHandler.central.scanForPeripheralsWithAddresses(arrayOf(address)) }
        }

        override fun stopScan() = guarded("stopScan") { if (this@PumpCommHandler::tandemBTHandler.isInitialized) tandemBTHandler.central.stopScan() }

        override fun stopWaiting(): Boolean {
            val waiting = pump.connectingTo?.takeIf { it.state == ConnectionState.CONNECTING } ?: return false
            guarded("stopWaiting") { tandemBTHandler.central.cancelConnection(waiting) }
            return true
        }

        override fun hangUp() = guarded("hangUp") { (pump.lastPeripheral ?: pump.connectingTo)?.cancelConnection() }

        private fun guarded(what: String, action: () -> Unit) {
            try {
                action()
            } catch (e: Exception) {
                Timber.w(e, "link: $what")
            }
        }
    }

    /** The library was told to stop, and is of no use any more. */
    @Volatile private var isStopped = false

    private fun openLibrary() {
        tandemBTHandler = TandemBluetoothHandler.getInstance(callbacks.getApplicationContext(), pump, null)
        isStopped = false
    }

    /** Lets go of the pump and of the library, which keeps one link per process. */
    private fun closeLibrary() {
        if (!this::tandemBTHandler.isInitialized || isStopped) return
        isStopped = true
        try {
            (pump.lastPeripheral ?: pump.connectingTo)?.cancelConnection()
            tandemBTHandler.stop()
        } catch (e: Exception) {
            Timber.w(e, "closeLibrary: the link could not be closed")
        }
        TandemBluetoothHandler.resetInstance()
    }

    fun getPumpSid(): Int? {
        return if (this::pump.isInitialized) pump.pumpSid else null
    }

    fun isPumpReadyForHistoryFetch(): Boolean {
        return currentSession?.isActive == true
    }

    /**
     * Tear down any live BLE pump connection, blocking up to [timeoutMs] for
     * the GATT-level disconnect callback to fire.
     *
     * Used by the graceful path in [com.jwoglom.controlx2.shared.util.AppReload]
     * so that callers which kill the process (toggling the device role,
     * Nightscout config, etc.) don't leave the pump in a stale "peer vanished"
     * state — the next reconnect would otherwise renegotiate to a high-latency
     * link and silently drop the JPAKE3 message, manifesting as a spurious
     * "pairing code was invalid" error after the very next pair.
     *
     * Returns `true` if a disconnect callback fired in time, `false` if there
     * was nothing to disconnect or the timeout elapsed first.
     */
    fun shutdownAndAwaitDisconnect(timeoutMs: Long): Boolean {
        if (!this::pump.isInitialized) return false
        val peripheral = pump.lastPeripheral ?: return false
        Timber.i("PumpCommHandler.shutdownAndAwaitDisconnect: cancelling ${peripheral.name}")
        link.stop()
        val latch = CountDownLatch(1)
        pump.shutdownLatch = latch
        try {
            peripheral.cancelConnection()
        } catch (t: Throwable) {
            Timber.w(t, "shutdownAndAwaitDisconnect: cancelConnection threw")
            pump.shutdownLatch = null
            return false
        }
        return try {
            val ok = latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!ok) Timber.w("shutdownAndAwaitDisconnect: timed out after ${timeoutMs}ms")
            ok
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } finally {
            pump.shutdownLatch = null
        }
    }

    /** The service is over. The library keeps one link per process, and the next service needs one of its own. */
    fun release() = synchronized(ending) {
        isOver = true
        link.stop()
        if (!this::tandemBTHandler.isInitialized) return
        pump.isReleased = true
        if (pump.isConnected) {
            // The thread that would hear of the disconnection ends with the service, so the pages are told here.
            pump.isConnected = false
            currentSession?.close()
            currentSession = null
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, pump.lastPeripheral?.name.orEmpty().toByteArray())
        }
        closeLibrary()
    }

    @VisibleForTesting
    fun simulateConnectedPump(peripheral: BluetoothPeripheral) {
        pump.initializeConnection(peripheral)
    }

    fun stopHistoryLogSyncWorker() {
        historyLogSyncWorker?.stop()
        historyLogSyncWorker = null
    }

    fun refreshHistoryLogSyncWorker(triggerImmediateSync: Boolean = false) {
        val worker = historyLogSyncWorker
        if (worker == null) {
            Timber.i("refreshHistoryLogSyncWorker skipped: worker not initialized")
            return
        }

        if (!callbacks.prefAutoFetchHistoryLogs()) {
            Timber.i("refreshHistoryLogSyncWorker stopping worker")
            worker.stop()
            return
        }

        Timber.i("refreshHistoryLogSyncWorker starting worker")
        worker.start()
        if (triggerImmediateSync) {
            worker.triggerImmediateSync()
        }
    }

    private fun requestHistoryLogStatusUpdate() {
        if (!callbacks.prefAutoFetchHistoryLogs()) {
            return
        }
        callbacks.sendPumpCommMessages(
            PumpMessageSerializer.toBulkBytes(
                listOf(com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest())
            )
        )
    }

    private fun ensurePumpUnbondedForFreshInit(filterToBluetoothMac: String?): Boolean {
        val ctx = callbacks.getApplicationContext()
        val targetMac = (filterToBluetoothMac ?: callbacks.prefPumpFinderPumpMac().orEmpty())
            .trim()
            .uppercase()
        val scheduledUnbondMac = callbacks.prefUnbondOnNextCommInitMac().orEmpty().trim().uppercase()

        if (scheduledUnbondMac.isEmpty()) {
            Timber.i("init_pump_comm: skipping unbond (not scheduled for this init)")
            return true
        }

        if (targetMac.isEmpty()) {
            Timber.i("init_pump_comm: skipping unbond (no target MAC)")
            return true
        }

        if (scheduledUnbondMac != targetMac) {
            Timber.i("init_pump_comm: skipping unbond for $targetMac (scheduled for $scheduledUnbondMac)")
            return true
        }

        callbacks.prefSetUnbondOnNextCommInitMac(null)

        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            Timber.w("init_pump_comm: cannot unbond $targetMac because BluetoothAdapter is null")
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            Timber.w("init_pump_comm: cannot unbond $targetMac without BLUETOOTH_CONNECT permission")
            return true
        }

        val bondedDevice = adapter.bondedDevices
            ?.firstOrNull { it.address.equals(targetMac, ignoreCase = true) }
        if (bondedDevice == null) {
            Timber.i("init_pump_comm: target $targetMac not currently bonded")
            return true
        }

        try {
            val removeBondMethod = bondedDevice.javaClass.getMethod("removeBond")
            val didRequestUnbond = removeBondMethod.invoke(bondedDevice) as? Boolean ?: false
            Timber.i("init_pump_comm: requested unbond for ${bondedDevice.name} ($targetMac), result=$didRequestUnbond")
        } catch (e: SecurityException) {
            Timber.w(e, "init_pump_comm: missing permission while requesting unbond for $targetMac")
        } catch (e: Exception) {
            Timber.w(e, "init_pump_comm: failed unbond request for $targetMac")
        }

        Thread.sleep(500)
        val stillBonded = adapter.bondedDevices
            ?.any { it.address.equals(targetMac, ignoreCase = true) } == true
        if (!stillBonded) {
            Timber.i("init_pump_comm: target $targetMac unbonded successfully")
            return true
        }

        val details = "${bondedDevice.name ?: "Unknown Tandem device"}=$targetMac"
        Timber.w("init_pump_comm: target is still bonded after unbond attempt: $details")
        callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_BONDED_NEEDS_MANUAL_UNBOND, details.toByteArray())
        callbacks.showToast(
            "Pump is still bonded in Android Bluetooth settings. Unpair it, then retry.",
            Toast.LENGTH_LONG
        )
        return false
    }

    private inner class Pump(var tandemConfig: TandemConfig) : TandemPump(callbacks.getApplicationContext(), tandemConfig) {
        private val scope = CoroutineScope(SupervisorJob(parent = callbacks.supervisorJob) + Dispatchers.IO)
        var lastPeripheral: BluetoothPeripheral? = null
        /** The pump Android was told to connect to. It is known before there is a connection, which can take as long as the pump is away. */
        @Volatile var connectingTo: BluetoothPeripheral? = null
        /** The service is over. The library tries again by itself a moment later, and would hold the pump for nobody. */
        @Volatile var isReleased = false
        var isConnected = false
        var pumpSid: Int? = null
        // Set by [shutdownAndAwaitDisconnect] so that the next disconnect
        // callback can wake the waiter on the calling thread (typically the
        // main thread during triggerAppReload's shutdown hook).
        @Volatile var shutdownLatch: CountDownLatch? = null

        init {
            if (FeatureFlags.ConnectionSharing && callbacks.prefConnectionSharingEnabled()) {
                enableTconnectAppConnectionSharing()
                enableSendSharedConnectionResponseMessages()
            }
            if (callbacks.prefOnlySnoopBluetoothEnabled()) {
                Timber.i("ONLY SNOOP BLUETOOTH ENABLED")
                onlySnoopBluetoothAndBlockAllPumpX2Functionality()
            }

            if (callbacks.prefInsulinDeliveryActions()) {
                Timber.i("ACTIONS AFFECTING INSULIN DELIVERY ENABLED")
                enableActionsAffectingInsulinDelivery()
            } else {
                Timber.i("Actions affecting insulin delivery are disabled")
            }
            Timber.i("Pump init")
        }

        override fun onReceiveMessage(
            peripheral: BluetoothPeripheral?,
            message: com.jwoglom.pumpx2.pump.messages.Message?
        ) {
            message?.let {
                callbacks.pumpCommState.lastResponseMessage.put(Pair(it.characteristic, it.opCode()), Pair(it, Instant.now()))
                val source = if (callbacks.pumpCommState.consumeDebugPromptResponse(it.characteristic, it.opCode())) {
                    com.jwoglom.controlx2.shared.util.SendType.DEBUG_PROMPT
                } else {
                    com.jwoglom.controlx2.shared.util.SendType.STANDARD
                }
                callbacks.onPumpMessageReceived(it, source = source)
            }
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(message))

            message?.let {
                if (it is CurrentBatteryAbstractResponse ||
                    it is ControlIQIOBResponse ||
                    it is CurrentEGVGuiDataResponse
                ) {
                    callbacks.sendWearCommMessage(MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(message))
                }
            }

            when (message) {
                is TimeSinceResetResponse -> {
                    onReceiveTimeSinceResetResponse(message)
                    pumpTime = PumpTime(message)
                    tellPumpTime()
                }
                is InitiateBolusResponse -> onReceiveInitiateBolusResponse(message)
                is CurrentBolusStatusResponse -> onReceiveCurrentBolusStatusResponse(message)
                is BolusPermissionResponse -> {
                    PumpStateSupplier.inProgressBolusId = Supplier { message.bolusId }
                }
                is CurrentBatteryAbstractResponse -> callbacks.updateComplicationData("pumpBattery", "${message.batteryPercent}", Instant.now())
                is ControlIQIOBResponse -> callbacks.updateComplicationData("pumpIOB", "${InsulinUnit.from1000To1(message.pumpDisplayedIOB)}", Instant.now())
                is InsulinStatusResponse -> callbacks.updateComplicationData("pumpCartridgeUnits", "${message.currentInsulinAmount}", Instant.now())
                is CurrentBasalStatusResponse -> callbacks.updateComplicationData("pumpCurrentBasal", "${InsulinUnit.from1000To1(message.currentBasalRate)}", Instant.now())
                is CurrentEGVGuiDataResponse -> callbacks.updateComplicationData("cgmReading", "${message.cgmReading}", Instant.now())
                is HistoryLogStatusResponse -> {
                    Timber.i("HistoryLogStatusResponse: $message")
                    scope.launch {
                        Timber.i("HistoryLogStatusResponse: launching in scope $message")
                        historyLogFetcher?.onStatusResponse(message, scope)
                    }
                }
                is HistoryLogStreamResponse -> {
                    message.historyLogs.forEach {
                        Timber.i("HISTORY-LOG-MESSAGE(${it.sequenceNum}): $it")
                        callbacks.pumpCommState.historyLogCache[it.sequenceNum] = it
                        scope.launch {
                            historyLogFetcher?.onStreamResponse(it)
                        }
                    }
                }
            }

            message?.let { callbacks.dispatchExternalMessage(it) }
            message?.let { callbacks.updateNotificationWithPumpData(it) }
        }

        override fun onReceiveQualifyingEvent(
            peripheral: BluetoothPeripheral?,
            events: MutableSet<QualifyingEvent>?
        ) {
            Timber.i("onReceiveQualifyingEvent: $events")
            if (callbacks.prefQualifyingEventToastsEnabled()) {
                callbacks.showToast("Events: $events", Toast.LENGTH_SHORT)
            }
            if (events != null && QualifyingEvent.PUMP_COMMUNICATIONS_SUSPENDED in events) {
                Timber.w("onReceiveQualifyingEvent: PUMP_COMMUNICATIONS_SUSPENDED — pausing sends")
                currentSession?.pauseSends(currentSession?.rateLimitConfig?.commSuspendedPauseMs ?: 5_000)
            }
            questionsAfter(events.orEmpty(), pumpModel).forEach {
                Timber.i("onReceiveQualifyingEvent: asking for $it")
                command(it)
            }
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_RECEIVE_QUALIFYING_EVENT, com.jwoglom.controlx2.shared.PumpQualifyingEventsSerializer.toBytes(events))
        }

        var pairingCodeCentralChallenge: AbstractCentralChallengeResponse? = null

        /** The pump is connected and only the code is missing. A pairing with six digits has no challenge that says so. */
        var waitsForPairingCode = false

        /** A code is on its way that the pump has never taken. When the pump hangs up now, that is its way to say no. */
        private var isCodeNew = false

        /** The pump has taken what is saved here before. With six digits the keys made then are the proof, else the address that is only kept after a yes. */
        fun isPairingKnown(): Boolean {
            val code = PumpState.getPairingCode(context)
            if (code.isNullOrBlank()) return false
            if (code.length == 6 || PumpState.pairingCodeType == PairingCodeType.SHORT_6CHAR) return !PumpState.getJpakeDerivedSecret(context).isNullOrBlank()
            val address = (lastPeripheral ?: connectingTo)?.address
            return !address.isNullOrBlank() && address == PumpState.getSavedBluetoothMAC(context)
        }

        override fun onWaitingForPairingCode(
            peripheral: BluetoothPeripheral?,
            centralChallengeResponse: AbstractCentralChallengeResponse?
        ) {
            pairingCodeCentralChallenge = centralChallengeResponse
            val hasSavedPairingCode = !PumpState.getPairingCode(context).isNullOrBlank()
            waitsForPairingCode = !hasSavedPairingCode
            if (!hasSavedPairingCode) {
                val challengeBytes = if (centralChallengeResponse != null) {
                    PumpMessageSerializer.toBytes(centralChallengeResponse)
                } else {
                    byteArrayOf()
                }
                Timber.i("onWaitingForPairingCode: no saved pairing code, waiting for user input")
                link.waitsForAnswer()
                callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_MISSING_PAIRING_CODE, challengeBytes)
                return
            }
            Timber.i("onWaitingForPairingCode: saved pairing code found, auto-pairing")
            performPairing(peripheral, centralChallengeResponse, false)
        }

        override fun onInvalidPairingCode(
            peripheral: BluetoothPeripheral?,
            resp: AbstractPumpChallengeResponse?
        ) {
            super.onInvalidPairingCode(peripheral, resp)
            refused()
            // Unpaired it is of no use, and keeps the pump from everyone else.
            peripheral?.cancelConnection()
        }

        /**
         * The pump takes neither the code nor the keys. They are not sent a second time: pumps have locked up after several pairings within an hour. The code
         * is given up here and not only on the page, because there may be no page, and the next start of the service would send it again.
         */
        private fun refused() {
            isCodeNew = false
            link.refused()
            PumpState.setPairingCode(context, "")
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_INVALID_PAIRING_CODE, "".toByteArray())
        }

        fun performPairing(
            peripheral: BluetoothPeripheral?,
            centralChallengeResponse: AbstractCentralChallengeResponse?,
            manuallyTriggered: Boolean
        ) {
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) != null) {
                Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
            }
            Security.addProvider(BouncyCastleProvider())

            Timber.i("performPairing manuallyTriggered=$manuallyTriggered")
            waitsForPairingCode = false
            var challengeBytes = byteArrayOf()
            if (centralChallengeResponse != null) {
                challengeBytes = PumpMessageSerializer.toBytes(centralChallengeResponse)
            }
            PumpState.getPairingCode(context)?.let {
                Timber.i("Pairing with the saved code, centralChallenge: $centralChallengeResponse")
                isCodeNew = !isPairingKnown()
                pair(peripheral, centralChallengeResponse, it)
                callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE, challengeBytes)
            } ?: run {
                Timber.i("Pairing without saved code: centralChallenge: $centralChallengeResponse")
                callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_MISSING_PAIRING_CODE, challengeBytes)
            }
        }

        override fun onPumpDiscovered(
            peripheral: BluetoothPeripheral?,
            scanResult: ScanResult?,
            readyState: PumpReadyState
        ): Boolean {
            // Another pump that is only near is none of the app's business: its name says which model the owner has.
            if (isReleased || !super.onPumpDiscovered(peripheral, scanResult, readyState)) {
                // The first pump that is paired in Android need not be the one. After this no the library searches for ours.
                if (scanResult == null) link.searchBegins()
                return false
            }
            connectingTo = peripheral
            if (!link.mayConnect(isHeard = scanResult != null)) return false
            callbacks.sendWearCommMessage(
                MessagePaths.FROM_PUMP_PUMP_DISCOVERED,
                "${peripheral?.name.orEmpty()};;${readyState.name}".toByteArray()
            )
            return true
        }

        override fun onInitialPumpConnection(peripheral: BluetoothPeripheral?) {
            if (!link.linked()) {
                Timber.w("onInitialPumpConnection: nobody wants this link any more")
                peripheral?.cancelConnection()
                return
            }
            lastPeripheral = peripheral
            isCodeNew = false
            val wait = (500..1000).random()
            Timber.i("Waiting to pair onInitialPumpConnection to avoid race condition with tconnect app for ${wait}ms")
            Thread.sleep(wait.toLong())

            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_INITIAL_PUMP_CONNECTION, "${peripheral?.name}".toByteArray())

            if (Packetize.txId.get() > 0) {
                Timber.w("Not pairing in onInitialPumpConnection because it looks like the tconnect app has already paired with txId=${Packetize.txId.get()}")
                return
            }
            super.onInitialPumpConnection(peripheral)
        }

        @VisibleForTesting
        fun initializeConnection(peripheral: BluetoothPeripheral) {
            lastPeripheral = peripheral

            extractPumpSid(peripheral.name ?: "")?.let {
                pumpSid = it
                callbacks.prefSetCurrentPumpSid(it)
            }

            val session = PumpSession.open(this, peripheral)
            this@PumpCommHandler.currentSession = session

            isConnected = true
            isCodeNew = false
            link.ready()
            Timber.i("service initializeConnection: $this")
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED,
                peripheral.name!!.toByteArray()
            )
            val glucoseUnit = callbacks.prefGlucoseUnit()
            if (glucoseUnit != null) {
                callbacks.sendWearCommMessage(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, glucoseUnit.name.toByteArray())
            }
            callbacks.markConnectionTime()
        }

        private fun initializeHistoryAndSync() {
            historyLogFetcher = callbacks.createHistoryLogFetcher(
                pumpSid = pumpSid!!,
                pumpSession = this@PumpCommHandler.currentSession!!,
                autoFetchEnabled = { callbacks.prefAutoFetchHistoryLogs() },
            )
            Timber.i("HistoryLogFetcher initialized")
            tellPumpTime()

            historyLogSyncWorker = callbacks.createHistoryLogSyncWorker(requestSync = { requestHistoryLogStatusUpdate() })
            refreshHistoryLogSyncWorker(triggerImmediateSync = true)
            callbacks.onPumpConnectedSync(pumpSid!!)
        }

        private fun tellPumpTime() {
            val fetcher = historyLogFetcher ?: return
            val time = pumpTime ?: return
            scope.launch { fetcher.onPumpTime(time) }
        }

        private fun waitForResponseStabilization() {
            var numResponses = -99999
            while (PumpState.processedResponseMessages != numResponses) {
                numResponses = PumpState.processedResponseMessages
                val wait = (250..500).random()
                Timber.i("service onPumpConnected -- waiting for ${wait}ms to avoid race conditions: (processedResponseMessages: ${PumpState.processedResponseMessages})")
                Thread.sleep(wait.toLong())
            }
        }

        private fun sendBaseCommandsIfNeeded(peripheral: BluetoothPeripheral) {
            Timber.i("service onPumpConnected -- checking for base messages (processedResponseMessages: ${PumpState.processedResponseMessages})")
            if (!callbacks.pumpCommState.lastResponseMessage.containsKey(Pair(Characteristic.CURRENT_STATUS, ApiVersionRequest().opCode()))) {
                Timber.i("service onPumpConnected -- sending ApiVersionRequest")
                this.sendCommand(peripheral, ApiVersionRequest())
            }

            if (!callbacks.pumpCommState.lastResponseMessage.containsKey(Pair(Characteristic.CURRENT_STATUS, TimeSinceResetResponse().opCode()))) {
                Timber.i("service onPumpConnected -- sending TimeSinceResetResponse")
                this.sendCommand(peripheral, TimeSinceResetRequest())
            }
            Thread.sleep(250)
        }

        override fun onPumpConnected(peripheral: BluetoothPeripheral?) {
            if (!link.linked()) {
                Timber.w("onPumpConnected: nobody wants this link any more")
                peripheral?.cancelConnection()
                return
            }
            initializeConnection(peripheral!!)
            initializeHistoryAndSync()
            waitForResponseStabilization()
            sendBaseCommandsIfNeeded(peripheral)
            callbacks.updateNotification("Connected to pump")
            callbacks.onPumpReady()
        }

        private var pumpModel: KnownDeviceModel? = null

        override fun onPumpModel(peripheral: BluetoothPeripheral?, model: KnownDeviceModel?) {
            super.onPumpModel(peripheral, model)
            pumpModel = model
            Timber.i("service onPumpModel")
            link.linked()
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_MODEL,
                model!!.name.toByteArray()
            )

            val modelName = when (model) {
                KnownDeviceModel.TSLIM_X2 -> "t:slim X2"
                KnownDeviceModel.MOBI -> "Tandem Mobi"
                else -> "Tandem Pump"
            }
            callbacks.prefSetPumpModelName(modelName)
        }

        override fun onPumpDisconnected(
            peripheral: BluetoothPeripheral?,
            status: HciStatus?
        ): Boolean {
            super.onPumpDisconnected(peripheral, status)
            val wasRefused = isCodeNew
            val hadNoCode = waitsForPairingCode && callbacks.isPumpSetUp()
            forgetLink(peripheral)
            shutdownLatch?.countDown()
            when {
                isReleased -> return false
                wasRefused -> refused()
                hadNoCode -> link.refused(isCodeMissing = true)
            }
            return link.lost()
        }

        /** The library has stopped trying, and says no more than this. */
        override fun onPairingPromptNotAcceptedYet(peripheral: BluetoothPeripheral, retryAttempt: Int) {
            goesOn = link.state.isTrying
            // The library asks a few times more after the pump has hung up. By then there may be another link.
            if (peripheral.state == ConnectionState.DISCONNECTED && peripheral === lastPeripheral) {
                forgetLink(peripheral)
                goesOn = link.gaveUp(isPairedInAndroid = peripheral.bondState == com.welie.blessed.BondState.BONDED)
            }
            super.onPairingPromptNotAcceptedYet(peripheral, retryAttempt)
        }

        /** The loop goes on after the error that is told next. */
        private var goesOn = false

        /** What belonged to the link that is over. */
        fun forgetLink(peripheral: BluetoothPeripheral?) {
            // Android also says it when it stops waiting for a pump that was never there. Nothing was heard of the pump then, and nothing has changed.
            val wasThere = isConnected || lastPeripheral != null
            Timber.i("service forgetLink: isConnected=false, wasThere=$wasThere")
            isCodeNew = false
            currentSession?.close()
            currentSession = null
            lastPeripheral = null
            waitsForPairingCode = false
            callbacks.pumpCommState.lastResponseMessage.clear()
            historyLogFetcher?.cancel()
            historyLogFetcher = null
            historyLogSyncWorker?.stop()
            historyLogSyncWorker = null
            callbacks.pumpCommState.lastTimeSinceReset = null
            pumpTime = null
            callbacks.pumpCommState.debugPromptResponseCounts.clear()
            isConnected = false
            if (!wasThere) return
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, peripheral?.name.orEmpty().toByteArray())
            callbacks.markConnectionTime()
            callbacks.updateNotification("Disconnected from pump")
        }

        override fun onPumpCriticalError(peripheral: BluetoothPeripheral?, reason: TandemError?) {
            super.onPumpCriticalError(peripheral, reason)
            Timber.w("onPumpCriticalError $reason")
            if (reason == TandemError.BT_CONNECTION_FAILED) link.failed()
            val source = reason?.initiatingMessage?.let {
                if (callbacks.pumpCommState.consumeDebugPromptResponse(it.characteristic, it.responseOpCode)) {
                    com.jwoglom.controlx2.shared.util.SendType.DEBUG_PROMPT
                } else {
                    com.jwoglom.controlx2.shared.util.SendType.STANDARD
                }
            } ?: com.jwoglom.controlx2.shared.util.SendType.STANDARD
            reason?.let { callbacks.onPumpCriticalError(it, source = source) }
            // No toast: pump-critical-errors are surfaced inline by the setup screen, classified
            // into TRANSIENT/ACTIONABLE/FATAL tiers — see PumpCriticalErrorClassifier.
            reason?.let { err ->
                val presentation = PumpCriticalErrorClassifier.classify(err, linkClosed = peripheral?.state == ConnectionState.DISCONNECTED, goesOn = goesOn)
                callbacks.sendWearCommMessage(
                    MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR,
                    presentation.toJson().toByteArray()
                )
            }
        }

        @Synchronized
        fun command(message: com.jwoglom.pumpx2.pump.messages.Message?, isWanted: () -> Boolean = { true }) {
            if (message == null) {
                Timber.w("Not sending null message")
                return
            }

            if (lastPeripheral == null) {
                Timber.w("Not sending message because no saved peripheral yet: $message")
                return
            }

            if (!isConnected) {
                Timber.w("Not sending message because no onConnected event yet: $message")
                return
            }

            val session = currentSession
            if (session == null) {
                Timber.w("Not sending message because no active session: $message")
                return
            }

            Timber.i("Pump send command: $message")
            runBlocking { session.sendCommand(message, isWanted) }
        }

        override fun toString(): String {
            return "Pump(isConnected=$isConnected, lastPeripheral=$lastPeripheral)"
        }
    }

    private fun onReceiveInitiateBolusResponse(response: InitiateBolusResponse?) {
        callbacks.broadcastBolusInitiateResponse(PumpMessageSerializer.toBytes(response))
    }

    private var lastBolusStatusId: Int? = null

    private fun onReceiveCurrentBolusStatusResponse(response: CurrentBolusStatusResponse?) {
        if (response != null) {
            val shouldBroadcast = response.bolusId != 0 ||
                (response.bolusId == 0 && lastBolusStatusId != null && lastBolusStatusId != 0)

            if (shouldBroadcast) {
                callbacks.broadcastBolusStatusUpdate(PumpMessageSerializer.toBytes(response))
            }

            lastBolusStatusId = response.bolusId

            if (response.bolusId == 0) {
                this.postDelayed({
                    if (lastBolusStatusId == 0) {
                        lastBolusStatusId = null
                    }
                }, 2000)
            }
        }
    }

    private fun onReceiveTimeSinceResetResponse(response: TimeSinceResetResponse?) {
        Timber.i("pumpCommState.lastTimeSinceReset = $response")
        callbacks.pumpCommState.lastTimeSinceReset = response
    }

    private fun pumpConnectedPrecondition(checkConnected: Boolean = true): Boolean {
        if (!this::pump.isInitialized) {
            Timber.e("pumpConnectedPrecondition: pump not initialized")
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_initialized".toByteArray())
        } else if (pump.lastPeripheral == null) {
            Timber.e("pumpConnectedPrecondition: pump not saved peripheral")
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "null_peripheral".toByteArray())
        } else if (checkConnected && !pump.isConnected) {
            Timber.e("pumpConnectedPrecondition: pump not connected")
            callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_connected".toByteArray())
        } else {
            return true
        }
        return false
    }

    private fun isBolusCommand(message: com.jwoglom.pumpx2.pump.messages.Message): Boolean {
        return (message is InitiateBolusRequest) || (message.opCode() == InitiateBolusRequest().opCode() && message.characteristic == Characteristic.CONTROL)
    }

    /** The library throws at a message that affects insulin while that is switched off. Nothing was sent then, and the link has to go on. */
    private fun sendOrDrop(message: com.jwoglom.pumpx2.pump.messages.Message) {
        // The signature holds the time since the pump's last reset. In the first moments of a link it is not known, and the library would throw.
        if (message.signed() && PumpState.getPumpTimeSinceReset() == null) {
            Timber.e("Not sent, because the pump has not told the time that the signature needs: $message")
            return
        }
        try {
            pump.command(message)
        } catch (e: Packetize.ActionsAffectingInsulinDeliveryNotEnabledInPumpX2Exception) {
            Timber.e(e, "Not sent, because insulin delivery actions are off: $message")
        }
    }

    override fun handleMessage(msg: Message) {
        when (msg.what) {
            CommServiceCodes.INIT_PUMP_COMM.ordinal -> {
                if (pumpConnectedPrecondition(checkConnected = false)) {
                    Timber.w("pumpCommHandler: init_pump_comm already run, ignoring")
                    return
                }
                try {
                    var pairingCodeType: PairingCodeType? = null
                    var filterToBluetoothMac: String? = null
                    if (msg.obj != null && msg.obj != "") {
                        var parts = (msg.obj as String).split(" ")
                        pairingCodeType = PairingCodeType.fromLabel(parts[0])
                        if (parts.size == 2) {
                            filterToBluetoothMac = parts[1]
                        }
                    }

                    if (!ensurePumpUnbondedForFreshInit(filterToBluetoothMac)) {
                        link.waitForUser()
                        return
                    }
                    Timber.i("pumpCommHandler: init_pump_comm: msg.obj=${msg.obj as String} pairingCodeType=$pairingCodeType filterToBluetoothMac=$filterToBluetoothMac")
                    val cfg = TandemConfig()
                        .withFilterToBluetoothMac(filterToBluetoothMac)
                        .withPairingCodeType(pairingCodeType)

                    synchronized(ending) {
                        if (isOver) return
                        pump = Pump(cfg)
                        try {
                            openLibrary()
                        } catch (e: SecurityException) {
                            Timber.e(e, "pumpCommHandler: not allowed to start the pump")
                        }
                        link.start()
                    }
                } catch (e: SecurityException) {
                    Timber.e(e, "pumpCommHandler: not allowed to look at the pairing")
                    link.waitForUser()
                }
            }
            CommServiceCodes.STOP_PUMP_COMM.ordinal -> {
                if (!this::pump.isInitialized) return
                link.stop()
                closeLibrary()
            }
            CommServiceCodes.CHECK_PUMP_CONNECTED.ordinal -> {
                if (pumpConnectedPrecondition()) {
                    callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED,
                        pump.lastPeripheral?.name!!.toByteArray()
                    )
                } else if (this::pump.isInitialized && msg.arg1 == 0) link.wake() // the app was opened
                if (this::pump.isInitialized) callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_LINK_STATE, link.state.name.toByteArray())
            }
            CommServiceCodes.SEND_PUMP_PAIRING_MESSAGE.ordinal -> {
                if (this::pump.isInitialized && pump.lastPeripheral == null) {
                    Timber.i("sendPumpPairingMessage: no link, connecting to use the new code")
                    link.start()
                } else if (pumpConnectedPrecondition(checkConnected = false)) {
                    if (pump.lastPeripheral != null && (pump.pairingCodeCentralChallenge != null || pump.waitsForPairingCode)) {
                        Timber.i("sendPumpPairingMessage: running performPairing")
                        pump.performPairing(
                            pump.lastPeripheral,
                            pump.pairingCodeCentralChallenge,
                            true
                        )
                    } else {
                        Timber.w("sendPumpPairingMessage: cannot send pump pairing message: lastPeripheral=${pump.lastPeripheral} pairingCodeCentralChallenge=${pump.pairingCodeCentralChallenge}")
                    }
                }
            }
            CommServiceCodes.SEND_PUMP_COMMAND.ordinal -> {
                Timber.i("pumpCommHandler send command raw: ${String(msg.obj as ByteArray)}")
                val pumpMsg: com.jwoglom.pumpx2.pump.messages.Message? = PumpMessageSerializer.fromBytes(msg.obj as ByteArray)
                if (pumpMsg == null) {
                    Timber.e("SEND_PUMP_COMMAND cannot be read")
                } else if (isBolusCommand(pumpMsg)) {
                    Timber.e("SEND_PUMP_COMMAND blocked bolus command")
                } else if (pumpConnectedPrecondition()) {
                    Timber.i("pumpCommHandler send command: $pumpMsg")
                    sendOrDrop(pumpMsg)
                }
            }
            CommServiceCodes.SEND_PUMP_COMMANDS_BULK.ordinal -> {
                Timber.i("pumpCommHandler send commands raw: ${String(msg.obj as ByteArray)}")
                PumpMessageSerializer.fromBulkBytes(msg.obj as ByteArray).forEach {
                    if (isBolusCommand(it)) {
                        Timber.e("SEND_PUMP_COMMAND blocked bolus command")
                    } else if (pumpConnectedPrecondition()) {
                        Timber.i("pumpCommHandler send command: $it")
                        sendOrDrop(it)
                    }
                }
            }
            CommServiceCodes.SEND_PUMP_COMMANDS_BUST_CACHE_BULK.ordinal -> {
                Timber.i("pumpCommHandler send commands bust cache raw: ${String(msg.obj as ByteArray)}")
                PumpMessageSerializer.fromBulkBytes(msg.obj as ByteArray).forEach {
                    if (callbacks.pumpCommState.lastResponseMessage.containsKey(Pair(it.characteristic, it.responseOpCode)) && !isBolusCommand(it)) {
                        Timber.i("pumpCommHandler busted cache: $it")
                        callbacks.pumpCommState.lastResponseMessage.remove(Pair(it.characteristic, it.responseOpCode))
                    }
                    if (isBolusCommand(it)) {
                        Timber.e("SEND_PUMP_COMMAND blocked bolus command")
                    } else if (pumpConnectedPrecondition()) {
                        Timber.i("pumpCommHandler send command bust cache: $it")
                        sendOrDrop(it)
                    }
                }
            }
            CommServiceCodes.CACHED_PUMP_COMMANDS_BULK.ordinal -> {
                Timber.i("pumpCommHandler cached pump commands raw: ${String(msg.obj as ByteArray)}")
                PumpMessageSerializer.fromBulkBytes(msg.obj as ByteArray).forEach {
                    if (callbacks.pumpCommState.lastResponseMessage.containsKey(Pair(it.characteristic, it.responseOpCode)) && !isBolusCommand(it)) {
                        val response = callbacks.pumpCommState.lastResponseMessage.get(Pair(it.characteristic, it.responseOpCode))
                        val ageSeconds = Duration.between(response?.second, Instant.now()).seconds
                        if (ageSeconds <= CacheSeconds) {
                            Timber.i("pumpCommHandler cached hit: $response")
                            callbacks.sendWearCommMessage(
                                MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE,
                                PumpMessageSerializer.toBytes(response?.first)
                            )
                        } else {
                            Timber.i("pumpCommHandler expired cache hit $ageSeconds sec: $response")
                            if (!isBolusCommand(it) && pumpConnectedPrecondition()) {
                                sendOrDrop(it)
                            }
                        }
                    } else if (isBolusCommand(it)) {
                        Timber.e("CACHED_PUMP_COMMANDS_BULK blocked bolus command")
                    } else if (pumpConnectedPrecondition()) {
                        Timber.i("pumpCommHandler cached miss: $it")
                        sendOrDrop(it)
                    }
                }
            }
            CommServiceCodes.SEND_PUMP_COMMAND_BOLUS.ordinal -> {
                Timber.i("pumpCommHandler send bolus raw: ${String(msg.obj as ByteArray)}")
                val secretKey = callbacks.getWearPrefs()?.getString("initiateBolusSecret", "") ?: ""
                val confirmedBolus =
                    InitiateConfirmedBolusSerializer.fromBytes(secretKey, msg.obj as ByteArray)

                val messageOk = confirmedBolus.left
                val pumpMsg = confirmedBolus.right
                if (!messageOk) {
                    Timber.w("pumpCommHandler bolus invalid signature")
                    callbacks.sendWearCommMessage(MessagePaths.TO_CLIENT_BOLUS_BLOCKED_SIGNATURE, "WearCommHandler".toByteArray())
                } else if (!isBolusCommand(pumpMsg)) {
                    Timber.e("SEND_PUMP_COMMAND_BOLUS not a bolus command: $pumpMsg")
                } else if (pumpConnectedPrecondition()) {
                    Timber.i("pumpCommHandler send bolus command with valid signature: $pumpMsg")
                    if (!callbacks.prefInsulinDeliveryActions()) {
                        Timber.e("No insulin delivery messages enabled -- blocking bolus command $pumpMsg")
                        callbacks.sendWearCommMessage(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED, "from_self".toByteArray())
                        return
                    }
                    try {
                        // Whoever cancels a bolus takes the stored request away. That counts until the very moment it is sent: it
                        // may have waited in this queue, or for the pump to take commands again.
                        val request = Hex.encodeHexString(PumpMessageSerializer.toBytes(pumpMsg))
                        pump.command(pumpMsg as InitiateBolusRequest) {
                            callbacks.getWearPrefs()?.getString("initiateBolusRequest", null) == request
                        }
                    } catch (e: Packetize.ActionsAffectingInsulinDeliveryNotEnabledInPumpX2Exception) {
                        Timber.e(e)
                        callbacks.sendWearCommMessage(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED, "from_pumpx2_lib".toByteArray())
                    }
                }
            }
            CommServiceCodes.DEBUG_WRITE_BT_CHARACTERISTIC.ordinal -> {
                Timber.i("pumpCommHandler debug_write_bt_characteristic: ${String(msg.obj as ByteArray)}")
                try {
                    val contents = JSONObject(String(msg.obj as ByteArray));
                    val uuidStr = contents.getString("characteristicUuid")
                    val uuid = UUID.fromString(uuidStr)

                    val valuesStr = contents.getJSONArray("valuesHex")
                    var valuesHex = ArrayList<ByteArray>()
                    for (i in 0..valuesStr.length()) {
                        valuesHex.add(Hex.decodeHex(valuesStr.getString(i)))
                    }

                    if (pumpConnectedPrecondition()) {
                        if (!callbacks.prefInsulinDeliveryActions()) {
                            return
                        }
                        valuesHex.forEach {
                            Packetize.txId.increment()
                            pump.lastPeripheral?.writeCharacteristic(
                                ServiceUUID.PUMP_SERVICE_UUID,
                                uuid,
                                it,
                                WriteType.WITH_RESPONSE
                            )
                        }
                    }
                } catch (e: Exception) {
                    Timber.e(e)
                }
            }
            CommServiceCodes.WRITE_CHARACTERISTIC_FAILED_CALLBACK.ordinal -> {
                val uuidStr = msg.obj as String
                if (pumpConnectedPrecondition(checkConnected = false)) {
                    if (uuidStr == "${CharacteristicUUID.AUTHORIZATION_CHARACTERISTICS}") {
                        Timber.w("writeCharacteristicFailedCallback: calling onPumpConnected pump=$pump from authorization error")
                        pump.onPumpConnected(pump.lastPeripheral)
                    } else {
                        Timber.w("writeCharacteristicFailedCallback: triggering disconnection from non-authorization error")
                        // The pages hear of it now. The library says it once more when it is done, and only then it is tried again.
                        pump.lastPeripheral?.let {
                            it.cancelConnection()
                            pump.forgetLink(it)
                        }
                    }
                }
            }
            CommServiceCodes.DEBUG_GET_MESSAGE_CACHE.ordinal -> {
                Timber.i("pumpCommHandler debug get message cache: ${callbacks.pumpCommState}.lastResponseMessage")
                callbacks.sendWearCommMessage(MessagePaths.FROM_PUMP_DEBUG_MESSAGE_CACHE, PumpMessageSerializer.toDebugMessageCacheBytes(callbacks.pumpCommState.lastResponseMessage.values))
            }
            CommServiceCodes.DEBUG_GET_HISTORYLOG_CACHE.ordinal -> {
                Timber.i("pumpCommHandler debug get historylog cache: ${callbacks.pumpCommState}.historyLogCache")
                if (callbacks.pumpCommState.historyLogCache.size <= 100) {
                    callbacks.sendWearCommMessage(
                        MessagePaths.FROM_PUMP_DEBUG_HISTORYLOG_CACHE,
                        PumpMessageSerializer.toDebugHistoryLogCacheBytes(callbacks.pumpCommState.historyLogCache)
                    )
                } else {
                    callbacks.pumpCommState.historyLogCache.entries.toList().chunked(100).forEach {
                        callbacks.sendWearCommMessage(
                            MessagePaths.FROM_PUMP_DEBUG_HISTORYLOG_CACHE,
                            PumpMessageSerializer.toDebugHistoryLogCacheBytes(it.associate {
                                Pair(it.key, it.value)
                            })
                        )
                    }
                }
            }
        }
    }
}
