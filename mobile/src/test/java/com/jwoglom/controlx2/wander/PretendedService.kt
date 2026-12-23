package com.jwoglom.controlx2.wander

import android.content.Context
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.pump.BolusManager
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.messaging.ConnectionState
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.controlx2.shared.messaging.MessageNode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList

/** How the pretended pump treats what it is asked. */
internal enum class PumpManner { PROMPT, LATE, SILENT, REFUSES, ERRORS }

/**
 * Stands where CommService does: between the message bus and the pump. It carries the app's messages to the pretended
 * pump and the answers back, some time later on the test's clock. The way of a bolus is the real one: the same
 * BolusManager, receiver and signature as on the phone. Bluetooth and pairing are left out.
 */
internal class PretendedService(
    private val context: Context,
    private val random: Random,
    val pump: PretendedPump,
    private val name: String,
    /** Told of everything that would go out over Bluetooth. */
    private val onWire: (Message) -> Unit,
    /** Told when the pretended pump falls over itself. */
    private val onFault: (String) -> Unit,
) : MessageBus {
    private val listeners = CopyOnWriteArrayList<MessageListener>()
    private class Due(val at: Long, val path: String, val data: ByteArray, val message: Message?)

    private val due = mutableListOf<Due>()
    private var now = 0L
    private val cache = mutableMapOf<Class<*>, Pair<Long, Message>>()
    private var handing = false
    private val waiting = ArrayDeque<Pair<String, ByteArray>>()
    private val bolusManager = BolusManager(context) { path, data -> sendMessage(path, data, MessageBusSender.COMM_SERVICE) }

    var manner = PumpManner.PROMPT
    /** Questions of this kind are never answered, whatever the manner. */
    var never: Set<Class<*>> = emptySet()
    var connected = false
        private set
    val isOn get() = Prefs(context).serviceEnabled() && Prefs(context).pumpSetupComplete()
    /** Everything the app sent to the pump, for counting. */
    var asked = 0
        private set

    private val line = object : PhoneBolus.Line {
        override fun isConnected() = connected
        override fun send(type: SendType, messages: List<Message>) = messages.forEach { toPump(roundTrip(it), type == SendType.CACHED) }
        override fun requestBolus(request: InitiateBolusRequest) = bolusManager.confirmBolusRequest(request, BolusManager.BolusRequestSource.PHONE)
        override fun forgetRequest(bolusId: Int) = bolusManager.forget(bolusId)
    }

    fun start() = PhoneBolus.serve(context, line) {}
    fun stop() = PhoneBolus.stopServing(line)

    fun connect() {
        if (connected || !isOn) return
        connected = true
        listOf(MessagePaths.FROM_PUMP_PUMP_CONNECTED to name).forEach { (p, d) -> sendMessage(p, d.toByteArray(), MessageBusSender.COMM_SERVICE) }
    }

    fun disconnect() {
        if (!connected) return
        connected = false
        cache.clear()
        due.clear() // what was on its way is lost
        sendMessage(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, name.toByteArray(), MessageBusSender.COMM_SERVICE)
    }

    /** Lets [ms] pass, and hands over the answers that are due. */
    fun pass(ms: Long) {
        now += ms
        pump.live()
        while (true) {
            val next = due.filter { it.at <= now }.minByOrNull { it.at } ?: return
            due -= next
            next.message?.let {
                cache[it.javaClass] = now to it
                PhoneBolus.fromService(it)
            }
            if (next.path == MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR) PhoneBolus.fromService(com.jwoglom.controlx2.pump.ErrorPresentation.fromJson(String(next.data)))
            sendMessage(next.path, next.data, MessageBusSender.COMM_SERVICE)
        }
    }

    // --- The bus: everybody on the phone hears everything ---

    override fun sendMessage(path: String, data: ByteArray, sender: MessageBusSender) {
        // One after the other, as broadcasts come: nobody is called from inside a call of their own.
        waiting += path to data
        if (handing) return
        handing = true
        try {
            while (waiting.isNotEmpty()) waiting.removeFirst().let { (p, d) ->
                serve(p, d)
                if (!p.startsWith(MessagePaths.PREFIX_TO_CLIENT)) listeners.forEach { it.onMessageReceived(p, d, "phone") }
            }
        } finally {
            handing = false
        }
    }

    override fun addMessageListener(listener: MessageListener) { listeners += listener }
    override fun removeMessageListener(listener: MessageListener) { listeners -= listener }
    private val node = MessageNode("phone", "Phone", true)
    override suspend fun getConnectedNodes() = listOf(node)
    override fun observeConnectionState(): Flow<ConnectionState> = MutableStateFlow(ConnectionState.Connected(listOf(node)))
    override fun close() = listeners.clear()

    // --- The service ---

    private fun tell(path: String, data: String = "") = sendMessage(path, data.toByteArray(), MessageBusSender.COMM_SERVICE)

    private fun serve(path: String, data: ByteArray) {
        when (path) {
            MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS -> if (isOn) tell(MessagePaths.TO_SERVER_COMM_STARTED)
            MessagePaths.TO_SERVER_IS_PUMP_CONNECTED ->
                if (connected) tell(MessagePaths.FROM_PUMP_PUMP_CONNECTED, name) else tell(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_connected")
            MessagePaths.TO_SERVER_STOP_COMM -> disconnect()
            MessagePaths.TO_SERVER_BOLUS_REQUEST_PHONE -> bolusManager.confirmBolusRequest(PumpMessageSerializer.fromBytes(data) as InitiateBolusRequest, BolusManager.BolusRequestSource.PHONE)
            MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR -> bolusManager.confirmBolusRequest(PumpMessageSerializer.fromBytes(data) as InitiateBolusRequest, BolusManager.BolusRequestSource.WEAR)
            MessagePaths.TO_SERVER_BOLUS_CANCEL -> bolusManager.forget(String(data).toIntOrNull())
            // The watch has its last look at the bolus, finds it right and sends it back.
            MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS -> sendMessage(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, data, MessageBusSender.COMM_SERVICE)
            MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS -> {
                val secret = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).getString("initiateBolusSecret", "") ?: ""
                val confirmed = InitiateConfirmedBolusSerializer.fromBytes(secret, data)
                if (confirmed.left && bolusManager.isStillWanted(confirmed.right)) {
                    (confirmed.right as? InitiateBolusRequest)?.let { PhoneBolus.goesOut(it.bolusID) }
                    toPump(confirmed.right, false)
                }
            }
            MessagePaths.TO_PUMP_DEBUG_MESSAGE_CACHE, MessagePaths.TO_PUMP_DEBUG_HISTORYLOG_CACHE -> {}
            else -> if (path.startsWith(MessagePaths.PREFIX_TO_PUMP)) PumpMessageSerializer.fromBulkBytes(data).forEach { m ->
                // CommService lets no bolus through on this way.
                if (m !is InitiateBolusRequest) toPump(m, path == MessagePaths.TO_PUMP_CACHED_COMMANDS)
            }
        }
    }

    private fun roundTrip(m: Message): Message = PumpMessageSerializer.fromBytes(PumpMessageSerializer.toBytes(m))

    private fun toPump(m: Message, cached: Boolean) {
        if (!connected) return
        if (cached) cache[m.responseClass]?.takeIf { now - it.first < CACHE_MS }?.second?.let {
            due += Due(now + 20, MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE, PumpMessageSerializer.toBytes(it), it)
            return
        }
        asked++
        onWire(m)
        if (manner == PumpManner.SILENT || m.javaClass in never) return
        if (manner == PumpManner.ERRORS && random.nextInt(3) == 0) {
            val error = TandemError.ERROR_RESPONSE.withErrorTo(m)
            due += Due(now + 200, MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR, error.toByteArray(), null)
            return
        }
        val changes = m.props().signed || m.props().modifiesInsulinDelivery
        val wait = if (manner == PumpManner.LATE) 3_000L + random.nextInt(15_000) else 80L + random.nextInt(400)
        val answers = runCatching { pump.answer(m, refuses = manner == PumpManner.REFUSES && changes) }
        answers.exceptionOrNull()?.let { onFault("$m: $it at ${it.stackTrace.take(3)}") }
        answers.getOrNull()?.forEachIndexed { i, a ->
            due += Due(now + wait + i * 1_500, MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(a), a)
        }
    }

    private fun TandemError.withErrorTo(m: Message): String {
        val base = PumpCriticalErrorClassifier.classify(this)
        return base.copy(requestCodeId = m.opCode().toInt(), errorCodeId = 5).toJson()
    }
}

/** As long as PumpCommHandler passes an answer on a second time. */
private const val CACHE_MS = 30_000L
