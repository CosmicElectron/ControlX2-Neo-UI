package com.jwoglom.controlx2.test.snapshots

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Stop
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxChangeQuestion
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.ui.alerts.AlertsScreen
import com.jwoglom.controlx2.presentation.ui.basal.BasalContent
import com.jwoglom.controlx2.presentation.ui.basal.BasalEvent
import com.jwoglom.controlx2.presentation.ui.basal.BasalScreen
import com.jwoglom.controlx2.presentation.ui.basal.basalView
import com.jwoglom.controlx2.presentation.ui.chart.ChartContent
import com.jwoglom.controlx2.presentation.ui.chart.ChartScreen
import com.jwoglom.controlx2.presentation.ui.chart.ChartWindow
import com.jwoglom.controlx2.presentation.ui.history.HistoryContent
import com.jwoglom.controlx2.presentation.ui.history.HistoryEmpty
import com.jwoglom.controlx2.presentation.ui.history.HistoryEvent
import com.jwoglom.controlx2.presentation.ui.history.HistoryScreen
import com.jwoglom.controlx2.presentation.ui.history.HistoryTopic
import com.jwoglom.controlx2.presentation.ui.more.MoreContent
import com.jwoglom.controlx2.presentation.ui.more.RestartPhoneApp
import com.jwoglom.controlx2.presentation.ui.more.moreGroups
import com.jwoglom.controlx2.presentation.ui.more.restartQuestion
import com.jwoglom.controlx2.presentation.ui.profiles.ProfilesContent
import com.jwoglom.controlx2.presentation.ui.profiles.switchQuestion
import com.jwoglom.controlx2.presentation.ui.sensor.SensorContent
import com.jwoglom.controlx2.presentation.ui.sensor.SensorScreen
import com.jwoglom.controlx2.presentation.ui.sensor.sensorActions
import com.jwoglom.controlx2.presentation.ui.sensor.sensorView
import com.jwoglom.controlx2.presentation.ui.temprate.AskTempRate
import com.jwoglom.controlx2.presentation.ui.temprate.RunningContent
import com.jwoglom.controlx2.presentation.ui.temprate.TempRateChoice
import com.jwoglom.controlx2.presentation.ui.temprate.TempRateScreen
import com.jwoglom.controlx2.presentation.ui.temprate.TempRateWait
import com.jwoglom.controlx2.presentation.ui.temprate.TempRateWaiting
import com.jwoglom.controlx2.presentation.ui.temprate.TempWheels
import com.jwoglom.controlx2.presentation.ui.temprate.askTempRate
import com.jwoglom.controlx2.presentation.ui.temprate.noBreakUnits
import com.jwoglom.controlx2.presentation.ui.temprate.stopTempRate
import com.jwoglom.controlx2.shared.cgm.SensorCodeChoice
import com.jwoglom.controlx2.presentation.ui.sensor.g6AskText
import com.jwoglom.controlx2.shared.cgm.g7ConfirmText
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.control.DismissNotificationResponse
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.math.BigInteger
import java.time.Duration
import java.time.Instant

/**
 * Pictures of the everyday pages: alerts, glucose chart, basal, sensor, profiles, temp rate, history and More, in every
 * state that matters. [WatchDailyGallerySmall] takes the same pictures at 192 dp.
 */
open class WatchDailyGallery : WatchGalleryTest() {
    protected open val tag = ""
    protected val now: Instant = Instant.now()

    private fun name(x: String) = "daily-$tag$x"

    private fun mobi() { dataStore.pumpModel.value = KnownDeviceModel.MOBI }

    private fun ComposeContentTestRule.scroll(screens: Float) {
        onRoot().performTouchInput {
            val total = height * screens
            var moved = 0f
            down(center.copy(y = height * 0.8f))
            moveBy(Offset(0f, -viewConfiguration.touchSlop))
            while (moved < total) {
                val step = minOf(24f, total - moved)
                moveBy(Offset(0f, -step), delayMillis = 40)
                moved += step
            }
            advanceEventTime(400)
            up()
        }
        waitForIdle()
    }

    /** Press the button of a form that lies below the fold, and look at the top again. */
    private fun ComposeContentTestRule.pressReview() {
        scroll(2.5f)
        onNodeWithText("Review").performClick()
        waitForIdle()
        onRoot().performTouchInput { swipeDown(); swipeDown() }
        waitForIdle()
    }

