package com.jwoglom.controlx2

import java.time.Duration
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
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ApiVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQIOBRequest
import com.jwoglom.pumpx2.shared.Hex
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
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
import com.welie.blessed.BluetoothPeripheral
import java.time.Instant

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
class HomeServiceReviewTest {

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
        startServiceNormal()
        serviceController.startCommand(0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(500) // Let handler thread process INIT_PUMP_COMM
        shadowOf(Looper.getMainLooper()).idle()

        // At this point, INIT_PUMP_COMM has created the Pump and called startScan()
        // Our mock captured the pump reference via getInstance()
        assertNotNull("Pump should have been captured via TandemBluetoothHandler.getInstance()", capturedPump)

        // Use the @VisibleForTesting method to set up connected state
        service.simulateConnectedPump(mockPeripheral)

        messageBus.clear()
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


    /** The service was started again by Android and is connected. Then the app is opened. */
    @Test
    fun anAppOpenedLaterLearnsThatThePumpIsConnected() {
        startServiceAndConnectPump()
        // All that MainActivity asks when it opens (onResume), waiting for the handler thread to answer.
        sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS)
        Thread.sleep(500)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("answers: ${messageBus.sentMessages}", messageBus.hasMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED))
    }

    @Test
    fun afterAReconnectTheNotificationDoesNotCallOldInsulinNew() {
        startServiceAndConnectPump()
        service.updateNotificationWithPumpData(ControlIQIOBResponse(3200, 3600, 3200, 3200, 0))
        // Five hours without the pump.
        val heard = Instant.now().minus(Duration.ofHours(5))
        val data = CommService::class.java.getDeclaredField("currentPumpData").apply { isAccessible = true }.get(service)
        for (f in listOf("lastMessageTime", "connectionTime")) data.javaClass.getDeclaredField(f).apply { isAccessible = true }.set(data, heard)
        service.simulateConnectedPump(mockPeripheral)
        service.updateNotification("Connected to pump")
        val n = shadowOf(service).lastForegroundNotification
        val title = n.extras.getString(Notification.EXTRA_TITLE)
        val age = Duration.ofMillis(System.currentTimeMillis() - n.`when`)
        assertTrue("\"$title\", said to be ${age.toMinutes()} min old, is 5 h old", title?.contains("on board") != true || age.toHours() >= 4)
    }
}
