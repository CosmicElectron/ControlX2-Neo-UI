package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion

/** What has to be in order outside the calculation before a bolus can be given. */
@Composable
private fun rememberBolusGate(): BolusGate {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val connected by ds.pumpConnected.observeAsState()
    return BolusGate(
        connected = connected == true,
        deliveryActions = LocalInspectionMode.current || Prefs(context).insulinDeliveryActions(),
        // As long as the pump has not said, the benefit of the doubt.
        pumpTakesBoluses = PumpState.getPumpAPIVersion()?.let { !KnownApiVersion.API_V2_5.get().greaterThan(it) } ?: true,
    )
}

/**
 * A bolus, on the whole screen: the form while it is being worked out, then the page that follows it to the end.
 *
 * Everything it shows lives in [session]. Closing the page while a bolus runs only closes the page.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun BolusScreen(
    session: BolusSession,
    onClose: () -> Unit,
    openSettings: () -> Unit,
    gate: BolusGate = rememberBolusGate(),
    /** The second question about the bolus of this page, while it stands. */
    asked: BolusApproval? = PhoneBolus.approval?.takeIf(::isAskedOnPage),
) {
    val ds = LocalDataStore.current
    val glucose = rememberGlucoseNow()

    LifecycleStateObserver(onStop = { session.appLeft() }) { session.appBack() }

    // Every new reading can change the dose.
    val readAt by ds.cgmReadingTime.observeAsState()
    LaunchedEffect(readAt, glucose.reading) { session.refresh() }

    BackHandler(onBack = onClose)

    val stage = session.flow.stage
    val waits = (stage as? BolusStage.Sending)?.isWaitingForApproval == true
    // "Go back" is said to the second question as well. The form is there again at once, and nobody has to be told what they have just said.
    var goesBack by remember { mutableStateOf(false) }
    val turnedDown = (stage as? BolusStage.Finished)?.outcome == BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED)
    LaunchedEffect(waits, turnedDown) {
        if (turnedDown) session.flow.done()
        if (!waits) goesBack = false
    }
    val follows = !(stage is BolusStage.Editing || stage is BolusStage.Confirming || waits && (asked != null || goesBack) || turnedDown)
    val question = when {
        stage is BolusStage.Confirming -> BolusQuestion.First(stage.order, stage.permission)
        stage is BolusStage.Sending && waits && asked != null && !goesBack -> BolusQuestion.Second(stage.order, asked)
        else -> null
    }
    // The card stays until the page that follows the bolus has taken its place. Else the form would show for a moment in between.
    var last by remember { mutableStateOf(question) }
    if (question != null) last = question else if (!follows) last = null

    SharedTransitionLayout {
        AnimatedContent(
            targetState = follows,
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(240)) },
            label = "bolus",
        ) { following ->
            val dose = Modifier.sharedElement(rememberSharedContentState("dose"), this, boundsTransform = { _, _ -> tween(280, easing = FastOutSlowInEasing) })
            if (following) BolusProgress(
                stage = session.flow.stage,
                connected = gate.connected,
                onStop = { session.flow.stop() },
                onClose = onClose,
                doseModifier = dose,
            ) else Box {
                BolusForm(
                    session = session,
                    gate = gate,
                    glucose = glucose,
                    bottom = WindowInsets.navigationBars.asPaddingValues(),
                    onClose = onClose,
                    openSettings = openSettings,
                )
                val time = rememberQuestionTime(asked.takeIf { waits })
                AnimatedVisibility(question != null || follows, enter = fadeIn(tween(170)), exit = fadeOut(tween(140))) {
                    var shown by remember { mutableStateOf(last) }
                    if (last != null) shown = last
                    val view = LocalView.current
                    shown?.let {
                        BolusQuestionCard(
                            question = it,
                            now = time,
                            unit = glucose.unit,
                            calculated = session.plan(glucose.unit, gate)?.takeIf { plan -> plan.isTyped }?.calculated?.total,
                            onConfirm = { session.flow.confirm() },
                            onApprove = {
                                view.feel(isGood = true)
                                PhoneBolus.answerApproval(true)
                            },
                            onBack = {
                                if (session.flow.stage is BolusStage.Confirming) session.flow.backToEditing()
                                else if (waits) {
                                    goesBack = true
                                    PhoneBolus.answerApproval(false)
                                }
                            },
                            doseModifier = dose,
                        )
                    }
                }
            }
        }
    }
}