    private fun large() = RuntimeEnvironment.setFontScale(1.6f)

    private val send: (com.jwoglom.controlx2.shared.util.SendType, List<com.jwoglom.pumpx2.pump.messages.Message>) -> Unit = { _, _ -> }

    // --- Glucose chart --------------------------------------------------------------------------------------------------

    /** Readings every five minutes, newest [endAgo] minutes ago, going back [hours] hours. */
    private fun readings(hours: Int, endAgo: Int = 2, value: (Int) -> Float): List<CgmDataPoint> =
        (0..hours * 12).map { i ->
            val ago = endAgo + i * 5
            CgmDataPoint(now.epochSecond - ago * 60L, value(ago))
        }.reversed()

    /** An afternoon with a meal: up to the high 180s and back, with a small dip. Minutes ago in, mg/dL out. */
    private fun day(ago: Int): Float {
        val h = ago / 60f
        return (118f + 52f * kotlin.math.exp(-((h - 1.6f) * (h - 1.6f)) / 0.5f) - 30f * kotlin.math.exp(-((h - 3.4f) * (h - 3.4f)) / 0.3f) +
            14f * kotlin.math.sin(h * 2.3f)).coerceIn(40f, 400f)
    }

    private fun chart(
        n: String, points: List<CgmDataPoint>, window: ChartWindow = ChartWindow.H3, unit: GlucoseUnit = GlucoseUnit.MMOL,
        link: PumpLink = PumpLink.CONNECTED, asking: Boolean = false,
    ) = shoot(name(n)) { ChartContent(points, unit, link, asking, now, window, onWindow = {}) }

    @Test fun chart3h() = chart("chart-3h", readings(4, value = ::day))
    @Test fun chart6h() = chart("chart-6h", readings(7, value = ::day), ChartWindow.H6)
    @Test fun chart12h() = chart("chart-12h", readings(13, value = ::day), ChartWindow.H12)
    @Test fun chartMgdl() = chart("chart-mgdl", readings(4, value = ::day), unit = GlucoseUnit.MGDL)
    @Test fun chartExcursions() = chart("chart-excursions", readings(4) { ago -> (60f + 150f * (1 - kotlin.math.cos(ago / 40f)) / 1.1f).coerceIn(38f, 330f) })
    @Test fun chartLow() = chart("chart-low", readings(3) { ago -> (55f + ago * 0.4f).coerceAtMost(150f) })
    /** The sensor could not measure it for a while, and still cannot. */
    @Test fun chartBelowScale() = chart("chart-below-scale", readings(3) { ago -> (30f + ago * 0.9f).coerceIn(39f, 150f) })
    @Test fun chartOnePoint() = chart("chart-one-point", listOf(CgmDataPoint(now.epochSecond - 4 * 60, 142f)))
    @Test fun chartFew() = chart("chart-few", readings(0, endAgo = 3) { 130f - it }.takeLast(8))
    @Test fun chartOld() = chart("chart-old", readings(4, endAgo = 41, value = ::day))
    @Test fun chartGap() = chart("chart-gap", readings(4, value = ::day).filterNot { (now.epochSecond - it.timestamp) in 70 * 60..110 * 60 })
    @Test fun chartLoading() = chart("chart-loading", emptyList(), asking = true)
    @Test fun chartEmpty() = chart("chart-empty", emptyList())
    @Test fun chartAway() = chart("chart-away", emptyList(), link = PumpLink.NO_PHONE)
    @Test fun chartAwayWithData() = chart("chart-away-data", readings(4, endAgo = 14, value = ::day), link = PumpLink.RECONNECTING)
    @Test fun chartLargeText() { large(); chart("chart-large-text", readings(4, value = ::day)) }

    @Test fun chartPage() {
        dataStore.ordinary(now)
        dataStore.cgmTrace.value = readings(4, value = ::day)
        shoot(name("chart-page")) { ChartScreen(send) }
    }

    // --- Alerts ---------------------------------------------------------------------------------------------------------

    private fun bundle(alert: Long = 0, alarm: Long = 0, cgm: Long = 0, answered: Boolean = true): NotificationBundle {
        if (!answered) return NotificationBundle()
        val b = calmPump()
        b.add(AlertStatusResponse(BigInteger.valueOf(alert)))
        b.add(AlarmStatusResponse(BigInteger.valueOf(alarm)))
        b.add(CGMAlertStatusResponse(cgm))
        return b
    }

