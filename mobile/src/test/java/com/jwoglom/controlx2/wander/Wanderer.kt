package com.jwoglom.controlx2.wander

import android.app.Application
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Binder
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.content.FileProvider
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.CommService
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.util.triggerAppReload
import com.jwoglom.controlx2.util.UpdateAnswer
import com.jwoglom.controlx2.util.checkForUpdate
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import timber.log.Timber
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.util.Random
import java.util.TimeZone
import kotlin.math.sin

/** Which phone, which pump, and how the user has set the app. */
internal data class Setting(
    val name: String,
    val size: String = "w412dp-h923dp",
    val density: String = "420dpi",
    val fontScale: Float = 1f,
    val dark: Boolean = true,
    val mobi: Boolean = false,
)

/**
 * Uses the real app at random: presses, types, scrolls, goes back, turns the phone, leaves the app and comes back, with a
 * pretended pump that is sometimes late, says no, disconnects or does something of its own. After every step it looks
 * whether the rules hold that must hold everywhere. The same seed walks the same way again.
 */
internal class Wanderer(private val rule: ComposeTestRule, private val setting: Setting, private val seed: Long, private val report: WanderReport) {
    private val random = Random(seed)
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zoneBefore = TimeZone.getDefault()
    private val began = Instant.now()
    private var clock = 0L
    val pump = PretendedPump(random) { clock / 1000 }
    val service = PretendedService(context, random, pump, if (setting.mobi) "Tandem Mobi 789" else "tslim X2 ***789", ::onWire) { found("the pretended pump itself is wrong", it) }
    private lateinit var controller: ActivityController<MainActivity>
    private var reloads = 0
    private var turned = "land" in setting.size

    private class Press(val label: String, val title: String, val inDialog: Boolean, val at: Long)

    private val presses = mutableListOf<Press>()
    val trail = mutableListOf<String>()
    private var idling = false

    // --- The world -------------------------------------------------------------------------------------------------------------

