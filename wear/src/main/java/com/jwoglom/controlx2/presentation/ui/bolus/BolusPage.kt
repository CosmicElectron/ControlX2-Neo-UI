package com.jwoglom.controlx2.presentation.ui.bolus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.SwipeToDismissBoxState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material.SwipeToDismissBox
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.HoldPage
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.WatchBolus
import com.jwoglom.controlx2.presentation.pump.WatchBolusBridge
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import kotlinx.coroutines.delay

/**
 * One visit to the bolus page, from any way in until it is left. The wheels lie on top of the page and belong to the
 * visit. It starts with an empty form, or with the bolus that is still under way.
 */
class BolusVisit : ViewModel() {
    private var bridge: WatchBolusBridge? = null
    private var number = 0

    fun begin(bridge: WatchBolusBridge) {
        if (this.bridge != null) return
        this.bridge = bridge
        number = ++visits
        bridge.open()
    }

    override fun onCleared() {
        // The next visit may have begun before this page is quite gone.
        if (number == visits) bridge?.session?.close()
    }

    private companion object {
        var visits = 0
    }
}

/**
 * A bolus, on the whole screen: the form while it is being worked out, the question over it, then the pages that follow
 * it to the end. Everything they show lives in [bridge]. Leaving while a bolus runs only leaves the page.
 */
@Composable
fun BolusPage(
    onChoose: (BolusNumber) -> Unit,
    onHome: () -> Unit,
    bridge: WatchBolusBridge = WatchBolus.bridge,
    link: PumpLink = rememberPumpLink(),
    holdsLink: Boolean = watchHoldsLink(),
) {
    val ds = LocalDataStore.current
    val session = bridge.session
    val stage = session.flow.stage

    if (holdsLink && (stage == BolusStage.Editing || stage is BolusStage.Confirming)) {
        NotFromThisWatch(onHome)
        return
    }

    val chosenUnit by ds.glucoseUnitPreference.observeAsState()
    val unit = chosenUnit ?: GlucoseUnit.MGDL
    LaunchedEffect(unit) { bridge.useUnit(unit) }

    // Every new reading can change the dose.
    val readAt by ds.cgmReadingTime.observeAsState()
    val reading by ds.cgmReading.observeAsState()
    LaunchedEffect(readAt, reading) { session.refresh() }

    // Whether the phone lets the watch give insulin is not known here. It says so when it is asked.
    val gate = BolusGate(connected = link == PumpLink.CONNECTED, deliveryActions = true)

    val question = stage as? BolusStage.Confirming
    val back = session.flow::backToEditing
    // The question has a way back of its own: to the form, not home.
    HoldPage(question != null)
    BackHandler(enabled = question != null, onBack = back)

    AnimatedContent(
        targetState = stage == BolusStage.Editing || question != null,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "bolus",
    ) { editing ->
        when {
            !editing -> BolusProgress(bridge, link, onHome = onHome)
            question == null -> BolusForm(bridge, link, gate, onChoose)
            else -> {
                val state: SwipeToDismissBoxState = rememberSwipeToDismissBoxState()
                SwipeToDismissBox(onDismissed = back, state = state, backgroundScrimColor = Color.Transparent) { isBehind ->
                    Box(Modifier.fillMaxSize()) {
                        if (isBehind) BolusForm(bridge, link, gate, onChoose)
                        else (session.flow.stage as? BolusStage.Confirming)?.let {
                            val plan = bridge.plan(unit, gate)
                            BolusQuestion(
                                stage = it,
                                unit = unit,
                                calculated = plan?.takeIf { p -> p.isTyped }?.calculated?.total,
                                ignoresLow = plan?.ignoresLow == true,
                                onConfirm = session.flow::confirm,
                                onAskAgain = session.flow::askPermissionAgain,
                                onBack = back,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * On the home page, in the place of "Bolus" while there is one: what it is doing, and the way back to it. A bolus that
 * went as planned leaves by itself once it has been seen here, anything else stays until it has been read.
 */
@Composable
internal fun HomeBolusButton(bridge: WatchBolusBridge, bolus: HomeBolus, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val stage = bridge.session.flow.stage
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(stage, owner) {
        if ((stage as? BolusStage.Finished)?.outcome !is BolusOutcome.Delivered) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            bridge.dropOldNews()
            delay(10_000)
            if (bridge.session.flow.stage === stage) bridge.session.flow.done()
        }
    }
    val small = isSmallScreen()
    WxEdgeButton(
        // Two lines where one is too wide for the curve.
        if (small && bolus.units != null) "${bolus.what}\n${bolus.units} u" else bolus.text, onOpen, modifier,
        style = WxButtonStyle.QUIET, contentColor = bolus.tone.strong, textStyle = if (small) WxType.Label.copy(fontSize = 14.sp, lineHeight = 17.sp) else null,
    )
}