    private fun alerts(n: String, b: NotificationBundle?, act: ComposeContentTestRule.() -> Unit = {}, slow: Boolean = false, change: () -> Unit = {}, sender: typeAlias = send) {
        dataStore.ordinary(now)
        dataStore.notificationBundle.value = b
        change()
        shoot(name(n), act) { AlertsScreen(sender, waitedLongPreview = slow) }
    }

    // Insulin low (bit 0), pump not charging (bit 1); an occlusion alarm (bit 2); a glucose alert (low, bit 3).
    private val several get() = bundle(alert = 0b11, alarm = 0b100, cgm = 0b1000)

    @Test fun alertsSeveral() = alerts("alerts-several", several)
    @Test fun alertsSeveralScrolled() = alerts("alerts-several-scrolled", several, act = { scroll(0.9f) })
    @Test fun alertsSeveralEnd() = alerts("alerts-several-end", several, act = { scroll(4f) })
    @Test fun alertsMobiEnd() = alerts("alerts-mobi-end", several, change = ::mobi, act = { scroll(4f) })
    @Test fun alertsOne() = alerts("alerts-one", bundle(alert = 0b1))
    @Test fun alertsNone() = alerts("alerts-none", bundle())
    @Test fun alertsLoading() = alerts("alerts-loading", null)
    @Test fun alertsSlow() = alerts("alerts-slow", bundle(answered = false), slow = true)
    @Test fun alertsPartial() = alerts("alerts-partial", NotificationBundle().add(AlertStatusResponse(BigInteger.valueOf(0b1))))
    @Test fun alertsOffline() = alerts("alerts-offline", several, change = { dataStore.pumpConnected.value = false })
    @Test fun alertsOfflineEmpty() = alerts("alerts-offline-none", bundle(), change = { dataStore.pumpConnected.value = false })
    @Test fun alertsOfflineNothing() = alerts("alerts-offline-nothing", null, change = { dataStore.pumpConnected.value = false })
    @Test fun alertsOfflinePartial() = alerts("alerts-offline-partial", NotificationBundle().add(AlertStatusResponse(BigInteger.valueOf(0b1))), change = { dataStore.pumpConnected.value = false })
    @Test fun alertsOfflinePartialEmpty() = alerts("alerts-offline-partial-none", NotificationBundle().add(AlertStatusResponse(BigInteger.ZERO)), change = { dataStore.pumpConnected.value = false })
    @Test fun alertsOfflineEmptyLargeText() { large(); alerts("alerts-offline-none-large-text", bundle(), change = { dataStore.pumpConnected.value = false }) }
    @Test fun alertsMalfunction() = alertsMalfunctionAs("alerts-malfunction")
    @Test fun alertsMalfunctionLargeText() { large(); alertsMalfunctionAs("alerts-malfunction-large-text") }
    private fun alertsMalfunctionAs(n: String) = alerts(n, calmPump().add(MalfunctionBitmaskStatusResponse(BigInteger.TWO)))
    @Test fun alertsNoPhone() = alerts("alerts-no-phone", several, change = { dataStore.phoneAnswers.value = false })
    @Test fun alertsMobi() = alerts("alerts-mobi", several, change = ::mobi)
    @Test fun alertsMobiNone() = alerts("alerts-mobi-none", bundle(), change = ::mobi)
    @Test fun alertsLargeText() { large(); alerts("alerts-large-text", several) }
    @Test fun alertsLargeTextMobi() { large(); alerts("alerts-large-text-mobi", several, change = ::mobi) }

    @Test fun alertsMobiClearQuestion() = alerts("alerts-clear-question", several, change = ::mobi, act = {
        onAllNodes(hasClickAction())[0].performClick()
    })

    @Test fun alertsMobiClearRefused() = alerts("alerts-clear-refused", several, change = ::mobi, act = {
        onAllNodes(hasClickAction())[0].performClick()
        waitForIdle()
        onNodeWithText("Clear on pump").performClick()
        mainClock.advanceTimeBy(500)
    }, sender = { _, messages ->
        if (messages.firstOrNull() is DismissNotificationRequest) PumpAnswers.deliver(DismissNotificationResponse(1))
    })

    // --- Basal ----------------------------------------------------------------------------------------------------------

