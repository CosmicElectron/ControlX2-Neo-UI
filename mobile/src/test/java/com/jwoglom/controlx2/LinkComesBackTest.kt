package com.jwoglom.controlx2

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.pump.BleChangeReceiver
import com.jwoglom.controlx2.pump.DATA_GAP_NOTIFICATION_ID
import com.jwoglom.controlx2.pump.PumpCommHandler
import com.jwoglom.controlx2.pump.PumpContact
import com.jwoglom.controlx2.shared.CommServiceCodes
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.testutil.PretendedTandemApp
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.jwoglom.pumpx2.pump.messages.Packetize
import com.welie.blessed.BluetoothPeripheral
import com.welie.blessed.BondState
import com.welie.blessed.ConnectionState
import com.welie.blessed.HciStatus
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** The service and the one loop in it, with a pretended Bluetooth handler and Robolectric's clock. What the loop decides on its own is in PumpLinkLoopTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinkComesBackTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = shadowOf(context as Application)
    private val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val nearby = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    /** The manifest declares it for this app's signature only, and a phone grants it when the app is installed. */
    private val notExported = "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    private val bus = RecordingMessageBus()
    private val library: TandemBluetoothHandler = mockk(relaxed = true)
    private val peripheral: BluetoothPeripheral = mockk(relaxed = true)
    private lateinit var pump: TandemPump
    private var starts = 0
    private val controller by lazy { Robolectric.buildService(CommService::class.java) }
    private val service get() = controller.get()

    @Before
    fun aPairedPump() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(context).apply { setTosAccepted(true); setServiceEnabled(true); setPumpSetupComplete(true); setAppSetupComplete(true); setPumpFinderServiceEnabled(false) }
        app.grantPermissions(*nearby, notExported)
        shadowOf(adapter).setEnabled(true)
        MessageBusFactory.setInstanceForTesting(bus)
        mockkStatic(TandemBluetoothHandler::class)
        every { TandemBluetoothHandler.getInstance(any(), any(), any()) } answers { pump = secondArg(); library }
        every { library.startScan() } answers { starts++ }
        every { peripheral.name } returns "tslim X2 ***789"
        every { peripheral.state } returns ConnectionState.CONNECTED
        PumpState.setPairingCode(context, "123456")
    }

    @After
    fun tearDown() {
        controller.destroy()
        MessageBusFactory.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun start() {
        controller.create().startCommand(0, 1)
        pass(0)
    }

    private fun pass(seconds: Long) {
        shadowOf(CommService::class.java.getDeclaredField("serviceLooper").apply { isAccessible = true }.get(service) as Looper).idleFor(Duration.ofSeconds(seconds))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun says(path: String, data: String = "") {
        service.handleMessageReceived(path, data.toByteArray(), "test")
        pass(0)
    }

    private fun fails() = pump.onPumpCriticalError(peripheral, TandemError.BT_CONNECTION_FAILED)
    private fun isWanted() = pump.onPumpDiscovered(peripheral, null, PumpReadyState.UNKNOWN)
    private fun state() = bus.sentMessages.lastOrNull { it.path == MessagePaths.FROM_PUMP_LINK_STATE }?.let { LinkState.of(it.dataString) }

    private fun bluetooth(isOn: Boolean) {
        shadowOf(adapter).setEnabled(isOn)
        context.sendBroadcast(Intent(BluetoothAdapter.ACTION_STATE_CHANGED).putExtra(BluetoothAdapter.EXTRA_STATE, if (isOn) BluetoothAdapter.STATE_ON else BluetoothAdapter.STATE_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        pass(0)
    }

    @Test
    fun aFailureIsFollowedByANewTry() {
        start()
        assertEquals(1, starts)
        assertTrue(isWanted())
        fails()
        assertFalse("the library's own try after 5 s is not a second one beside ours", isWanted())
        pass(5)
        assertEquals(1, starts)
        pass(2)
        assertEquals(2, starts)
        assertEquals(LinkState.TRYING, state())
        assertTrue(isWanted())
    }

    @Test
    fun tenFailuresMakeTenTriesAndNoMore() {
        start()
        repeat(10) { n ->
            assertEquals(n + 1, starts)
            fails()
            pass(125) // longer than the longest pause
        }
        assertEquals(11, starts)
        assertTrue(isWanted())
        pass(12 * 3600)
        assertEquals("now Android waits for the pump", 11, starts)
    }

    @Test
    fun aSuccessEndsIt() {
        start()
        fails()
        pass(7)
        assertEquals(2, starts)
        service.simulateConnectedPump(peripheral)
        pass(3600)
        assertEquals(2, starts)
        assertEquals(LinkState.CONNECTED, state())
        assertTrue("a link that stood is taken up at once", pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS))
        assertEquals("by the library, and by nobody else", 2, starts)
        assertEquals(LinkState.TRYING, state())
    }

    /** The link is made and falls before the pump has answered. After the third time the library stops, and only says that a question was missed. */
    private fun fallsBeforeItIsReady(bond: BondState) {
        isWanted()
        every { peripheral.state } returns ConnectionState.CONNECTED
        Packetize.txId.increment() // as if another app had signed on, so that nothing is sent to the pretended pump
        try {
            pump.onInitialPumpConnection(peripheral)
        } finally {
            Packetize.txId.reset()
        }
        every { peripheral.state } returns ConnectionState.DISCONNECTED
        every { peripheral.bondState } returns bond
        pump.onPairingPromptNotAcceptedYet(peripheral, 3)
    }

    @Test
    fun aPumpThatFallsBeforeItIsReadyIsTriedAgainMoreAndMoreSlowly() {
        PumpState.setJpakeDerivedSecret(context, "aa")
        start()
        for (pause in listOf(6L, 12, 24, 48)) {
            val before = starts
            fallsBeforeItIsReady(BondState.BONDED)
            pass(pause - 1)
            assertEquals("not within $pause s", before, starts)
            pass(2)
            assertEquals("after $pause s", before + 1, starts)
        }
        PumpState.resetState(context)
    }

    @Test
    fun aMissedQuestionOfAFirstPairingWaitsForTheUser() {
        start()
        fallsBeforeItIsReady(BondState.NONE)
        pass(3600)
        assertEquals(1, starts)
        assertEquals(LinkState.WAITS_FOR_USER, state())
    }

    /** A timer of the service stands still while the phone sleeps. The alarm is this app's own, and it arrives on an older Android too. */
    @Test
    @Config(sdk = [31, 35])
    fun aSleepingPhoneIsWokenForTheNextTry() {
        start()
        fails()
        shadowOf(Looper.getMainLooper()).idle()
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter { it.operation != null }
        assertEquals("one alarm", 1, alarms.count { shadowOf(it.operation).savedIntent.action == "com.jwoglom.controlx2.TRY_THE_PUMP_AGAIN" })
        alarms.first { shadowOf(it.operation).savedIntent.action == "com.jwoglom.controlx2.TRY_THE_PUMP_AGAIN" }.operation!!.send()
        shadowOf(Looper.getMainLooper()).idle()
        pass(0)
        assertEquals(2, starts)
        pass(7)
        assertEquals("the timer beside it does not count twice", 2, starts)
    }

    private fun alarmReceiver() = app.registeredReceivers.single { it.intentFilter.hasAction("com.jwoglom.controlx2.TRY_THE_PUMP_AGAIN") }

    /** Another app cannot make this one try. Before Android 13 only a permission of this app's own keeps it out. */
    @Test
    @Config(sdk = [31])
    fun olderAndroidLetsNobodyElseSetOffTheAlarm() {
        start()
        fails()
        assertEquals(notExported, alarmReceiver().broadcastPermission)
    }

    @Test
    fun nobodyElseCanSetOffTheAlarm() {
        start()
        fails()
        assertEquals(Context.RECEIVER_NOT_EXPORTED, alarmReceiver().flags and (Context.RECEIVER_EXPORTED or Context.RECEIVER_NOT_EXPORTED))
    }

    // --- A refused pairing ---

    private fun refusedStaysRefused() {
        assertTrue("the code is given up", PumpState.getPairingCode(context).isNullOrBlank())
        assertEquals(LinkState.CODE_REFUSED, state())
        assertTrue(bus.hasMessage(MessagePaths.FROM_PUMP_INVALID_PAIRING_CODE))
        val before = starts
        assertFalse(pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS))
        pass(3600)
        says(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED)
        bluetooth(false)
        bluetooth(true)
        pass(24 * 3600)
        assertEquals("nothing is tried", before, starts)
        assertFalse(isWanted())
        assertEquals("and the pages know why", LinkState.CODE_REFUSED, state())
    }

    @Test
    fun aRefusedCodeIsNeverSentAgain() {
        start()
        assertTrue(isWanted())
        pump.onInvalidPairingCode(peripheral, null)
        verify { peripheral.cancelConnection() }
        refusedStaysRefused()

        PumpState.setPairingCode(context, "654321")
        val before = starts
        says(MessagePaths.TO_PUMP_PAIR)
        assertEquals("until the user has typed another one", before + 1, starts)
        assertTrue(isWanted())
    }

    /** Often the pump says no to a new code by hanging up. */
    @Test
    fun aPumpThatHangsUpOnANewCodeHasRefusedIt() {
        start()
        assertTrue(isWanted())
        pump.onWaitingForPairingCode(peripheral, null)
        assertFalse(pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS))
        refusedStaysRefused()
    }

    // --- Bluetooth, the app, the permission ---

    @Test
    fun bluetoothOnStartsIt() {
        start()
        fails()
        bluetooth(false)
        assertEquals(LinkState.BLUETOOTH_OFF, state())
        pass(3600)
        assertEquals("nothing is tried without it", 1, starts)
        bluetooth(true)
        assertEquals(LinkState.TRYING, state())
        assertTrue("the library starts by itself, and may", isWanted())
        pass(3600)
        assertEquals("so it is not started a second time", 1, starts)
    }

    @Test
    fun nobodyListensForBluetoothAfterTheEnd() {
        fun listeners() = app.registeredReceivers.count { it.broadcastReceiver is BleChangeReceiver }
        start()
        assertEquals(1, listeners())
        controller.destroy()
        assertEquals(0, listeners())
    }

    /** The next try could be ten minutes away, and nobody may look at this app meanwhile. */
    @Test
    fun whenTandemsAppIsStoppedItTriesAtOnce() {
        start()
        repeat(6) { fails(); pass(125) }
        fails()
        pass(20)
        val before = starts
        val tconnect = PretendedTandemApp(context)
        tconnect.isStopped()
        tconnect.tells(of = "com.example.other")
        pass(0)
        assertEquals("another app", before, starts)
        tconnect.tells()
        pass(0)
        assertEquals(before + 1, starts)
    }

    /** Android says "changed" too when an app switches a part of itself, as it does with every task for later, and "removed" when it is brought up to date. */
    @Test
    fun tandemsAppThatIsStillThereDoesNotShortenThePauses() {
        val tconnect = PretendedTandemApp(context)
        tconnect.isThere()
        start()
        repeat(6) { fails(); pass(125) }
        fails()
        val before = starts
        repeat(4) {
            pass(20)
            tconnect.tells(Intent.ACTION_PACKAGE_CHANGED)
            tconnect.tells(Intent.ACTION_PACKAGE_REMOVED)
            pass(0)
        }
        assertEquals("nothing has become free", before, starts)
        tconnect.isSwitchedOff()
        tconnect.tells(Intent.ACTION_PACKAGE_CHANGED)
        pass(0)
        assertEquals("switched off", before + 1, starts)
    }

    /** Then it is not Tandem's app that keeps the pump away, and stopping it would help nobody. */
    @Test
    fun theNoticeDoesNotBlameTandemsAppForARefusedCode() {
        PretendedTandemApp(context).isThere()
        controller.create()
        CommService::class.java.getDeclaredField("pumpContact\$delegate").apply { isAccessible = true }.set(service, lazyOf(PumpContact(Instant.now().minusSeconds(40 * 60))))
        controller.startCommand(0, 1)
        pass(0)
        fun notice() = shadowOf(context.getSystemService(NotificationManager::class.java)).getNotification(DATA_GAP_NOTIFICATION_ID).extras.getString(Notification.EXTRA_TEXT)!!
        assertTrue(notice(), "t:connect may be holding it" in notice())
        assertTrue(isWanted())
        pump.onInvalidPairingCode(peripheral, null)
        pass(0)
        assertEquals(LinkState.CODE_REFUSED, state())
        assertFalse(notice(), "t:connect" in notice())
    }

    /** Others are held for the alerts of the night. */
    private fun linkLock(): PowerManager.WakeLock {
        fun Any.part(name: String): Any =
            generateSequence<Class<*>>(javaClass) { it.superclass }.firstNotNullOf { c -> c.declaredFields.find { it.name == name } }.apply { isAccessible = true }.get(this)!!
        return (service.part("pumpCommHandler").part("link").part("clock").part("awake").part("lock\$delegate") as Lazy<*>).value as PowerManager.WakeLock
    }

    private fun reaches(address: String) {
        context.sendBroadcast(Intent(BluetoothDevice.ACTION_ACL_CONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, adapter.getRemoteDevice(address)))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Before the library says anything of it. A phone that falls asleep then leaves the pump without a word, and the pump hangs up. */
    @Test
    fun thePhoneStaysAwakeFromTheFirstTouchOfThePump() {
        every { peripheral.address } returns "AA:BB:CC:DD:EE:01"
        start()
        assertTrue(isWanted())
        pass(10)
        val lock = linkLock()
        fun isAwake() = lock.isHeld
        lock.release() // the pretended phone does not look at its time
        reaches("AA:BB:CC:DD:EE:02")
        assertFalse("headphones", isAwake())
        reaches("AA:BB:CC:DD:EE:01")
        assertTrue(isAwake())
        fails()
        assertFalse("nothing holds it during a pause", isAwake())
        reaches("AA:BB:CC:DD:EE:01")
        assertFalse("somebody else's link", isAwake())
    }

    @Test
    fun theAppInFrontTriesAtOnce() {
        start()
        repeat(6) { fails(); pass(125) }
        fails()
        pass(20)
        val before = starts
        says(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED)
        assertEquals(before + 1, starts)
    }

    /** The watch's waiting page asks every ten seconds. That is not somebody who opens the app every ten seconds. */
    @Test
    fun aPageThatKeepsAskingDoesNotShortenThePauses() {
        start()
        repeat(6) { fails(); pass(125) }
        fails()
        val before = starts
        repeat(10) {
            pass(10)
            says(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED, MessagePaths.ASKED_AGAIN)
        }
        assertEquals(before, starts)
        assertEquals("but it is told what goes on", LinkState.TRYING, state())
    }

    @Test
    fun withoutThePermissionNothingIsTriedUntilItIsBack() {
        app.denyPermissions(*nearby)
        start()
        pass(3600)
        assertEquals(0, starts)
        assertEquals(LinkState.NOT_ALLOWED, state())
        app.grantPermissions(*nearby)
        says(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED)
        assertEquals(1, starts)
        assertEquals(LinkState.TRYING, state())
    }

    // --- The end ---

    @Test
    fun aStopEndsIt() {
        start()
        fails()
        says(MessagePaths.TO_SERVER_STOP_COMM)
        pass(3600)
        assertEquals(1, starts)
        assertFalse("also when the library has a try of its own left", isWanted())
        assertEquals(LinkState.STOPPED, state())
        verify { library.stop() }
    }

    /** The keys were being checked when the stop came, and the library reports the good end of that. */
    @Test
    fun aLinkThatStandsTooLateIsHungUp() {
        start()
        assertTrue(isWanted())
        pump.onInitialPumpConnection(peripheral)
        says(MessagePaths.TO_SERVER_STOP_COMM)
        pump.onPumpConnected(peripheral)
        assertEquals(LinkState.STOPPED, state())
        assertFalse(bus.hasMessage(MessagePaths.FROM_PUMP_PUMP_CONNECTED))
        verify(atLeast = 2) { peripheral.cancelConnection() }
        assertFalse(pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS))
        pass(3600)
        assertEquals("and nothing takes it up again", 1, starts)
    }

    /** The end of the service overtakes the start that is still in its queue. */
    @Test
    fun aStartAfterTheEndDoesNothing() {
        start()
        val handler = PumpCommHandler(Looper.getMainLooper(), service)
        handler.release()
        handler.sendMessage(handler.obtainMessage(CommServiceCodes.INIT_PUMP_COMM.ordinal, ""))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        assertEquals("only the service's own", 1, starts)
    }

    /** Each handler has a loop. The one before must have ended when the next one begins. */
    @Test
    fun aNewHandlerEndsTheOneBefore() {
        start()
        val first = pump
        assertTrue(isWanted())
        fails()
        says(MessagePaths.TO_SERVER_STOP_PUMP_FINDER, "init_comm")
        assertFalse(first === pump)
        assertEquals(2, starts)
        assertFalse("the old one is done", first.onPumpDiscovered(peripheral, null, PumpReadyState.UNKNOWN))
        assertTrue("the new one waits for the pump", isWanted())
        pass(3600)
        assertEquals("and the next try of the old one does not come", 2, starts)
    }
}
