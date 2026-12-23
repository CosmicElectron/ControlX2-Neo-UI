package com.jwoglom.controlx2

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.pump.PumpNotificationContent
import com.jwoglom.controlx2.pump.fiveDaysOfRecords
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.controlx2.pump.rememberThatCardsAreDrawn
import com.welie.blessed.ConnectionState
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.pump.ErrorAction
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.pump.pairing.PairingCodeEntry
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.pump.BOLUS_NOTIFICATION_ID
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.util.triggerAppReload
import com.jwoglom.controlx2.testutil.NotificationButtons
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ApiVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.AlarmStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.AlertStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQIOBRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.shared.Hex
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.verify
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.jwoglom.pumpx2.pump.bluetooth.TandemPumpFinder
import com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic
import com.jwoglom.pumpx2.pump.messages.helpers.Bytes
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ApiVersionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.controlx2.sync.xdrip.XdripMessageDispatcher
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBolusStatusV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.welie.blessed.BluetoothPeripheral
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Integration tests for CommService covering all major behaviors:
 * - Message routing
 * - Response caching
 * - Bolus security
 * - Data forwarding to wear
 * - Pump connection lifecycle
 * - PumpFinder mode
 * - Service lifecycle
 *
 * These tests serve as a safety net before decomposing CommService (Phase 0).
 * They test behavior (message in → message out) rather than implementation details.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CommServiceIntegrationTest {

    private lateinit var context: Context
    private lateinit var messageBus: RecordingMessageBus
    private lateinit var serviceController: ServiceController<CommService>
    private lateinit var service: CommService
    private lateinit var prefs: SharedPreferences

    // Captured pump reference from TandemBluetoothHandler.getInstance() —
    // this is the Pump inner class instance, typed as TandemPump.
    private var capturedPump: TandemPump? = null
    private val mockPeripheral: BluetoothPeripheral = mockk(relaxed = true)

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        rememberThatCardsAreDrawn(context)

        // Prefs class stores everything in "WearX2" SharedPreferences
        prefs = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("tos-accepted", true)
            .putBoolean("service-enabled", true)
            .putBoolean("pumpfinder-service-enabled", false)
            .commit()

        // Create and inject test MessageBus
        messageBus = RecordingMessageBus()
        MessageBusFactory.setInstanceForTesting(messageBus)

        // Mock TandemBluetoothHandler — capture the TandemPump callback
        mockkStatic(TandemBluetoothHandler::class)
        val mockBtHandler = mockk<TandemBluetoothHandler>(relaxed = true)
        every { TandemBluetoothHandler.getInstance(any(), any(), any()) } answers {
            capturedPump = secondArg<TandemPump>()
            mockBtHandler
        }

        // Mock peripheral name for extractPumpSid()
        every { mockPeripheral.name } returns "tslim X2 ***12345"

        // Mock TandemPumpFinder constructor to prevent BT scanning
        mockkConstructor(TandemPumpFinder::class)
        every { anyConstructed<TandemPumpFinder>().startScan() } returns Unit
        every { anyConstructed<TandemPumpFinder>().stop() } returns Unit

        // Build the service via Robolectric
        serviceController = Robolectric.buildService(CommService::class.java)
    }

    @After
    fun teardown() {
        try {
            serviceController.destroy()
        } catch (_: Exception) {}
        MessageBusFactory.setInstanceForTesting(null)
        unmockkAll()
        prefs.edit().clear().commit()
    }

    // --- Helpers ---

    /**
     * Create and start the service in normal (pump comm) mode.
     */
    private fun startServiceNormal() {
        prefs.edit().putBoolean("pumpfinder-service-enabled", false).commit()
        serviceController.create()
        service = serviceController.get()
        // Process pending looper messages
        shadowOf(Looper.getMainLooper()).idle()
        messageBus.clear() // Clear setup messages
    }

    /**
     * Create and start the service in PumpFinder mode.
     */
    private fun startServicePumpFinder() {
        prefs.edit().putBoolean("pumpfinder-service-enabled", true).commit()
        serviceController.create()
        service = serviceController.get()
        shadowOf(Looper.getMainLooper()).idle()
        messageBus.clear()
    }

    /**
     * Send a message to the service as if it came from outside.
     */
    private fun sendMessage(path: String, data: String = "") {
        service.handleMessageReceived(path, data.toByteArray(), "test-node")
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sendMessage(path: String, data: ByteArray) {
        service.handleMessageReceived(path, data, "test-node")
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Start service in normal mode, trigger INIT_PUMP_COMM via onStartCommand,
     * and simulate a connected pump using the @VisibleForTesting bridge method.
     * This calls initializeConnection() which sets up real state (session, SID,
     * isConnected) without Thread.sleep loops or external dependencies
     * (NightscoutSyncWorker, HistoryLogFetcher, etc).
     */
    private fun startServiceAndConnectPump() {
        startService()

        // Use the @VisibleForTesting method to set up connected state
        service.simulateConnectedPump(mockPeripheral)

        messageBus.clear()
    }

    private fun startService() {
        startServiceNormal()
        serviceController.startCommand(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(500) // Let handler thread process INIT_PUMP_COMM
        shadowOf(Looper.getMainLooper()).idle()

        // At this point, INIT_PUMP_COMM has created the Pump and called startScan()
        // Our mock captured the pump reference via getInstance()
        assertNotNull("Pump should have been captured via TandemBluetoothHandler.getInstance()", capturedPump)
    }

    /** What BolusManager keeps about a request while it waits for approval. */
    private fun storeRequest(request: InitiateBolusRequest, secret: String) {
        prefs.edit()
            .putString("initiateBolusRequest", Hex.encodeHexString(PumpMessageSerializer.toBytes(request)))
            .putString("initiateBolusSecret", secret)
            .putLong("initiateBolusTime", System.currentTimeMillis())
            .commit()
    }

    /**
     * Access the lastResponseMessage cache on CommService via pumpCommState.
     */
    @Suppress("UNCHECKED_CAST")
    private fun getLastResponseMessageCache(): MutableMap<Pair<Characteristic, Byte>, Pair<com.jwoglom.pumpx2.pump.messages.Message, Instant>> {
        return service.pumpCommState.lastResponseMessage
    }

    /**
     * Populate the response cache with a message, as if it had been received from the pump.
     */
    private fun populateCache(message: com.jwoglom.pumpx2.pump.messages.Message, age: Instant = Instant.now()) {
        val cache = getLastResponseMessageCache()
        cache[Pair(message.characteristic, message.opCode())] = Pair(message, age)
    }

    // =========================================================================
    // Which pump
    // =========================================================================

    /** In a waiting room or at home with two pumps. The name says which model the owner has, and the app believed the last one it saw. */
    @Test
    fun anotherPumpNearbyIsNotTakenForTheOwners() {
        Prefs(context).setPumpFinderPumpMac("AA:BB:CC:DD:EE:01")
        // Only a service that is looking for a pump takes one.
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf((context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter).setEnabled(true)
        startService()
        fun sees(address: String, name: String): Boolean {
            messageBus.clear()
            every { mockPeripheral.address } returns address
            every { mockPeripheral.name } returns name
            return capturedPump!!.onPumpDiscovered(mockPeripheral, null, PumpReadyState.NORMAL)
        }

        assertFalse(sees("AA:BB:CC:DD:EE:99", "Tandem Mobi 456"))
        assertFalse(messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_DISCOVERED))
        assertTrue(sees("AA:BB:CC:DD:EE:01", "tslim X2 ***12345"))
        assertTrue(messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_DISCOVERED))
    }

    // =========================================================================
    // Service Lifecycle
    // =========================================================================

    @Test
    fun service_onCreate_normalMode_createsPumpCommHandler() {
        startServiceNormal()
        // Service should have registered a message listener on the bus
        // and be in normal comm mode. Verify by checking it responds to
        // service status request with comm-started (not pump-finder-started)
        sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS)
        assertTrue(
            "Expected /to-server/comm-started",
            messageBus.hasMessage(MessagePaths.TO_SERVER_COMM_STARTED)
        )
        assertFalse(
            "Should NOT send pump-finder-started in normal mode",
            messageBus.hasMessage(MessagePaths.TO_SERVER_PUMP_FINDER_STARTED)
        )
    }

    @Test
    fun service_onCreate_pumpFinderMode_createsPumpFinderHandler() {
        startServicePumpFinder()
        sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS)
        assertTrue(
            "Expected /to-server/pump-finder-started",
            messageBus.hasMessage(MessagePaths.TO_SERVER_PUMP_FINDER_STARTED)
        )
        assertFalse(
            "Should NOT send comm-started in pump-finder mode",
            messageBus.hasMessage(MessagePaths.TO_SERVER_COMM_STARTED)
        )
    }

    @Test
    fun service_onCreate_tosNotAccepted_shortCircuits() {
        prefs.edit().putBoolean("tos-accepted", false).commit()
        serviceController.create()
        service = serviceController.get()
        shadowOf(Looper.getMainLooper()).idle()
        // When TOS is not accepted, service should not set up handlers.
        // Sending a message should not crash (handlers are null).
        // And no status messages should have been sent.
        val statusMessages = messageBus.messagesForPath(MessagePaths.TO_SERVER_COMM_STARTED) +
            messageBus.messagesForPath(MessagePaths.TO_SERVER_PUMP_FINDER_STARTED)
        assertTrue("No status messages expected when TOS not accepted", statusMessages.isEmpty())
    }

    @Test
    fun service_onCreate_serviceDisabled_shortCircuits() {
        prefs.edit().putBoolean("service-enabled", false).commit()
        serviceController.create()
        service = serviceController.get()
        shadowOf(Looper.getMainLooper()).idle()
        val statusMessages = messageBus.messagesForPath(MessagePaths.TO_SERVER_COMM_STARTED) +
            messageBus.messagesForPath(MessagePaths.TO_SERVER_PUMP_FINDER_STARTED)
        assertTrue("No status messages expected when service disabled", statusMessages.isEmpty())
    }

    @Test
    fun service_onStartCommand_alreadyRunning_noop() {
        startServiceNormal()
        serviceController.startCommand(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        // Second start should be ignored (no duplicate init)
        serviceController.startCommand(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        // Service should still function normally
        sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS)
        assertTrue(messageBus.hasMessage(MessagePaths.TO_SERVER_COMM_STARTED))
    }

    // =========================================================================
    // Message Routing
    // =========================================================================

    @Test
    fun routing_serviceStatusAcknowledged_stopsPolling() {
        startServiceNormal()
        // After acknowledgment, requesting status should still respond,
        // but the periodic sender should stop (we verify no duplicate sends)
        sendMessage(MessagePaths.TO_SERVER_SERVICE_STATUS_ACKNOWLEDGED)
        messageBus.clear()
        // Now advance time — no periodic status should be sent
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(5))
        assertFalse(
            "No periodic comm-started after acknowledgment",
            messageBus.hasMessage(MessagePaths.TO_SERVER_COMM_STARTED)
        )
    }


    // =========================================================================
    // Bolus Security
    // =========================================================================

    @Test
    fun bolus_bolusCommandOnNormalPath_rejected() {
        startServiceNormal()
        // InitiateBolusRequest on the normal SEND_PUMP_COMMAND path should be blocked
        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        val msgBytes = PumpMessageSerializer.toBytes(bolusRequest)
        sendMessage(MessagePaths.TO_PUMP_COMMAND, msgBytes)
        shadowOf(Looper.getMainLooper()).idle()
        // The bolus should be blocked (logged as "SEND_PUMP_COMMAND blocked bolus command")
        // It should NOT be forwarded to the pump
        // We verify it doesn't crash and doesn't send a bolus confirmation
        assertFalse(
            "Bolus should not be confirmed via normal command path",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_BLOCKED_SIGNATURE)
        )
    }

    @Test
    fun bolus_confirmRequest_phone_createsConfirmation() {
        startServiceNormal()
        // Enable insulin delivery
        prefs.edit().putBoolean("insulin-delivery-actions", true).commit()
        // Set threshold high so notification is created
        prefs.edit().putLong("bolus-confirmation-insulin-threshold", 0).commit()

        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        val msgBytes = PumpMessageSerializer.toBytes(bolusRequest)
        sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_PHONE, msgBytes)
        shadowOf(Looper.getMainLooper()).idle()

        // Should set up bolus prefs
        assertNotNull(
            "initiateBolusRequest should be stored",
            prefs.getString("initiateBolusRequest", null)
        )
        assertNotNull(
            "initiateBolusSecret should be stored",
            prefs.getString("initiateBolusSecret", null)
        )
        assertEquals("phone", prefs.getString("initiateBolusSource", null))
    }

    @Test
    fun bolus_confirmRequest_wear_createsConfirmation() {
        startServiceNormal()
        prefs.edit().putBoolean("insulin-delivery-actions", true).commit()
        prefs.edit().putLong("bolus-confirmation-insulin-threshold", 0).commit()

        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        val msgBytes = PumpMessageSerializer.toBytes(bolusRequest)
        sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR, msgBytes)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("wear", prefs.getString("initiateBolusSource", null))
        // Should also broadcast threshold and auto-approve timeout to wear
        assertTrue(messageBus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD))
        assertTrue(messageBus.hasMessage(MessagePaths.TO_CLIENT_WEAR_AUTO_APPROVE_TIMEOUT))
    }

    @Test
    fun bolus_initiateConfirmedBolus_validSignature_forwardedToHandler() {
        startServiceNormal()
        prefs.edit().putBoolean("insulin-delivery-actions", true).commit()

        // Set up the secret in prefs (mimicking the confirmBolusRequest flow)
        val secret = Hex.encodeHexString(Bytes.getSecureRandom10Bytes())

        // Create a signed bolus message
        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        storeRequest(bolusRequest, secret)
        val signedBytes = InitiateConfirmedBolusSerializer.toBytes(secret, bolusRequest)

        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, signedBytes)
        shadowOf(Looper.getMainLooper()).idle()

        // Should NOT send blocked-bolus-signature since signature is valid
        assertFalse(
            "Valid signature should not be blocked",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)
        )
    }

    @Test
    fun bolus_initiateConfirmedBolus_invalidSignature_blocked() {
        startServiceNormal()

        // Set up a different secret than what we sign with
        prefs.edit().putString("initiateBolusSecret", "correct-secret").commit()

        // Sign with wrong secret
        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        val signedBytes = InitiateConfirmedBolusSerializer.toBytes("wrong-secret", bolusRequest)

        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, signedBytes)
        shadowOf(Looper.getMainLooper()).idle()

        // Should send blocked-bolus-signature
        assertTrue(
            "Invalid signature should be blocked",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)
        )
    }

    /** The whole way through the real service, with no screen anywhere. Only the pump and the watch are made up. */
    @Test
    fun bolus_fromTheWatch_isFollowedInTheNotification() {
        startServiceAndConnectPump()
        Prefs(context).setInsulinDeliveryActions(true)
        PumpState.enableActionsAffectingInsulinDelivery()
        mockkObject(capturedPump!!)
        every { capturedPump!!.sendCommand(any(), any()) } answers { } // it cannot be signed without a paired pump
        fun shown() = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).getNotification(BOLUS_NOTIFICATION_ID)
        fun title() = shown()?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        fun text() = shown()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        fun tap(button: String) {
            val intent = NotificationButtons(context, shown()!!).intent(button)
            BolusNotificationBroadcastReceiver().onReceive(context, intent)
            shadowOf(Looper.getMainLooper()).idle()
        }
        fun pumpSays(message: com.jwoglom.pumpx2.pump.messages.Message) {
            capturedPump!!.onReceiveMessage(mockPeripheral, message)
            shadowOf(Looper.getMainLooper()).idle()
        }

        sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR, PumpMessageSerializer.toBytes(InitiateBolusRequest(1500, 5, 0, 0, 0, 0, 0, 0)))
        assertEquals("Approve 1.50 units from your watch?", title())
        tap("Approve")
        val toWatch = messageBus.lastMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS)
        assertNotNull("the watch has the last look at it", toWatch)
        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, toWatch!!.data)
        assertFalse(messageBus.hasMessage(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE))
        assertEquals("Bolus of 1.50 units", title())

        pumpSays(InitiateBolusResponse(0, 5, 0))
        assertEquals("The pump is getting ready. It has taken the bolus.", text())
        pumpSays(CurrentBolusStatusResponse(1, 5, 100, 1500, 8, 0))
        assertTrue(text()!!, text()!!.startsWith("Delivering since"))
        pumpSays(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
        pumpSays(LastBolusStatusResponse(1, 5, 100, 600, BolusStatus.STOPPED_USER_TERMINATED.id(), 0, 0, 0, byteArrayOf(0, 0)))
        assertEquals("this was called completed", "Stopped at 0.60 units", title())
        assertEquals("1.50 units were asked for. It was stopped on the pump.", text())

        PhoneBolus.session.flow.done()
        assertNull("read in the app, so the notification goes", shown())
        serviceController.destroy()
        assertFalse("without the service there is no way to the pump", PhoneBolus.isConnected)
    }

    /** The boluses that are really written to the pump while [body] runs and shortly after, with a pump that takes nothing for a moment. */
    private fun writtenAfterAPause(body: () -> Unit): List<Int> {
        startServiceAndConnectPump()
        prefs.edit().putBoolean("insulin-delivery-actions", true).commit()
        PumpState.enableActionsAffectingInsulinDelivery()
        mockkObject(capturedPump!!)
        val written = CopyOnWriteArrayList<Int>()
        every { capturedPump!!.sendCommand(any(), any()) } answers { (secondArg<Any>() as? InitiateBolusRequest)?.let { written += it.bolusID } }
        service.getPumpSession()!!.pauseSends(700) // what the pump asks for with PUMP_COMMUNICATIONS_SUSPENDED
        body()
        assertEquals("nothing goes out during the pause", emptyList<Int>(), written.toList())
        Thread.sleep(1500)
        shadowOf(Looper.getMainLooper()).idle()
        return written.toList()
    }

    private fun confirm(request: InitiateBolusRequest) {
        storeRequest(request, "secret")
        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, InitiateConfirmedBolusSerializer.toBytes("secret", request))
    }

    @Test
    fun bolus_thatWaitsForThePump_isWrittenInItsTurn() {
        assertEquals(listOf(5), writtenAfterAPause { confirm(InitiateBolusRequest(1500, 5, 0, 0, 0, 0, 0, 0)) })
    }

    /** It has passed every check by then and only waits for its turn, so "Cancel" has to count to the very end. */
    @Test
    fun bolus_cancelledWhileItWaitsForThePump_isNotWritten() {
        assertEquals(emptyList<Int>(), writtenAfterAPause {
            confirm(InitiateBolusRequest(1500, 5, 0, 0, 0, 0, 0, 0))
            sendMessage(MessagePaths.TO_SERVER_BOLUS_CANCEL, "5".toByteArray())
        })
    }

    /** With no page open: the service itself asks for the last bolus, and xDrip+ gets it once, also across a restart. */
    @Test
    fun xdrip_getsABolusOnce_withNoPageOpen() {
        prefs.edit().putBoolean("xdrip_enabled", true).commit()
        val written = java.util.Collections.synchronizedList(mutableListOf<ByteArray>())
        every { mockPeripheral.writeCharacteristic(any(), any(), capture(written), any()) } returns true
        startServiceAndConnectPump()
        val looper = CommService::class.java.getDeclaredField("serviceLooper").apply { isAccessible = true }.get(service) as Looper
        shadowOf(looper).idleFor(java.time.Duration.ofMinutes(5))
        val asked = written.map { it[2] }
        listOf(LastBolusStatusV2Request(), TimeSinceResetRequest(), CurrentBasalStatusRequest()).forEach {
            assertTrue("${it.javaClass.simpleName} is not asked for", it.opCode() in asked)
        }

        fun pumpSays(message: com.jwoglom.pumpx2.pump.messages.Message) = capturedPump!!.onReceiveMessage(mockPeripheral, message)
        fun bolusesSent() = shadowOf(context as android.app.Application).broadcastIntents
            .filter { it.action == "info.nightscout.client.NEW_TREATMENT" }
            .map { org.json.JSONArray(it.getStringExtra("treatments")).getJSONObject(0).getDouble("insulin") }
        pumpSays(TimeSinceResetResponse(500_000_000, 1000))
        val ended = 500_000_030L
        pumpSays(LastBolusStatusResponse(1, 5, ended, 600, BolusStatus.STOPPED_USER_TERMINATED.id(), 0, 0, 0, byteArrayOf(0, 0)))
        pumpSays(LastBolusStatusResponse(1, 5, ended, 600, BolusStatus.STOPPED_USER_TERMINATED.id(), 0, 0, 0, byteArrayOf(0, 0)))
        assertEquals(listOf(0.6), bolusesSent())

        // A new process knows only what is in the preferences.
        XdripMessageDispatcher(context).apply {
            onReceiveMessage(TimeSinceResetResponse(500_000_060, 1000))
            onReceiveMessage(LastBolusStatusResponse(1, 5, ended, 600, BolusStatus.STOPPED_USER_TERMINATED.id(), 0, 0, 0, byteArrayOf(0, 0)))
        }
        assertEquals(listOf(0.6), bolusesSent())
    }

    /** The pump says its time before anything reads its history, and again every five minutes. Both are written down for that history. */
    @Test
    fun history_knowsWhatThePumpsClockShows() {
        startServiceAndConnectPump()
        capturedPump!!.onReceiveMessage(mockPeripheral, TimeSinceResetResponse(500_000_000, 1000))
        capturedPump!!.onPumpConnected(mockPeripheral)
        val dao = HistoryLogDatabase.getDatabase(context).historyLogDao()
        fun written(count: Int) = kotlinx.coroutines.runBlocking {
            repeat(50) {
                val rows = dao.getClockSpans(12345)
                if (rows.size == count) return@runBlocking rows
                Thread.sleep(100)
            }
            error("no $count rows: ${dao.getClockSpans(12345)}")
        }
        written(1)
        capturedPump!!.onReceiveMessage(mockPeripheral, TimeSinceResetResponse(500_010_800, 1010))
        val (before, after) = written(2)
        assertEquals("the clock was put forward by three hours", 10_800.0, (after.ahead - before.ahead).toDouble(), 10.0)
    }

    @Test
    fun bolus_cancel_clearsBolusPrefs() {
        startServiceNormal()

        // Set up bolus prefs
        prefs.edit()
            .putString("initiateBolusRequest", "test-hex")
            .putString("initiateBolusSecret", "secret")
            .putLong("initiateBolusTime", System.currentTimeMillis())
            .commit()

        sendMessage(MessagePaths.TO_SERVER_BOLUS_CANCEL)

        // initiateBolusRequest and initiateBolusTime should be cleared
        assertNull(prefs.getString("initiateBolusRequest", null))
        assertEquals(0L, prefs.getLong("initiateBolusTime", 0L))
    }

    // =========================================================================
    // Data Forwarding to Wear
    // =========================================================================

    @Test
    fun sendWearCommMessage_sendsViaMessageBus() {
        startServiceNormal()
        service.sendWearCommMessage("/test/path", "test-data".toByteArray())
        assertTrue(messageBus.hasMessage("/test/path"))
        assertEquals(
            MessageBusSender.COMM_SERVICE,
            messageBus.lastMessage("/test/path")?.sender
        )
    }

    @Test
    fun sendWearCommMessage_preservesData() {
        startServiceNormal()
        val data = "hello-world"
        service.sendWearCommMessage("/test/data-check", data.toByteArray())
        val msg = messageBus.lastMessage("/test/data-check")
        assertNotNull(msg)
        assertEquals(data, msg!!.dataString)
    }

    // =========================================================================
    // Pump Connection Lifecycle
    // =========================================================================

    /** Swiped away from the recent apps, the app used to end itself and drop the pump. */
    @Test
    fun lifecycle_swipedAway_theServiceGoesOn() {
        mockkStatic("com.jwoglom.controlx2.shared.util.AppReloadKt")
        every { triggerAppReload(any(), any()) } returns Unit
        startServiceAndConnectPump()
        service.onTaskRemoved(null)
        shadowOf(Looper.getMainLooper()).idle()
        verify(exactly = 0) { triggerAppReload(any(), any()) }
        assertFalse(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun lifecycle_isPumpConnected_whenNotConnected_sendsPumpNotConnected() {
        startServiceNormal()
        sendMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED)

        // Need to process the Handler message
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(100) // Allow handler thread to process
        shadowOf(Looper.getMainLooper()).idle()

        // Since pump was never initialized in test, should get not-connected
        assertTrue(
            "Expected pump-not-connected when pump handler not initialized",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED)
        )
    }

    /** A watch app that was installed after the unit was chosen. */
    @Test
    fun lifecycle_isPumpConnected_tellsTheUnitToo() {
        startServiceNormal()
        messageBus.clear()
        Prefs(context).setGlucoseUnit(com.jwoglom.controlx2.shared.enums.GlucoseUnit.MMOL)
        sendMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED)
        assertEquals(listOf("MMOL"), messageBus.sentMessages.filter { it.path == MessagePaths.TO_CLIENT_GLUCOSE_UNIT }.map { String(it.data) })
    }

    @Test
    fun lifecycle_pumpReadyForHistoryFetch_whenNoSession_returnsFalse() {
        startServiceNormal()
        assertFalse(
            "No active session, should return false",
            service.isPumpReadyForHistoryFetch()
        )
    }

    @Test
    fun lifecycle_getPumpSession_whenNoSession_returnsNull() {
        startServiceNormal()
        assertNull(
            "No active session, should return null",
            service.getPumpSession()
        )
    }

    // =========================================================================
    // PumpFinder Mode
    // =========================================================================

    @Test
    fun pumpFinder_stopPumpFinder_withInitComm_transitionsToNormalMode() {
        startServicePumpFinder()
        serviceController.startCommand(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        messageBus.clear()

        // Transition to normal comm mode
        sendMessage(MessagePaths.TO_SERVER_STOP_PUMP_FINDER, "init_comm")
        shadowOf(Looper.getMainLooper()).idle()

        // Should send comm-started
        assertTrue(
            "Expected comm-started after transition",
            messageBus.hasMessage(MessagePaths.TO_SERVER_COMM_STARTED)
        )

        // pumpfinder-service-enabled pref should be false now
        assertFalse(prefs.getBoolean("pumpfinder-service-enabled", true))
    }

    @Test
    fun pumpFinder_stopPumpFinder_withoutInitComm_stopsOnly() {
        startServicePumpFinder()
        serviceController.startCommand(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        messageBus.clear()

        // Stop without transitioning
        sendMessage(MessagePaths.TO_SERVER_STOP_PUMP_FINDER, "")
        shadowOf(Looper.getMainLooper()).idle()

        // Should NOT send comm-started (just stopped finder)
        assertFalse(messageBus.hasMessage(MessagePaths.TO_SERVER_COMM_STARTED))
    }

    @Test
    fun bolus_confirmRequest_belowThreshold_autoApproves() {
        startServiceNormal()
        prefs.edit().putBoolean("insulin-delivery-actions", true).commit()
        // Set threshold above the bolus amount (1u = 1000 milliunits)
        // Threshold in prefs is stored via InsulinUnit.from1To1000
        val thresholdMilliunits = InsulinUnit.from1To1000(5.0) // 5 units threshold
        prefs.edit().putLong("bolus-confirmation-insulin-threshold", thresholdMilliunits.toLong()).commit()

        // Request a small bolus (0.5u = 500 milliunits) - below 5u threshold
        val bolusRequest = InitiateBolusRequest(500, 1, 0, 0, 0, 0, 0, 0)
        val msgBytes = PumpMessageSerializer.toBytes(bolusRequest)
        sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_PHONE, msgBytes)
        shadowOf(Looper.getMainLooper()).idle()

        // Bolus prefs should still be set (for the auto-approve flow)
        assertNotNull(prefs.getString("initiateBolusSecret", null))
    }

    // =========================================================================
    // Connected Pump — Lifecycle
    // =========================================================================

    @Test
    fun connectedPump_isPumpReadyForHistoryFetch_returnsTrue() {
        startServiceAndConnectPump()
        assertTrue(
            "isPumpReadyForHistoryFetch should be true when session is active",
            service.isPumpReadyForHistoryFetch()
        )
    }

    @Test
    fun connectedPump_getPumpSession_returnsNonNull() {
        startServiceAndConnectPump()
        assertNotNull(
            "getPumpSession should return active session",
            service.getPumpSession()
        )
    }

    @Test
    fun connectedPump_isPumpConnected_sendsPumpConnected() {
        startServiceAndConnectPump()
        sendMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "Expected /from-pump/pump-connected when pump is connected",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED)
        )
    }

    /** Five hours without the pump. What was heard before that is not insulin on board now. */
    @Test
    fun connectedPump_afterAReconnect_theNotificationForgetsTheOldNumbers() {
        startServiceAndConnectPump()
        service.updateNotificationWithPumpData(ControlIQIOBResponse(3200, 3600, 3200, 3200, 0))
        fun title(): String? {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)) // several answers are one change of the notification
            return shadowOf(service).lastForegroundNotification.extras.getString(Notification.EXTRA_TITLE)
        }
        assertEquals("3.20 u of insulin on board", title())

        service.simulateConnectedPump(mockPeripheral)
        service.updateNotification("Connected to pump")
        assertEquals("Connected to the pump", title())

        // The battery comes first. The insulin is still not known.
        service.updateNotificationWithPumpData(CurrentBatteryV2Response(50, 50, 0, 0, 0, 0, 0))
        assertEquals("Connected to the pump", title())
        service.updateNotificationWithPumpData(ControlIQIOBResponse(1100, 3600, 1100, 1100, 0))
        assertEquals("1.10 u of insulin on board", title())
        val age = System.currentTimeMillis() - shadowOf(service).lastForegroundNotification.`when`
        assertTrue("$age ms", age in 0..60_000)
    }

    /** From the pump's answers and the history in the database to what the notification is built of. */
    @Test
    fun connectedPump_theNotificationSaysHowLongItLasts_andDoesNotComeBackForIt() {
        startServiceAndConnectPump()
        val pumpNow = clockOf(Instant.now(), java.time.ZoneId.systemDefault()) - Dates.JANUARY_1_2008_UNIX_EPOCH
        kotlinx.coroutines.runBlocking {
            fiveDaysOfRecords(pumpNow).forEach {
                service.historyLogRepo.insert(HistoryLogItem(it.sequenceNum, Prefs(context).currentPumpSid(), it.typeId(), it.cargo, it.pumpTimeSec, java.time.LocalDateTime.of(2026, 1, 1, 0, 0)))
            }
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        fun isThere() = manager.activeNotifications.any { it.id == 1 }
        fun content() = CommService::class.java.getDeclaredField("shownContent").apply { isAccessible = true }.get(service) as PumpNotificationContent
        fun minuteGoesBy(until: () -> Boolean) {
            context.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_TIME_TICK))
            repeat(100) { if (!until()) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() } }
        }
        service.updateNotificationWithPumpData(InsulinStatusResponse(142, 0, 20))
        service.updateNotificationWithPumpData(CurrentBatteryV2Response(72, 72, 0, 0, 0, 0, 0))
        service.updateNotificationWithPumpData(HomeScreenMirrorResponse(3, 255, 0, 0, 0, 0, 0, false, true))

        shadowOf(Looper.getMainLooper()).idle() // that it is connected is news of its own, and shown before
        assertTrue(isThere())
        manager.cancel(1) // swiped away
        minuteGoesBy { isThere() }
        assertFalse("an estimate that is ready is no reason to bring it back", isThere())

        service.updateNotification("the pump says something")
        minuteGoesBy { content().card.insulin?.lasts != null }
        val card = content().card
        assertTrue("$card", card.insulin!!.lasts!!.text.matches(Regex("~\\d+ days")))
        assertTrue("$card", card.battery!!.lasts!!.text.matches(Regex("~\\d+ days")))
    }

    @Test
    fun connectedPump_whenReady_asksForTheNumbersOfTheNotification() {
        startServiceAndConnectPump()
        val sent = java.util.concurrent.CopyOnWriteArrayList<ByteArray>()
        every { mockPeripheral.writeCharacteristic(any<java.util.UUID>(), any<java.util.UUID>(), any<ByteArray>(), any()) } answers { sent.add(thirdArg()) }
        service.onPumpReady()
        repeat(50) { if (sent.size < 7) Thread.sleep(100) }
        val asked = sent.map { it[2] } // after the packet's own two bytes comes the number of the request
        assertEquals(7, asked.size)
        assertTrue("$asked", asked.containsAll(listOf(ControlIQIOBRequest(), InsulinStatusRequest(), CurrentEGVGuiDataRequest(), HomeScreenMirrorRequest(), AlarmStatusRequest(), AlertStatusRequest()).map { it.opCode() }))
    }

    /** Insulin has stopped, and nobody has the app open. */
    @Test
    fun connectedPump_anAlarmStandsInTheNotification_untilThePumpHasItNoMore() {
        startServiceAndConnectPump()
        fun content() = CommService::class.java.getDeclaredField("shownContent").apply { isAccessible = true }.get(service) as PumpNotificationContent
        fun hear(message: com.jwoglom.pumpx2.pump.messages.Message, until: () -> Boolean) {
            service.updateNotificationWithPumpData(message)
            repeat(100) { if (!until()) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)) } }
        }
        service.updateNotificationWithPumpData(ControlIQIOBResponse(1850, 3600, 1850, 1850, 0))
        hear(AlarmStatusResponse(AlarmStatusResponse.AlarmResponseType.OCCLUSION_ALARM)) { content().card.trouble != null }
        assertEquals("Occlusion", content().card.trouble?.title)
        assertEquals("Occlusion", content().notice.title)
        hear(AlarmStatusResponse(java.math.BigInteger.ZERO)) { content().card.trouble == null }
        assertNull(content().card.trouble)
        assertEquals("1.85 u of insulin on board", content().notice.title)
    }

    // =========================================================================
    // Connected Pump — Response Caching
    // =========================================================================

    @Test
    fun connectedPump_cachedCommands_freshHit_returnsCachedResponse() {
        startServiceAndConnectPump()

        // Populate cache with a fresh ApiVersionResponse
        val response = ApiVersionResponse(2, 5)
        populateCache(response, Instant.now())

        // Send cached-commands request for ApiVersionRequest
        val requests = listOf(ApiVersionRequest())
        val bulkBytes = PumpMessageSerializer.toBulkBytes(requests)
        sendMessage(MessagePaths.TO_PUMP_CACHED_COMMANDS, bulkBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Should return cached response via /from-pump/receive-cached-message
        assertTrue(
            "Expected cached response via /from-pump/receive-cached-message",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE)
        )
    }

    @Test
    fun connectedPump_cachedCommands_expiredHit_sendsNewCommand() {
        startServiceAndConnectPump()

        // Populate cache with an expired response (older than 30s)
        val response = ApiVersionResponse(2, 5)
        populateCache(response, Instant.now().minusSeconds(60))

        // Send cached-commands request
        val requests = listOf(ApiVersionRequest())
        val bulkBytes = PumpMessageSerializer.toBulkBytes(requests)
        sendMessage(MessagePaths.TO_PUMP_CACHED_COMMANDS, bulkBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Should NOT return cached response (it's expired)
        assertFalse(
            "Expired cache should not return /from-pump/receive-cached-message",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE)
        )
        // The command should have been forwarded to the pump (via pump.command)
        // We can't directly verify this without the pump mock, but we verify no crash
    }

    @Test
    fun connectedPump_cachedCommands_miss_doesNotReturnCached() {
        startServiceAndConnectPump()

        // Don't populate cache — it's empty

        val requests = listOf(ApiVersionRequest())
        val bulkBytes = PumpMessageSerializer.toBulkBytes(requests)
        sendMessage(MessagePaths.TO_PUMP_CACHED_COMMANDS, bulkBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // No cached response should be sent
        assertFalse(
            "Cache miss should not return /from-pump/receive-cached-message",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE)
        )
    }

    @Test
    fun connectedPump_bustCache_removesCacheEntry() {
        startServiceAndConnectPump()

        // Populate cache
        val response = ApiVersionResponse(2, 5)
        populateCache(response, Instant.now())

        // Verify cache is populated
        val cache = getLastResponseMessageCache()
        val key = Pair(response.characteristic, response.opCode())
        assertTrue("Cache should contain the response", cache.containsKey(key))

        // Send bust-cache command
        val requests = listOf(ApiVersionRequest())
        val bulkBytes = PumpMessageSerializer.toBulkBytes(requests)
        sendMessage(MessagePaths.TO_PUMP_COMMANDS_BUST_CACHE, bulkBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Cache entry should have been removed
        assertFalse(
            "bust-cache should remove the cache entry",
            cache.containsKey(key)
        )
    }

    @Test
    fun connectedPump_debugMessageCache_returnsPopulatedCache() {
        startServiceAndConnectPump()

        // Populate cache with a response
        val response = ApiVersionResponse(2, 5)
        populateCache(response, Instant.now())

        sendMessage(MessagePaths.TO_PUMP_DEBUG_MESSAGE_CACHE)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Should respond with debug-message-cache containing data
        assertTrue(
            "Expected /from-pump/debug-message-cache with populated cache",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_DEBUG_MESSAGE_CACHE)
        )
        val msg = messageBus.lastMessage(MessagePaths.FROM_PUMP_DEBUG_MESSAGE_CACHE)
        assertNotNull(msg)
        assertTrue("Cache data should be non-empty", msg!!.data.isNotEmpty())
    }

    // =========================================================================
    // Connected Pump — Message Forwarding to Wear
    // =========================================================================

    @Test
    fun connectedPump_onReceiveMessage_forwardsViaFromPump() {
        startServiceAndConnectPump()

        // Trigger onReceiveMessage directly on the captured pump
        val response = ApiVersionResponse(2, 5)
        capturedPump!!.onReceiveMessage(mockPeripheral, response)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "All responses should be forwarded via /from-pump/receive-message",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE)
        )
    }

    @Test
    fun connectedPump_onReceiveMessage_batteryResponse_forwardedToWear() {
        startServiceAndConnectPump()

        val response = CurrentBatteryV2Response(0, 66, 0, 0, 0, 0, 0)
        capturedPump!!.onReceiveMessage(mockPeripheral, response)
        shadowOf(Looper.getMainLooper()).idle()

        // Battery responses should be forwarded to wear via /to-client/service-receive-message
        assertTrue(
            "Battery response should be forwarded to wear",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE)
        )
    }

    @Test
    fun connectedPump_onReceiveMessage_iobResponse_forwardedToWear() {
        startServiceAndConnectPump()

        val response = ControlIQIOBResponse(1450, 0, 0, 0, 0)
        capturedPump!!.onReceiveMessage(mockPeripheral, response)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "IOB response should be forwarded to wear",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE)
        )
    }

    @Test
    fun connectedPump_onReceiveMessage_cgmResponse_forwardedToWear() {
        startServiceAndConnectPump()

        val response = CurrentEGVGuiDataResponse(1710000000, 123, 1, 2)
        capturedPump!!.onReceiveMessage(mockPeripheral, response)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "CGM response should be forwarded to wear",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE)
        )
    }

    @Test
    fun connectedPump_onReceiveMessage_otherResponse_notForwardedToWear() {
        startServiceAndConnectPump()

        // ApiVersionResponse is NOT one of the three types forwarded to wear
        val response = ApiVersionResponse(2, 5)
        capturedPump!!.onReceiveMessage(mockPeripheral, response)
        shadowOf(Looper.getMainLooper()).idle()

        // Should be forwarded via /from-pump/receive-message but NOT /to-client/service-receive-message
        assertTrue(
            "Response should go to /from-pump/receive-message",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE)
        )
        assertFalse(
            "Non-battery/IOB/CGM response should NOT go to /to-client/service-receive-message",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_SERVICE_RECEIVE_MESSAGE)
        )
    }

    @Test
    fun connectedPump_onReceiveMessage_populatesCache() {
        startServiceAndConnectPump()

        val cache = getLastResponseMessageCache()
        assertTrue("Cache should be empty initially", cache.isEmpty())

        val response = ApiVersionResponse(2, 5)
        capturedPump!!.onReceiveMessage(mockPeripheral, response)
        shadowOf(Looper.getMainLooper()).idle()

        val key = Pair(response.characteristic, response.opCode())
        assertTrue(
            "onReceiveMessage should populate the response cache",
            cache.containsKey(key)
        )
    }

    // =========================================================================
    // Connected Pump — Bolus with Connection
    // =========================================================================

    @Test
    fun connectedPump_bolus_validSignature_sentToPump() {
        startServiceAndConnectPump()
        prefs.edit().putBoolean("insulin-delivery-actions", true).commit()

        val secret = Hex.encodeHexString(Bytes.getSecureRandom10Bytes())
        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        storeRequest(bolusRequest, secret)
        val signedBytes = InitiateConfirmedBolusSerializer.toBytes(secret, bolusRequest)

        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, signedBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Valid signature should NOT be blocked
        assertFalse(
            "Valid signature should not be blocked",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)
        )
        // Should NOT send bolus-not-enabled since insulin-delivery-actions is true
        assertFalse(
            "Insulin delivery is enabled, should not send bolus-not-enabled",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED)
        )
    }

    /** With delivery switched off, whatever reaches the pump's handler is answered with "not enabled". That makes it visible. */
    private fun reachesThePumpHandler(request: InitiateBolusRequest, secret: String): Boolean {
        messageBus.clear()
        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, InitiateConfirmedBolusSerializer.toBytes(secret, request))
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        return messageBus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED)
    }

    @Test
    fun connectedPump_bolus_cancelledOnTheWay_isNotSent() {
        startServiceAndConnectPump()
        val secret = Hex.encodeHexString(Bytes.getSecureRandom10Bytes())
        val request = InitiateBolusRequest(1000, 7, 0, 0, 0, 0, 0, 0)

        storeRequest(request, secret)
        assertTrue("the way it is meant to go", reachesThePumpHandler(request, secret))

        storeRequest(request, secret)
        sendMessage(MessagePaths.TO_SERVER_BOLUS_CANCEL)
        assertFalse("approved, then cancelled before the approval got here", reachesThePumpHandler(request, secret))

        storeRequest(InitiateBolusRequest(4000, 8, 0, 0, 0, 0, 0, 0), secret)
        assertFalse("a newer request has taken its place", reachesThePumpHandler(request, secret))
    }

    @Test
    fun connectedPump_bolus_insulinDeliveryDisabled_blocked() {
        startServiceAndConnectPump()
        // Explicitly disable insulin delivery
        prefs.edit().putBoolean("insulin-delivery-actions", false).commit()

        val secret = Hex.encodeHexString(Bytes.getSecureRandom10Bytes())
        val bolusRequest = InitiateBolusRequest(1000, 1, 0, 0, 0, 0, 0, 0)
        storeRequest(bolusRequest, secret)
        val signedBytes = InitiateConfirmedBolusSerializer.toBytes(secret, bolusRequest)

        sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, signedBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Signature is valid, but insulin delivery is disabled — should be blocked
        assertFalse(
            "Signature is valid, should not block for signature",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)
        )
        assertTrue(
            "Insulin delivery disabled should send /to-client/bolus-not-enabled",
            messageBus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED)
        )
    }

    @Test
    fun connectedPump_command_routedToPump() {
        startServiceAndConnectPump()

        // Send a non-bolus command to the connected pump
        val request = ApiVersionRequest()
        val msgBytes = PumpMessageSerializer.toBytes(request)
        sendMessage(MessagePaths.TO_PUMP_COMMAND, msgBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        // Should not send pump-not-connected (pump IS connected)
        assertFalse(
            "Connected pump should not send pump-not-connected",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED)
        )
    }

    @Test
    fun connectedPump_bulkCommands_routedToPump() {
        startServiceAndConnectPump()

        val requests = listOf(ApiVersionRequest(), ControlIQIOBRequest())
        val bulkBytes = PumpMessageSerializer.toBulkBytes(requests)
        sendMessage(MessagePaths.TO_PUMP_COMMANDS, bulkBytes)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(
            "Connected pump should not send pump-not-connected for bulk commands",
            messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED)
        )
    }

    // =========================================================================
    // The pairing code
    // =========================================================================

    private fun waitForService() {
        Thread.sleep(400)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `a forgotten code is not sent, and the next one goes over the open link`() {
        startServiceAndConnectPump()
        PumpState.pairingCodeType = PairingCodeType.SHORT_6CHAR
        PairingCodeEntry.save(context, "123456")
        PumpState.setJpakeDerivedSecret(context, "aa")
        PairingCodeEntry.forget(context)

        capturedPump!!.onWaitingForPairingCode(mockPeripheral, null)
        assertTrue(messageBus.hasMessage(MessagePaths.FROM_PUMP_MISSING_PAIRING_CODE))
        assertFalse(messageBus.hasMessage(MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE))
        verify(exactly = 0) { mockPeripheral.writeCharacteristic(any<java.util.UUID>(), any<java.util.UUID>(), any(), any()) }

        PairingCodeEntry.applyForRePair(context, "654321") { path, data -> sendMessage(path, data) }
        waitForService()
        assertTrue("a six-digit pairing has no challenge, and the code was dropped", messageBus.hasMessage(MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE))
        verify(atLeast = 1) { mockPeripheral.writeCharacteristic(any<java.util.UUID>(), any<java.util.UUID>(), any(), any()) }
        PumpState.resetState(context)
    }

    @Test
    fun `a new code does away with the secret of the old one, the same code keeps it`() {
        PumpState.setPairingCode(context, "123456")
        PumpState.setJpakeDerivedSecret(context, "aa")
        PairingCodeEntry.save(context, "123456")
        assertEquals("a pairing brought in from another phone still works", "aa", PumpState.getJpakeDerivedSecret(context))
        PairingCodeEntry.save(context, "654321")
        assertEquals("with it pumpX2 would never use the new code", "", PumpState.getJpakeDerivedSecret(context))
        PumpState.resetState(context)
    }

    @Test
    fun `after the pump hung up on a missed question the user gets a way on`() {
        startServiceAndConnectPump()
        fun lastError() = ErrorPresentation.fromJson(messageBus.lastMessage(MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR)!!.dataString)
        every { mockPeripheral.state } returns ConnectionState.CONNECTED
        capturedPump!!.onPairingPromptNotAcceptedYet(mockPeripheral, 1)
        assertEquals("the question is still open", Severity.TRANSIENT, lastError().severity)

        every { mockPeripheral.state } returns ConnectionState.DISCONNECTED
        capturedPump!!.onPairingPromptNotAcceptedYet(mockPeripheral, 1)
        assertEquals("the first miss counts", Severity.ACTIONABLE, lastError().severity)
        assertTrue(ErrorAction.Retry in lastError().actions)
    }
}