    private fun basal(
        n: String, rate: String?, status: BasalStatus?, profile: Long? = 800, current: Long? = null, temp: TempRateNow? = null,
        link: PumpLink = PumpLink.CONNECTED, asking: Boolean = false, events: List<BasalEvent>? = null, act: ComposeContentTestRule.() -> Unit = {},
    ) = shoot(name(n), act) { BasalContent(basalView(rate, status, profile, current, temp), link, asking, events, now) }

    private val basalEvents = listOf(
        BasalEvent(BasalEvent.Kind.TEMP_ENDED, now.minusSeconds(25 * 60)),
        BasalEvent(BasalEvent.Kind.TEMP_STARTED, now.minusSeconds(85 * 60)),
        BasalEvent(BasalEvent.Kind.STARTED, now.minusSeconds(3 * 3600)),
        BasalEvent(BasalEvent.Kind.STOPPED, now.minusSeconds(3 * 3600 + 20 * 60)),
        BasalEvent(BasalEvent.Kind.RATE_CHANGED, now.minusSeconds(5 * 3600), 800),
    )

    @Test fun basalNormal() = basal("basal-normal", "0.80u", BasalStatus.ON, current = 800)
    @Test fun basalRaised() = basal("basal-raised", "0.85u", BasalStatus.CONTROLIQ_INCREASED, current = 850)
    @Test fun basalLowered() = basal("basal-lowered", "0.35u", BasalStatus.CONTROLIQ_REDUCED, current = 350)
    @Test fun basalTemp() = basal("basal-temp", "1.20u", BasalStatus.TEMP_RATE, current = 1200, temp = TempRateNow(150, now.minusSeconds(600), 60, Duration.ofMinutes(50)))
    @Test fun basalZeroTemp() = basal("basal-zero-temp", "0.00u", BasalStatus.ZERO_TEMP_RATE, current = 0, temp = TempRateNow(0, now.minusSeconds(600), 30, Duration.ofMinutes(20)))
    @Test fun basalStopped() = basal("basal-stopped", "0.00u", BasalStatus.PUMP_SUSPENDED, current = 0)
    @Test fun basalNoProfile() = basal("basal-no-profile", "0.80u", BasalStatus.ON, profile = null)
    @Test fun basalLoading() = basal("basal-loading", null, null, profile = null, asking = true)
    @Test fun basalNoAnswer() = basal("basal-no-answer", null, null, profile = null)
    @Test fun basalAway() = basal("basal-away", null, null, profile = null, link = PumpLink.RECONNECTING)
    @Test fun basalAwayWithData() = basal("basal-away-data", "0.85u", BasalStatus.CONTROLIQ_INCREASED, current = 850, link = PumpLink.NO_PHONE)
    @Test fun basalHistory() = basal("basal-history", "0.85u", BasalStatus.CONTROLIQ_INCREASED, current = 850, events = basalEvents, act = { scroll(0.9f) })
    @Test fun basalHistoryEmpty() = basal("basal-history-empty", "0.85u", BasalStatus.CONTROLIQ_INCREASED, current = 850, events = emptyList(), act = { scroll(0.9f) })
    @Test fun basalNoHistoryHere() = basal("basal-no-history", "0.85u", BasalStatus.CONTROLIQ_INCREASED, current = 850, act = { scroll(0.9f) })
    @Test fun basalLargeText() { large(); basal("basal-large-text", "1.20u", BasalStatus.TEMP_RATE, current = 1200, temp = TempRateNow(150, now.minusSeconds(600), 60, Duration.ofMinutes(50))) }

    @Test fun basalPage() {
        dataStore.ordinary(now)
        dataStore.basalStatusResponse.value = CurrentBasalStatusResponse(800, 850, 0)
        shoot(name("basal-page")) { BasalScreen(send) }
    }

    // --- Sensor ---------------------------------------------------------------------------------------------------------

    private fun sensor(
        n: String, session: String?, transmitter: String? = "OK", started: Instant? = now.minusSeconds(6 * 86400 + 5000), mobi: Boolean = false,
        link: PumpLink = PumpLink.CONNECTED, asking: Boolean = false, act: ComposeContentTestRule.() -> Unit = {},
    ) = shoot(name(n), act) {
        SensorContent(
            sensorView(session, started, transmitter, now),
            sensorActions(mobi, com.jwoglom.controlx2.presentation.ui.sensor.sessionOf(session), link == PumpLink.CONNECTED, null),
            link, mobi, asking, onAction = {},
        )
    }