    fun open() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
        RuntimeEnvironment.setQualifiers("en-rAU-${setting.size}-${if (setting.dark) "night" else "notnight"}-${setting.density}")
        RuntimeEnvironment.setFontScale(setting.fontScale)
        listOf("WearX2", "controlx2").forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        Prefs(context).apply {
            setTosAccepted(true)
            setServiceEnabled(true)
            setPumpSetupComplete(true)
            setAppSetupComplete(true)
            setCurrentPumpSid(789)
            setGlucoseUnit(GlucoseUnit.MMOL)
            setInsulinDeliveryActions(random.nextInt(8) != 0)
            setBolusConfirmationInsulinThreshold(listOf(0.0, 0.0, 2.0).pick())
        }
        val app = context as Application
        shadowOf(app).grantPermissions(
            android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE,
        )
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(context, CommService::class.java), Binder())
        shadowOf(context.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter).setEnabled(true)
        PumpState.setPumpAPIVersion(if (setting.mobi) KnownApiVersion.MOBI_API_V3_5.get() else listOf(KnownApiVersion.API_V2_5, KnownApiVersion.API_V3_2, KnownApiVersion.API_V3_4).pick().get())
        PumpState.enableActionsAffectingInsulinDelivery()
        val google = mockk<GoogleApiAvailability>(relaxed = true)
        mockkStatic(GoogleApiAvailability::class)
        every { GoogleApiAvailability.getInstance() } returns google
        every { google.isGooglePlayServicesAvailable(any()) } returns ConnectionResult.SUCCESS
        // It knows no paths of Windows, on which this may run.
        mockkStatic(FileProvider::class)
        every { FileProvider.getUriForFile(any(), any(), any()) } returns Uri.parse("content://logs")
        mockkStatic("com.jwoglom.controlx2.shared.util.AppReloadKt")
        every { triggerAppReload(any(), any()) } answers { reloads++ }
        // The hour goes on with the test's clock, so that what is asked and read grows old as it does on the phone.
        letMockkIntoJavaTime()
        mockkStatic(Instant::class)
        every { Instant.now() } answers { began.plusMillis(clock) }
        // Nothing leaves this computer, whatever is pressed.
        mockkStatic("com.jwoglom.controlx2.util.AppVersionCheckKt")
        every { checkForUpdate(any(), any()) } answers { secondArg<(UpdateAnswer) -> Unit>()(listOf(UpdateAnswer.UpToDate, UpdateAnswer.NoAnswer).pick()) }
        // Hours pass here in seconds, and would fill the log faster than it can be packed. One line is enough to share.
        if (Timber.treeCount == 0) Timber.plant(object : Timber.Tree() { override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {} })
        File(context.filesDir, "debugLog-MUA.txt").writeText("one line\n")
        MessageBusFactory.setInstanceForTesting(service)
        rememberTheDay()
        launch()
    }

    /**
     * MockK calls the real method where nothing is pretended, and Java keeps java.time closed to it. The compiler sees
     * Android's classes only, which know nothing of modules, so this goes the long way round.
     */
    private fun letMockkIntoJavaTime() {
        val module = Class::class.java.getMethod("getModule")
        val agent = Class.forName("net.bytebuddy.agent.ByteBuddyAgent").getMethod("install").invoke(null)
        Class.forName("java.lang.instrument.Instrumentation").methods.first { it.name == "redefineModule" }
            .invoke(agent, module.invoke(Instant::class.java), emptySet<Any>(), emptyMap<Any, Any>(), mapOf("java.time" to setOf(module.invoke(Class.forName("io.mockk.proxy.jvm.advice.MethodCall")))), emptySet<Any>(), emptyMap<Any, Any>())
    }

    private fun launch() {
        forgetEverything()
        service.start()
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        pass(300)
        service.connect()
        pass(2_000)
    }

    /** As a new process has it. The store is one for good: Compose has remembered it. */
    private fun forgetEverything() {
        PhoneBolus.approval = null
        PhoneBolus.session.close()
        val fresh = DataStore()
        DataStore::class.java.declaredFields.filter { MutableLiveData::class.java.isAssignableFrom(it.type) }.forEach { f ->
            f.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val now = f.get(dataStore) as MutableLiveData<Any?>
            now.value = (f.get(fresh) as MutableLiveData<*>).value
        }
    }

    fun close() {
        runCatching { controller.pause().stop().destroy() }
        service.stop()
        MessageBusFactory.setInstanceForTesting(null)
        TimeZone.setDefault(zoneBefore)
        // The restart stays pretended: one that is still on its way would end the whole run.
        unmockkStatic(GoogleApiAvailability::class, FileProvider::class, Instant::class)
        RuntimeEnvironment.setFontScale(1f)
    }

    /** A day of readings, some carbs and the pump's hourly records, as the phone has them after a day. */
    private fun rememberTheDay() {
        if (report.dayIsThere) return // the database outlives a walk, and this takes a while
        report.dayIsThere = true
        val dao = HistoryLogDatabase.getDatabase(context).historyLogDao()
        val now = pump.pumpTime()
        var seq = 1L
        val logs = mutableListOf<HistoryLog>()
        for (i in 288 downTo 0) {
            val at = now - i * 300L - 60
            logs += DexcomG6CGMHistoryLog(at, seq++, 0, 1, 0, 6, -80, (130 + 60 * sin(i / 20.0)).toInt(), at, 481, 5)
            if (i % 12 == 0) logs += DailyBasalHistoryLog(at, seq++, (24 - i / 12) * 0.85f, 0.85f, 1.2f, false, 90 - (288 - i) / 20, 3900)
            if (i % 70 == 0) {
                val id = i + 1
                logs += CarbEnteredHistoryLog(at, seq++, 30f)
                logs += BolusRequestedMsg1HistoryLog(at, seq++, id, 1, false, 30, 0, 0f, 10_000)
                logs += BolusDeliveryHistoryLog(at + 60, seq++, id, 0, setOf(), BolusDeliveryHistoryLog.BolusSource.GUI, id and 255, 3000, 0, 0, 0, 3000)
            }
        }
        runBlocking {
            logs.forEach { l ->
                dao.insert(HistoryLogItem(l.sequenceNum, 789, l.typeId(), l.cargo, l.pumpTimeSec, LocalDateTime.ofEpochSecond(l.pumpTimeSec + Dates.JANUARY_1_2008_UNIX_EPOCH, 0, java.time.ZoneOffset.UTC)))
            }
        }
    }

    // --- Time --------------------------------------------------------------------------------------------------------------------

    /** The test's clock, the phone's and the pump's go on together. */
    fun pass(ms: Long, slice: Long = 100) {
        var left = ms
        while (left > 0) {
            val d = minOf(slice, left)
            clock += d
            left -= d
            rule.mainClock.advanceTimeBy(d)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(d))
            service.pass(d)
            handOverBroadcasts()
        }
        rule.waitForIdle()
        if (reloads > 0) {
            reloads = 0
            note("the app starts again")
            service.disconnect()
            controller.pause().stop().destroy()
            launch()
        }
    }

    private var handedOver = 0

    /** Robolectric takes the answers to a bolus question, from the app or a notification, and leaves them lying. */
    private fun handOverBroadcasts() {
        val all = shadowOf(context as Application).broadcastIntents
        while (handedOver < all.size) all[handedOver++].let {
            if (it.component?.className == BolusNotificationBroadcastReceiver::class.java.name) BolusNotificationBroadcastReceiver().onReceive(context, it)
        }
    }

    // --- What goes out ----------------------------------------------------------------------------------------------------------

    val counted = mutableMapOf<String, Int>()
    val askedFor = mutableSetOf<Class<*>>()

    private fun onWire(m: Message) {
        val name = m.javaClass.simpleName
        counted.merge(name, 1, Int::plus)
        askedFor += m.javaClass
        if (!setting.mobi && !m.props().supportedDevices.supports(KnownDeviceModel.TSLIM_X2)) found("a t:slim X2 cannot do this", "$name after ${presses.lastOrNull()?.label}")
        if (!m.props().signed && !m.props().modifiesInsulinDelivery) return
        val last = presses.lastOrNull()
        report.commands.merge("$name  <-  ${last?.let { "'${it.label.take(40)}' in '${it.title.take(40)}'" }}", 1, Int::plus)
        note("  -> $m")
        if (idling && m !is CancelBolusRequest && m !is BolusPermissionReleaseRequest) found("sent although nobody touched anything", name)
        when (m) {
            is InitiateBolusRequest -> checkBolus(m)
            // These ask, end or give back, or belong to a bolus that was checked.
            is BolusPermissionRequest, is BolusPermissionReleaseRequest, is CancelBolusRequest, is RemoteCarbEntryRequest, is RemoteBgEntryRequest -> {}
            else -> if (last == null || !last.inDialog || NO.containsMatchIn(last.label) || clock - last.at > 60_000)
                found("sent without a yes in a question", "$name after '${last?.label}' in '${last?.title}'")
        }
    }

    private var bolusesBefore = 0
    private val sent = mutableSetOf<Int>()

    /** A bolus needs its yes with the same number on it: "Deliver" in the question, and "Approve" where the user wants to be asked twice. */
    private fun checkBolus(m: InitiateBolusRequest) {
        val units = m.totalVolume / 1000.0
        if (!sent.add(m.bolusID)) found("the same bolus is sent twice", "$m")
        val since = presses.drop(bolusesBefore)
        bolusesBefore = presses.size
        fun yes(word: String) = since.indexOfLast { it.inDialog && it.label.startsWith(word) && numberIn(it.label)?.let { n -> kotlin.math.abs(n - units) < 0.0051 } == true }
        val deliver = yes("Deliver")
        val approve = yes("Approve")
        val threshold = Prefs(context).bolusConfirmationInsulinThreshold()
        val fromWatch = m.bolusID in watchBoluses
        // The user can have boluses of the watch go ahead by themselves.
        val byItself = fromWatch && Prefs(context).wearBolusAutoApproveTimeoutSeconds() > 0
        val asksTwice = !byItself && (threshold == 0.0 || units >= threshold)
        if (!fromWatch && deliver < 0) found("a bolus without a yes", "$units u after ${since.map { it.label }}")
        if (asksTwice && (approve < 0 || approve < deliver)) found("a bolus without the second yes", "$units u after ${since.map { it.label }}")
    }

    private val watchBoluses = mutableSetOf<Int>()
    private fun numberIn(s: String) = Regex("""\d+(\.\d+)?""").find(s)?.value?.toDouble()

    // --- The steps ----------------------------------------------------------------------------------------------------------------

    private fun <T> List<T>.pick(): T = this[random.nextInt(size)]

    /** What was pressed often is pressed less, so that it gets around. */
    private fun List<Thing>.leastUsed(s: Screen): Thing {
        val weights = map { (if (!s.isDialog && it.name.takeWhile { c -> c != ',' } in TABS) 0.15 else if (YES.containsMatchIn(it.name)) 6.0 else 1.0) / (1 + (report.pressed[keyOf(it, s)] ?: 0)) }
        var left = random.nextDouble() * weights.sum()
        forEachIndexed { i, t -> left -= weights[i]; if (left <= 0) return t }
        return last()
    }

    private fun keyOf(t: Thing, s: Screen) = "${s.title}: ${t.name}".replace(NUMBER, "#").take(90)

    fun note(what: String) {
        trail += "%6.1fs %s".format(clock / 1000.0, what)
    }

    fun found(rule: String, detail: String) { report.add(rule, detail, setting, seed, trail) }

    fun wander(steps: Int) {
        repeat(steps) {
            report.steps++
            try {
                step()
                look()
            } catch (e: Throwable) {
                if (e is OutOfMemoryError) throw e
                val at = e.stackTrace.filter { it.className.startsWith("com.jwoglom.controlx2") && !it.className.contains(".wander.") }.take(4)
                report.crash(e, at.joinToString(" < "), setting, seed, trail)
                return
            }
        }
        try {
            leaveEverything()
        } catch (e: Throwable) {
            report.crash(e, "while leaving", setting, seed, trail)
        }
        File("build/wander/${report.name}-$seed-trail.txt").apply { parentFile!!.mkdirs() }.writeText(trail.joinToString("\n"))
    }

    fun look(): Screen {
        val s = Screen(rule)
        report.pages.merge(s.title.replace(NUMBER, "#"), 1, Int::plus)
        s.problems().forEach { (rule, detail) ->
            // The debug pages speak of messages by their names, and show them as they are, on purpose.
            if (rule.startsWith("nonsense") && (s.title in DEBUG_PAGES || "Copy JSON" in s.androidTexts)) return@forEach
            if (report.add(rule, "$detail on '${s.title}'", setting, seed, trail)) picture(s, rule)
        }
        return s
    }

    private fun step() {
        val s = Screen(rule)
        s.androidDialog?.let { return answerAndroid(s) }
        if (isPairing(s) && ++pairing > 12) return paired()
        val buttons = s.things.filter { it.isButton && it.enabled && it.name != LEAVE && !s.isUnderBar(it) }
        val fields = s.things.filter { it.isField && it.enabled }
        val scrollers = s.things.filter { it.scrolls }
        when (random.nextInt(100)) {
            in 0..47 -> press(buttons.ifEmpty { return pass(500) }.leastUsed(s), s)
            in 48..63 -> type(fields.ifEmpty { return press(buttons.ifEmpty { return }.leastUsed(s), s) }.pick())
            in 64..76 -> scroll(scrollers.ifEmpty { return pass(300) }.pick(), s)
            in 77..85 -> back(s)
            in 86..91 -> (if (random.nextInt(6) == 0) 70_000L else 500L + random.nextInt(12_000)).let { note("wait ${it}ms"); pass(it, if (it > 20_000) 500 else 100) }
            92, 93, 94 -> { note("PUMP: ${pump.surprise()}"); pass(400) }
            95 -> { service.manner = (PumpManner.entries + PumpManner.PROMPT + PumpManner.PROMPT).pick(); note("PUMP is now ${service.manner}") }
            96 -> if (service.connected) { note("PUMP disconnects"); service.disconnect(); pass(300) } else { note("PUMP connects"); service.connect(); pass(1_000) }
            97 -> turn()
            98 -> leaveAndComeBack()
            else -> fromOutside()
        }
        if (!service.connected && random.nextInt(12) == 0) { note("PUMP connects"); service.connect(); pass(1_000) }
        pass(150)
    }

    private var pairing = 0
    private fun isPairing(s: Screen) = !s.isDialog && !Prefs(context).pumpSetupComplete() && (isFirst(s) || s.nodes.none { SemanticsProperties.Selected in it.config })

    /** Pairing needs more of a pump than this one is. After a few steps in there it counts as done. */
    private fun paired() {
        note("the pump is paired")
        pairing = 0
        Prefs(context).apply { setTosAccepted(true); setServiceEnabled(true); setPumpFinderServiceEnabled(false); setPumpSetupComplete(true); setAppSetupComplete(true) }
        service.disconnect()
        controller.pause().stop().destroy()
        launch()
    }

    fun of(node: SemanticsNode): SemanticsNodeInteraction =
        rule.onNode(SemanticsMatcher("this one") { it.id == node.id && it.root === node.root })

    fun press(t: Thing, s: Screen) {
        val label = t.name.ifEmpty { "?" }
        note("press '${label.take(70)}' on '${s.title}'")
        presses += Press(label, s.title, s.isQuestion, clock)
        report.pressed.merge(keyOf(t, s), 1, Int::plus)
        val spot = t.shown.center - t.node.positionInRoot
        of(t.node).performTouchInput { if (random.nextInt(25) == 0) longClick(spot) else click(spot) }
        // The impatient user presses twice.
        if (random.nextInt(12) == 0) runCatching { note("  twice"); presses += Press(label, s.title, s.isQuestion, clock); of(t.node).performTouchInput { click(spot) } }
        pass(250)
    }

    private fun type(t: Thing) {
        val text = WORDS.pick()
        note("type '$text' into '${t.name.take(50)}'")
        if (random.nextInt(4) == 0) of(t.node).performTextInput(text) else of(t.node).performTextReplacement(text)
        pass(150)
    }

    private fun scroll(t: Thing, s: Screen) {
        val vertical = SemanticsProperties.VerticalScrollAxisRange in t.node.config
        val c = t.shown.center - t.node.positionInRoot
        val on = random.nextInt(3) != 0
        note("scroll ${if (on) "on" else "back"} on '${s.title}'")
        // Not from the bars at the top and the bottom, which take no part, and less high than they are when the phone lies on its side.
        val far = c + if (vertical) Offset(0f, t.shown.height * LOW) else Offset(t.shown.width * 0.25f, 0f)
        val near = c - if (vertical) Offset(0f, t.shown.height * HIGH) else Offset(t.shown.width * 0.25f, 0f)
        of(t.node).performTouchInput { if (on) swipe(far, near, 120) else swipe(near, far, 120) }
        pass(700)
    }

    private fun answerAndroid(s: Screen) {
        note("Android dialog: ${s.androidTexts.joinToString(" / ").take(200)}")
        report.pages.merge("Android dialog: ${s.androidTexts.take(2)}", 1, Int::plus)
        val dialog = ShadowDialog.getLatestDialog()
        if (dialog != null && dialog.isShowing && dialog.window?.decorView === s.androidDialog) dialog.dismiss()
        pass(200)
    }

    private fun turn() {
        turned = !turned
        note(if (turned) "turn the phone on its side" else "turn the phone up again")
        RuntimeEnvironment.setQualifiers(if (turned) "+land" else "+port")
        controller.configurationChange()
        pass(400)
    }

    private fun leaveAndComeBack() {
        if (random.nextInt(3) == 0) {
            note("Android throws the page away and makes it again")
            controller.recreate()
        } else {
            note("leave the app and come back")
            controller.pause().stop()
            pass(listOf(500L, 30_000L, 130_000L).pick(), 500)
            controller.restart().start().resume()
        }
        pass(500)
    }

    private fun fromOutside() {
        when (random.nextInt(3)) {
            0 -> {
                note("opened from the notification: bolus")
                controller.newIntent(Intent(MainActivity.ACTION_OPEN_BOLUS).putExtra("units", listOf("1.5", "0", "abc").pick()))
            }
            1 -> {
                note("opened from the notification: temp rate")
                controller.newIntent(Intent(MainActivity.ACTION_OPEN_TEMP_RATE).putExtra("percent", "150").putExtra("minutes", "30"))
            }
            else -> {
                if (!service.connected || pump.running != null) return
                pump.answer(BolusPermissionRequest())
                val id = pump.permission ?: return
                watchBoluses += id
                note("the watch asks for a bolus, id $id")
                service.sendMessage(MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR, PumpMessageSerializer.toBytes(InitiateBolusRequest(1500, id, 0, 0, 0, 0, 0, 0)), MessageBusSender.MOBILE_UI)
            }
        }
        pass(500)
    }

    // --- The way back ------------------------------------------------------------------------------------------------------------

    /** The first page of all, before anything was agreed to. Its button to leave ends the process, and this test with it. */
    private fun isFirst(s: Screen) = s.things.any { it.name == LEAVE }
    private fun isHome(s: Screen) = isFirst(s) || !s.isDialog && !s.isCovered && s.androidDialog == null &&
        s.nodes.any { it.config.getOrNull(SemanticsProperties.Selected) == true && Thing(it, it.boundsInRoot, 1f).name.contains("Home") }

    private fun pressBack(s: Screen) {
        if (s.isDialog) ShadowDialog.getShownDialogs().last { it.isShowing }.let { d: Dialog -> d.onBackPressed() }
        else controller.get().onBackPressedDispatcher.onBackPressed()
        pass(500)
    }

    private fun back(s: Screen) {
        if (isHome(s)) return pass(100)
        note("Back on '${s.title}'")
        pressBack(s)
        if (controller.get().isFinishing) {
            found("Back leaves the app", "from '${s.title}'")
            controller.pause().stop().destroy()
            return launch()
        }
        if (isSame(s, Screen(rule))) {
            note("Back did nothing. Waiting")
            report.backs.merge(s.title.replace(NUMBER, "#"), 1, Int::plus)
        }
    }

    private fun isSame(a: Screen, b: Screen) = a.title == b.title && a.isDialog == b.isDialog && a.isCovered == b.isCovered && a.signature == b.signature

    /** From wherever it is, Back must lead home. Where something is under way it may have to wait for its end. */
    fun leaveEverything() {
        repeat(16) {
            val s = Screen(rule)
            if (s.androidDialog != null) return@repeat answerAndroid(s)
            if (isHome(s)) return
            note("Back on '${s.title}', to get home")
            pressBack(s)
            if (controller.get().isFinishing) return found("Back leaves the app", "from '${s.title}'")
            if (Screen(rule).title == s.title) pass(65_000, 500)
        }
        val s = Screen(rule)
        if (!isHome(s)) { found("no way out", "'${s.title}': ${s.texts.take(6)}"); picture(s, "no way out") }
    }

    // --- Left alone ---------------------------------------------------------------------------------------------------------------

    /** Nobody touches anything for [minutes]. Returns what was asked of the pump, and how often. */
    fun leaveAlone(minutes: Int): Map<String, Int> {
        val before = counted.toMap()
        idling = true
        note("nobody touches anything for $minutes minutes")
        pass(minutes * 60_000L, 500)
        idling = false
        return counted.mapValues { (k, v) -> v - (before[k] ?: 0) }.filterValues { it > 0 }
    }

    /** Presses one thing after the other, each found by how its name begins. Scrolls down to it when it is not in sight. */
    fun goTo(names: List<String>) = names.forEach { n ->
        repeat(40) {
            val s = Screen(rule)
            val t = s.things.filter { it.isButton && n in it.name && !s.isUnderBar(it) }.minByOrNull { (if (it.name.startsWith(n)) 0 else 1_000) + it.name.length }
            if (t != null) return@forEach press(t, s)
            val scroller = s.things.firstOrNull { it.scrolls } ?: error("'$n' is not on '${s.title}': ${s.things}")
            of(scroller.node).performTouchInput { swipe(center + Offset(0f, height * LOW), center - Offset(0f, height * HIGH), 300) }
            pass(600)
        }
        error("'$n' is not on '${Screen(rule).title}': ${Screen(rule).things}")
    }

    fun picture(s: Screen, name: String) = runCatching {
        val view = (s.top!!.root as ViewRootForTest).view.rootView
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(b))
        val f = File("build/wander/${report.name}-${name.replace(Regex("[^A-Za-z0-9]+"), "_")}-${report.pictures++}.png").apply { parentFile!!.mkdirs() }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private companion object {
        val NUMBER = Regex("""\d+([.:]\d+)?""")
        val TABS = listOf("Home", "Alerts", "Bolus", "Pump", "Settings", "Close")
        // How far a finger goes from the middle of a page, as a part of its height.
        const val LOW = 0.12f
        const val HIGH = 0.25f
        val DEBUG_PAGES = listOf("Debug tools", "Send a pump message", "Received messages", "Received history logs")
        const val LEAVE = "Leave"
        val YES = Regex("^(Deliver|Approve|Set|Save|Turn|Use) ")
        val NO = Regex("^(Cancel|Close|Go back|Keep|Reject|Back|Not now|Done)")
        val WORDS = listOf("", "0", "1", "5", "2.5", "7,2", "12", "45", "120", "999999", "0.05", "0.004", "3", "20", "-1", ".", "12.", "1e5", "abc", " ", "00:00", "6.5.4", "Weekend", "٣")
    }
}

