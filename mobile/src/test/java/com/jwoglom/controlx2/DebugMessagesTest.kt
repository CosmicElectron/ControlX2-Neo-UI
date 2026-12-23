package com.jwoglom.controlx2

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.FormCatalog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.FormCheck
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.deliveryOffWhy
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.messageEntries
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.usableConstructors
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ActiveAamBitsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.util.MessageHelpers
import com.welie.blessed.BluetoothPeripheral
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicReference

/** What becomes of the messages of Debug, "Send a pump message", once the page has said "Sent ...". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DebugMessagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val peripheral: BluetoothPeripheral = mockk(relaxed = true)
    private val died = AtomicReference<Throwable?>()
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private val controller by lazy { Robolectric.buildService(CommService::class.java) }

    @Before
    fun setUp() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear()
            .putBoolean("tos-accepted", true).putBoolean("service-enabled", true).commit()
        MessageBusFactory.setInstanceForTesting(RecordingMessageBus())
        mockkStatic(TandemBluetoothHandler::class)
        every { TandemBluetoothHandler.getInstance(any(), any(), any()) } returns mockk(relaxed = true)
        every { peripheral.name } returns "tslim X2 ***789"
        // Both are the library's own memory, which another test of the same run may have left.
        PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled = java.util.function.Supplier { false }
        PumpState.setPumpTimeSinceReset(1000L)
        PumpState.setPairingCode(context, "123456")
        PumpState.setJpakeDerivedSecret(context, "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff")
        PumpState.setJpakeServerNonce(context, "0011223344556677")
        Thread.setDefaultUncaughtExceptionHandler { _, e -> died.set(e) }
        controller.create().startCommand(0, 0)
        idle()
        controller.get().simulateConnectedPump(peripheral)
    }

    @After
    fun tearDown() {
        runCatching { controller.destroy() }
        PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled = java.util.function.Supplier { PumpState.actionsAffectingInsulinDeliveryEnabled() }
        Thread.setDefaultUncaughtExceptionHandler(before)
        MessageBusFactory.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(700)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sendFromDebug(form: String, values: Map<String, String>) {
        val message = (FormCatalog.specFor(form)!!.check(values) as FormCheck.Ready).message
        send(message)
    }

    private fun send(message: Message, path: String = MessagePaths.TO_PUMP_DEBUG_COMMANDS) {
        val data = if (path == MessagePaths.TO_PUMP_COMMAND) PumpMessageSerializer.toBytes(message) else PumpMessageSerializer.toBulkBytes(listOf(message))
        controller.get().handleMessageReceived(path, data, "test")
        idle()
    }

    /** The service drops every bolus that did not come from the bolus page. The debug tools must not say that they sent one. */
    @Test
    fun aBolusIsNotOffered() {
        assertTrue(messageEntries(MessageHelpers.getAllPumpRequestMessages().toList()).none { it.name == "InitiateBolusRequest" })
        assertNull(FormCatalog.specFor("InitiateBolusRequest"))

        PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled = java.util.function.Supplier { true }
        send(InitiateBolusRequest(50, 7, 1, 0, 0, 0, 0, 0))
        assertNull(died.get())
        verify(exactly = 0) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
    }

    @Test
    fun whatNeedsDeliveryActionsSaysSoWhileTheyAreOff() {
        assertNotNull(deliveryOffWhy(SetTempRateRequest::class.java, deliveryActionsOn = false))
        assertNull(deliveryOffWhy(SetTempRateRequest::class.java, deliveryActionsOn = true))
        assertNull(deliveryOffWhy(TimeSinceResetRequest::class.java, deliveryActionsOn = false))
    }

    /** The pump is connected for a second and has not told its time yet, which every signed message needs. */
    @Test
    fun aSignedMessageInTheFirstMomentsDoesNotCloseTheApp() {
        PumpState.pumpTimeSinceReset = null
        PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled = java.util.function.Supplier { true }
        send(SetTempRateRequest(30, 50))
        assertNull("${died.get()}", died.get())
        verify(exactly = 0) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
        PumpState.setPumpTimeSinceReset(1000L)
        send(SetTempRateRequest(30, 50))
        assertNull("${died.get()}", died.get())
        verify(atLeast = 1) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
    }

    /** Insulin delivery actions are off, as they are from the start. */
    @Test
    fun aTempRateOfTheDebugToolDoesNotCloseTheApp() {
        sendFromDebug("SetTempRateRequest", mapOf("minutes" to "30", "percent" to "50"))
        assertNull("the thread that talks to the pump has died, and the app with it: ${died.get()}", died.get())
        // The same on every other way to the pump, and the link still works afterwards.
        listOf(MessagePaths.TO_PUMP_COMMAND, MessagePaths.TO_PUMP_COMMANDS, MessagePaths.TO_PUMP_COMMANDS_BUST_CACHE, MessagePaths.TO_PUMP_CACHED_COMMANDS)
            .forEach { send(SetTempRateRequest(30, 50), it) }
        assertNull("${died.get()}", died.get())
        verify(exactly = 0) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
        send(TimeSinceResetRequest())
        verify(atLeast = 1) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
    }

    /** Some messages have a constructor without arguments for the library's own use only. What it builds lacks its body, and the service cannot read it. */
    @Test
    fun whatIsOfferedCanBeReadByTheService() {
        val unreadable = messageEntries(MessageHelpers.getAllPumpRequestMessages().toList())
            .filter { FormCatalog.specFor(it.path) == null && !FormCatalog.isBolusIdMessage(it.path) }
            .flatMap { usableConstructors(Class.forName(MessageHelpers.REQUEST_PACKAGE + "." + it.path).asSubclass(Message::class.java)) }
            .filter { it.parameterCount == 0 && PumpMessageSerializer.fromBytes(PumpMessageSerializer.toBytes(it.newInstance())) == null }
        assertEquals(emptyList<String>(), unreadable.map { it.declaringClass.simpleName })
        val kinds = FormCatalog.specFor("currentStatus.ActiveAamBitsRequest")!!.fields.single().choices
        kinds.forEach { kind ->
            val message = (FormCatalog.specFor("ActiveAamBitsRequest")!!.check(mapOf("type" to kind)) as FormCheck.Ready).message
            assertEquals(kind.toInt(), PumpMessageSerializer.fromBytes(PumpMessageSerializer.toBytes(message)).cargo.single().toInt())
        }
    }

    @Test
    fun aMessageThatNobodyCanReadDoesNotCloseTheApp() {
        listOf(MessagePaths.TO_PUMP_DEBUG_COMMANDS, MessagePaths.TO_PUMP_COMMAND, MessagePaths.TO_PUMP_COMMANDS, MessagePaths.TO_PUMP_COMMANDS_BUST_CACHE, MessagePaths.TO_PUMP_CACHED_COMMANDS)
            .forEach { send(ActiveAamBitsRequest(), it) }
        assertNull("${died.get()}", died.get())
        verify(exactly = 0) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
        send(TimeSinceResetRequest())
        verify(atLeast = 1) { peripheral.writeCharacteristic(any(), any(), any(), any()) }
    }
}