    @Test fun sensorX2() = sensor("sensor-x2", "Active")
    @Test fun sensorX2Stopped() = sensor("sensor-x2-stopped", "Stopped", started = null)
    @Test fun sensorX2Starting() = sensor("sensor-x2-starting", "Starting", started = null)
    @Test fun sensorX2Expired() = sensor("sensor-x2-expired", "Active", transmitter = "Expired")
    @Test fun sensorX2NoAnswer() = sensor("sensor-x2-no-answer", null, transmitter = null, started = null)
    @Test fun sensorX2Loading() = sensor("sensor-x2-loading", null, transmitter = null, started = null, asking = true)
    @Test fun sensorX2Away() = sensor("sensor-x2-away", null, transmitter = null, started = null, link = PumpLink.RECONNECTING)
    @Test fun sensorX2AwayWithData() = sensor("sensor-x2-away-data", "Active", link = PumpLink.NO_PHONE)
    @Test fun sensorMobi() = sensor("sensor-mobi", "Active", mobi = true, act = { scroll(0.9f) })
    @Test fun sensorMobiStopped() = sensor("sensor-mobi-stopped", "Stopped", started = null, mobi = true, act = { scroll(0.5f) })
    @Test fun sensorMobiAway() = sensor("sensor-mobi-away", "Active", mobi = true, link = PumpLink.RECONNECTING, act = { scroll(0.9f) })
    @Test fun sensorX2LargeText() { large(); sensor("sensor-x2-large-text", "Active") }
    @Test fun sensorMobiLargeText() { large(); sensor("sensor-mobi-large-text", "Active", mobi = true, act = { scroll(1.2f) }) }

    private fun sensorPage(n: String, initial: Int, act: ComposeContentTestRule.() -> Unit = {}) {
        dataStore.ordinary(now)
        mobi()
        dataStore.cgmSessionState.value = if (initial == 5) "Active" else "Stopped"
        shoot(name(n), act) { SensorScreen(send, initial) }
    }

    @Test fun sensorPage() {
        dataStore.ordinary(now)
        shoot(name("sensor-page")) { SensorScreen(send) }
    }
    @Test fun sensorFormG6() = sensorPage("sensor-form-g6", 1)
    @Test fun sensorFormG6Tried() = sensorPage("sensor-form-g6-tried", 1, act = { pressReview() })
    @Test fun sensorFormG7() = sensorPage("sensor-form-g7", 2)
    @Test fun sensorFormG7Tried() = sensorPage("sensor-form-g7-tried", 2, act = { onNodeWithText("Review").performClick() })
    @Test fun sensorAskStop() = sensorPage("sensor-ask-stop", 5)
    @Test fun sensorAskG6() = shoot(name("sensor-ask-g6")) {
        val change = rememberPumpChange(send)
        WxChangeQuestion(change, title = "Start a G6?", text = g6AskText("8X1234", SensorCodeChoice.CODE, "1234"), confirmText = "Start sensor", doneText = "The pump accepted", icon = Icons.Rounded.Sensors, onConfirm = {}, onClose = {})
    }
    @Test fun sensorAskG6NoCode() = shoot(name("sensor-ask-g6-no-code")) {
        val change = rememberPumpChange(send)
        WxChangeQuestion(change, title = "Start a G6?", text = g6AskText("8X1234", SensorCodeChoice.NO_CODE, ""), confirmText = "Start sensor", doneText = "The pump accepted", icon = Icons.Rounded.Sensors, onConfirm = {}, onClose = {})
    }
    @Test fun sensorAskG7() = shoot(name("sensor-ask-g7")) {
        val change = rememberPumpChange(send)
        WxChangeQuestion(change, title = "Pair a G7?", text = g7ConfirmText("1234"), confirmText = "Pair sensor", doneText = "The pump accepted the code", icon = Icons.Rounded.Sensors, onConfirm = {}, onClose = {})
    }
    @Test fun sensorFormLargeText() { large(); sensorPage("sensor-form-g6-large-text", 1, act = { pressReview() }) }

    // --- Profiles -------------------------------------------------------------------------------------------------------