/** What was found, each thing once, with the way that led there. */
internal class WanderReport(val name: String) {
    var steps = 0
    var dayIsThere = false
    var pictures = 0
    val pages = sortedMapOf<String, Int>()
    val commands = sortedMapOf<String, Int>()
    val pressed = sortedMapOf<String, Int>()
    val backs = sortedMapOf<String, Int>()
    val alone = sortedMapOf<String, Map<String, Int>>()
    private class Finding(val text: String, var times: Int = 1)

    private val found = linkedMapOf<String, Finding>()
    /** After a crash the screen stands still, for every later walk as well. */
    var crashed = false
        private set
    val isEmpty get() = found.isEmpty()

    /** True when it is new. */
    fun add(rule: String, detail: String, setting: Setting, seed: Long, trail: List<String>): Boolean {
        val key = "$rule: ${detail.replace(Regex("""\d+"""), "#")}"
        found[key]?.let { it.times++; return false }
        found[key] = Finding("$rule: $detail\n    ${setting.name}, seed $seed\n" + trail.takeLast(30).joinToString("\n") { "      ${it.take(260)}" })
        return true
    }

    fun crash(e: Throwable, at: String, setting: Setting, seed: Long, trail: List<String>) {
        crashed = true
        if (add("crash", "$e at $at".take(500), setting, seed, trail)) found.values.last().let { f ->
            found[found.keys.last()] = Finding(f.text + "\n" + e.stackTraceToString().lines().take(40).joinToString("\n") { "      $it" })
        }
    }

    override fun toString() = buildString {
        appendLine("$name: $steps steps, ${found.size} findings")
        found.values.forEach { appendLine("\n* (${it.times}x) ${it.text}") }
        appendLine("\nPages: ").also { pages.forEach { (k, v) -> appendLine("  $v  ${k.take(150)}") } }
        appendLine("\nPressed: ").also { pressed.forEach { (k, v) -> appendLine("  $v  $k") } }
        appendLine("\nBack did nothing at once on: $backs")
        appendLine("\nCommands: ").also { commands.forEach { (k, v) -> appendLine("  $v  $k") } }
        appendLine("\nLeft alone: ").also { alone.forEach { (k, v) -> appendLine("  $k: $v") } }
    }

    fun write() = File("build/wander/$name.txt").apply { parentFile!!.mkdirs() }.writeText(toString())
}