    private fun seg(start: Int, basal: Int) = SegmentValues(start, basal, 10_000, 110, 40_000)

    private val weekday = PumpProfile(7, 0, "Weekday", true, 300, true, listOf(seg(0, 800), seg(6 * 60, 900), seg(21 * 60, 700)))
    private val weekend = PumpProfile(9, 1, "Weekend", false, 300, true, listOf(seg(0, 750), seg(8 * 60, 950)))
    private val sick = PumpProfile(11, 2, "Sick day", false, 300, true, listOf(seg(0, 1000)))
    private val long = PumpProfile(12, 3, "School sports and swimming", false, 240, true, listOf(seg(0, 650)))

    private fun profiles(
        n: String, list: List<PumpProfile>?, mobi: Boolean = false, connected: Boolean = true, reading: Boolean = false,
        noAnswer: Boolean = false, act: ComposeContentTestRule.() -> Unit = {},
    ) = shoot(name(n), act) { ProfilesContent(list, reading, noAnswer, connected, mobi, is24h = false, onSwitch = {}, onRead = {}) }

    @Test fun profilesX2() = profiles("profiles-x2", listOf(weekday, weekend, sick))
    @Test fun profilesX2Scrolled() = profiles("profiles-x2-scrolled", listOf(weekday, weekend, sick), act = { scroll(0.9f) })
    @Test fun profilesMobi() = profiles("profiles-mobi", listOf(weekday, weekend, sick), mobi = true)
    @Test fun profilesMobiScrolled() = profiles("profiles-mobi-scrolled", listOf(weekday, weekend, sick, long), mobi = true, act = { scroll(1.1f) })
    @Test fun profilesMobiAway() = profiles("profiles-mobi-away", listOf(weekday, weekend), mobi = true, connected = false)
    @Test fun profilesOnlyOne() = profiles("profiles-one", listOf(weekday))
    @Test fun profilesReading() = profiles("profiles-reading", null, reading = true)
    @Test fun profilesReadingAgain() = profiles("profiles-reading-again", listOf(weekday, weekend), mobi = true, reading = true)
    @Test fun profilesNoAnswer() = profiles("profiles-no-answer", null, noAnswer = true)
    @Test fun profilesNoAnswerOld() = profiles("profiles-no-answer-old", listOf(weekday, weekend), mobi = true, noAnswer = true)
    @Test fun profilesAway() = profiles("profiles-away", null, connected = false)
    @Test fun profilesNone() = profiles("profiles-none", emptyList())
    @Test fun profilesLongName() = profiles("profiles-long-name", listOf(weekday, long), mobi = true, act = { scroll(0.9f) })
    @Test fun profilesLargeText() { large(); profiles("profiles-large-text", listOf(weekday, weekend, sick), mobi = true) }

    @Test fun profilesAsk() {
        val q = switchQuestion(weekday, weekend)
        shoot(name("profiles-ask")) {
            val change = rememberPumpChange(send)
            WxChangeQuestion(change, title = q.title, text = q.text, confirmText = q.confirm, doneText = q.done, icon = Icons.Rounded.Person, onConfirm = {}, onClose = {})
        }
    }

    // --- Temp rate ------------------------------------------------------------------------------------------------------

    private fun tempPage(n: String, change: () -> Unit = {}, act: ComposeContentTestRule.() -> Unit = {}) {
        dataStore.ordinary(now)
        change()
        shoot(name(n), act) { TempRateScreen(send, onClose = {}) }
    }

    @Test fun tempX2() = tempPage("temp-x2")
    @Test fun tempX2LargeText() { large(); tempPage("temp-x2-large-text") }
    @Test fun tempActionsOff() = tempPage("temp-actions-off", change = {
        mobi(); prefs.setDeviceRole(DeviceRole.PUMP_HOST); WearPrefs(RuntimeEnvironment.getApplication()).setInsulinDeliveryActions(false)
    })
    @Test fun tempAway() = tempPage("temp-away", change = { mobi(); dataStore.pumpConnected.value = false })
    @Test fun tempAsking() = shoot(name("temp-asking")) { TempRateWaiting(TempRateWait.ASKING, {}, {}) }
    @Test fun tempNoAnswer() = shoot(name("temp-no-answer")) { TempRateWaiting(TempRateWait.NO_ANSWER, {}, {}) }

    private fun wheels(n: String, percent: Int, minutes: Int, profile: Long? = 800, act: ComposeContentTestRule.() -> Unit = {}) =
        shoot(name(n), act) { TempWheels(TempRateChoice(percent, minutes), profile, now, onConfirm = {}) }

    @Test fun tempWheels() = wheels("temp-wheels", 100, 30)
    @Test fun tempWheelsLess() = wheels("temp-wheels-less", 85, 90)
    @Test fun tempWheelsMore() = wheels("temp-wheels-more", 150, 240)
    @Test fun tempWheelsMax() = wheels("temp-wheels-max", 250, 480)
    @Test fun tempWheelsZero() = wheels("temp-wheels-zero", 0, 60)
    @Test fun tempWheelsNoProfile() = wheels("temp-wheels-no-profile", 120, 60, profile = null)
    @Test fun tempWheelsTiny() = wheels("temp-wheels-tiny", 10, 30, profile = 300)
    @Test fun tempWheelsLargeText() { large(); wheels("temp-wheels-large-text", 85, 90) }

    private val running = TempRateNow(150, now.minusSeconds(600), 60, Duration.ofMinutes(50))

    @Test fun tempRunning() = shoot(name("temp-running")) { RunningContent(running, 800, now, {}, {}) }
    @Test fun tempRunningNoProfile() = shoot(name("temp-running-no-profile")) { RunningContent(running, null, now, {}, {}) }
    @Test fun tempRunningClockUnclear() = shoot(name("temp-running-clock")) { RunningContent(running.copy(left = null), 800, now, {}, {}) }
    @Test fun tempRunningLargeText() { large(); shoot(name("temp-running-large-text")) { RunningContent(running, 800, now, {}, {}) } }

    private fun ask(n: String, q: AskTempRate, tone: WxTone = WxTone.ACCENT, style: WxButtonStyle = WxButtonStyle.MAIN, change: () -> Unit = {}, act: ComposeContentTestRule.() -> Unit = {}, sender: typeAlias = send) {
        dataStore.ordinary(now)
        change()
        shoot(name(n), act) {
            val change = rememberPumpChange(sender)
            WxChangeQuestion(
                change, title = q.title, text = noBreakUnits(q.text), confirmText = q.confirm, doneText = q.done, icon = Icons.Rounded.Timelapse,
                tone = tone, confirmStyle = style, onConfirm = { change.send(TempRateChoice(85, 90).request()) }, onClose = {},
            )
        }
    }

    private fun asked(percent: Int, minutes: Int, profile: Long? = 800, ciq: Boolean = true, stopped: Boolean = false, running: Boolean = false) =
        askTempRate(TempRateChoice(percent, minutes), profile, ciq, stopped, running, now)

    @Test fun tempAsk() = ask("temp-ask", asked(85, 90))
    @Test fun tempAskReplaces() = ask("temp-ask-replaces", asked(85, 90, running = true))
    @Test fun tempAskStopped() = ask("temp-ask-stopped", asked(85, 90, stopped = true))
    @Test fun tempAskLow() = ask("temp-ask-low", asked(10, 30, profile = 300))
    @Test fun tempAskZero() = ask("temp-ask-zero", asked(0, 60).also { assert(it.zero) }, WxTone.DANGER, WxButtonStyle.DANGER)
    @Test fun tempAskLargeText() { large(); ask("temp-ask-large-text", asked(85, 90)) }
    @Test fun tempAskRefused() = ask("temp-ask-refused", asked(85, 90), change = ::mobi, act = {
        onNodeWithText("Set temp rate").performClick()
        mainClock.advanceTimeBy(500)
    }, sender = { _, messages ->
        if (messages.firstOrNull() is com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest) {
            PumpAnswers.deliver(com.jwoglom.pumpx2.pump.messages.response.control.SetTempRateResponse(byteArrayOf(1, 15, 0, 0)))
        }
    })
    @Test fun tempStop() {
        val q = stopTempRate(running, 800)
        shoot(name("temp-stop")) {
            val change = rememberPumpChange(send)
            WxChangeQuestion(change, title = q.title, text = q.text, confirmText = q.confirm, doneText = q.done, icon = Icons.Rounded.Stop, tone = WxTone.DANGER, confirmStyle = WxButtonStyle.DANGER, onConfirm = {}, onClose = {})
        }
    }

    // --- History --------------------------------------------------------------------------------------------------------

    private fun ev(words: String, topic: HistoryTopic, minutesAgo: Long, tone: WxTone = WxTone.NEUTRAL) = HistoryEvent(words, topic, now.minusSeconds(minutesAgo * 60), tone)

    private val events = listOf(
        ev("Bolus 4.10 u", HistoryTopic.BOLUS, 12),
        ev("Carbs 45 g", HistoryTopic.CARBS, 13),
        ev("Temp rate 150 % for 1 h", HistoryTopic.TEMP_RATE, 70),
        ev("Alert: low insulin", HistoryTopic.ALERT, 150, WxTone.WARNING),
        ev("Bolus stopped early: 2.10 of 4.10 u", HistoryTopic.BOLUS, 260, WxTone.WARNING),
        ev("Insulin stopped", HistoryTopic.STOPPED, 400, WxTone.DANGER),
        ev("Insulin started", HistoryTopic.STARTED, 420),
        ev("Cartridge filled", HistoryTopic.SUPPLIES, 1500),
        ev("Alarm: occlusion", HistoryTopic.ALARM, 3000, WxTone.DANGER),
    )

    @Test fun historyList() = shoot(name("history")) { HistoryContent(events, HistoryEmpty.NOTHING_YET, now) }
    @Test fun historyScrolled() = shoot(name("history-scrolled"), { scroll(1.3f) }) { HistoryContent(events, HistoryEmpty.NOTHING_YET, now) }
    @Test fun historyEmpty() = shoot(name("history-empty")) { HistoryContent(null, HistoryEmpty.NOTHING_YET, now) }
    @Test fun historyNoPumpYet() = shoot(name("history-no-pump")) { HistoryContent(null, HistoryEmpty.NO_PUMP_YET, now) }
    @Test fun historyNoLog() = shoot(name("history-no-log")) { HistoryContent(null, HistoryEmpty.NO_LOG_ON_WATCH, now) }
    @Test fun historyPage() {
        dataStore.ordinary(now)
        shoot(name("history-page")) { HistoryScreen() }
    }
    @Test fun historyLargeText() { large(); shoot(name("history-large-text")) { HistoryContent(events, HistoryEmpty.NOTHING_YET, now) } }

    // --- More -----------------------------------------------------------------------------------------------------------

    private fun more(n: String, mobi: Boolean, host: Boolean, roleSwitch: Boolean = false, act: ComposeContentTestRule.() -> Unit = {}) =
        shoot(name(n), act) { MoreContent(moreGroups(mobi, host, roleSwitch), {}, {}, {}) }

    @Test fun moreX2() = more("more-x2", mobi = false, host = false)
    @Test fun moreX2End() = more("more-x2-end", mobi = false, host = false, act = { scroll(2f) })
    @Test fun moreMobi() = more("more-mobi", mobi = true, host = false)
    @Test fun moreMobiEnd() = more("more-mobi-end", mobi = true, host = false, act = { scroll(2f) })
    @Test fun moreHost() = more("more-host", mobi = false, host = true, roleSwitch = true)
    @Test fun moreHostEnd() = more("more-host-end", mobi = true, host = true, roleSwitch = true, act = { scroll(3f) })
    @Test fun moreRestart() = shoot(name("more-restart")) { RestartPhoneApp(restartQuestion(host = false, bolusUnderWay = false), {}, {}) }
    @Test fun moreRestartDuringABolus() = shoot(name("more-restart-during-bolus")) { RestartPhoneApp(restartQuestion(host = false, bolusUnderWay = true), {}, {}) }
    @Test fun moreRestartLargeText() { large(); shoot(name("more-restart-large-text")) { RestartPhoneApp(restartQuestion(host = false, bolusUnderWay = false), {}, {}) } }
    @Test fun moreLargeText() { large(); more("more-large-text", mobi = true, host = false) }
    @Test fun moreLargeTextEnd() { large(); more("more-large-text-end", mobi = true, host = false, act = { scroll(3f) }) }
}

/** The same pictures on the 192 dp watch. */
@Config(qualifiers = SMALL_WATCH)
class WatchDailyGallerySmall : WatchDailyGallery() {
    override val tag = "small-"
}

private typealias typeAlias = (com.jwoglom.controlx2.shared.util.SendType, List<com.jwoglom.pumpx2.pump.messages.Message>) -> Unit
