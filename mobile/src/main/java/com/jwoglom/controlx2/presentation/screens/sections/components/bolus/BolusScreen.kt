package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.OwnerCheck
import com.jwoglom.controlx2.presentation.pump.OwnerQuestion
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberExtendedBolus
import com.jwoglom.controlx2.presentation.pump.rememberBolusOwnerCheck
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.unitsText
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
        pumpTakesBoluses = toldApiVersion()?.let { !KnownApiVersion.API_V2_5.get().greaterThan(it) } ?: true,
    )
}

/** What stands in front. The form lies below the other two. */
private enum class Front { FORM, QUESTION, FOLLOWS }

/** On the sheet that asks for the finger. */
internal fun ownerTitle(units: Double): String = "Deliver ${unitsText(units)} u"

/**
 * A bolus, on the whole screen: the form while it is being worked out, the two questions on a card in front of it, then the page that
 * follows the bolus to its end.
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
    /** The second question is asked by this phone. So it is sure to come, a moment after the first was answered. */
    asksHere: Boolean = PhoneBolus.asksHere,
    /** Where the history of the pump is read from, for an extended bolus that is still to come. */
    history: HistoryLogViewModel? = null,
    /** Whether this phone asks the second question about so many units. */
    asksAgain: (Double) -> Boolean = PhoneBolus::asksAgain,
    /** Who has to say that it is the owner, after the last yes. Null: nobody. */
    ownerCheck: OwnerCheck? = rememberBolusOwnerCheck(),
) {
    val ds = LocalDataStore.current
    val glucose = rememberGlucoseNow()
    // Insulin on board does not count an extended bolus that runs. The page says how much of it is to come, and does not work with it.
    val extended = rememberExtendedBolus(history)
    val askedAt = intervalOf(60)
    LaunchedEffect(askedAt) { PhoneBolus.askExtended() }

    val scope = rememberCoroutineScope()
    val owner = remember { OwnerQuestion(scope) }
    LifecycleStateObserver(onStop = { owner.close(); session.appLeft() }) { session.appBack() }
    DisposableEffect(session) {
        val visit = session.pageCame()
        onDispose { session.pageWent(visit) }
    }

    // Every new reading can change the dose.
    val readAt by ds.cgmReadingTime.observeAsState()
    LaunchedEffect(readAt, glucose.reading) { session.refresh() }

    BackHandler(onBack = onClose)

    val stage = session.flow.stage
    val waits = (stage as? BolusStage.Sending)?.isWaitingForApproval == true
    // What was said to the second question. The page goes on at once and does not wait until the service has passed it on.
    var said by rememberSaveable((stage as? BolusStage.Sending)?.bolusId) { mutableStateOf<Boolean?>(null) }
    // Nobody has to be told what they have just said themselves, so a "no" leads straight back to the form.
    val turnedDown = (stage as? BolusStage.Finished)?.outcome == BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED)
    LaunchedEffect(turnedDown) { if (turnedDown) session.flow.done() }

    val front = when {
        stage is BolusStage.Editing || turnedDown || waits && said == false -> Front.FORM
        stage is BolusStage.Confirming || waits && said == null && (asked != null || asksHere) -> Front.QUESTION
        else -> Front.FOLLOWS
    }
    val question = when {
        front != Front.QUESTION -> null
        stage is BolusStage.Confirming -> BolusQuestion.First(stage.order, stage.permission)
        stage is BolusStage.Sending -> BolusQuestion.Second(stage.order, asked)
        else -> null
    }

    // The finger is for exactly the question in front of it. A new state, or a turned phone, takes the sheet away.
    val askedNow by rememberUpdatedState(asked)
    LaunchedEffect(stage, asked, LocalConfiguration.current.orientation) { owner.close() }
    /** The last yes about [order] was said. It goes on when it is the owner, and everything about it is still as it was. */
    fun asOwner(order: BolusOrder, go: () -> Unit) {
        if (ownerCheck == null) return go()
        val askedFor = session.flow.stage
        val question = asked
        if (askedFor.order() != order) return
        owner.ask(ownerCheck, ownerTitle(order.units)) {
            // A question of the watch can have taken its place in this moment, before the page is drawn anew.
            val isStillAsked = askedNow === question && (question == null || PhoneBolus.approval.let { it == null || it === question })
            if (session.flow.stage === askedFor && isStillAsked) go()
        }
    }

    val page = updateTransition(front, label = "bolus")
    SharedTransitionLayout(Modifier.background(Cx.colors.background)) {
        if (page.currentState != Front.FOLLOWS || page.targetState != Front.FOLLOWS) BolusForm(
            session = session,
            gate = gate,
            glucose = glucose,
            bottom = WindowInsets.navigationBars.asPaddingValues(),
            onClose = onClose,
            openSettings = openSettings,
            extended = extended,
        )
        page.AnimatedContent(
            transitionSpec = {
                when (targetState) {
                    // It covers the card, which stands still until it is out of sight. So neither the form nor the tabs shine through.
                    Front.FOLLOWS -> fadeIn(tween(240)) togetherWith ExitTransition.KeepUntilTransitionsFinished
                    Front.QUESTION -> fadeIn(tween(170)) togetherWith fadeOut(tween(170))
                    Front.FORM -> EnterTransition.None togetherWith fadeOut(tween(160))
                }
            },
        ) { shown ->
            val dose = Modifier.sharedElement(rememberSharedContentState("dose"), this, boundsTransform = { _, _ -> tween(280, easing = FastOutSlowInEasing) })
            when (shown) {
                Front.FORM -> Box(Modifier.fillMaxSize())
                Front.QUESTION -> {
                    val time = rememberQuestionTime(asked.takeIf { waits })
                    val view = LocalView.current
                    // On its way out the card keeps its look.
                    var last by remember { mutableStateOf(question) }
                    if (question != null) last = question
                    last?.let {
                        BolusQuestionCard(
                            question = it,
                            now = time,
                            unit = glucose.unit,
                            calculated = session.plan(glucose.unit, gate)?.takeIf { plan -> plan.isTyped }?.calculated?.total,
                            onConfirm = {
                                // With a second question to come, the finger comes after that one.
                                if (asksAgain(it.order.units)) session.flow.confirm() else asOwner(it.order) { session.flow.confirm() }
                            },
                            onApprove = {
                                asOwner(it.order) {
                                    view.feel(isGood = true)
                                    said = true
                                    PhoneBolus.answerApproval(true)
                                }
                            },
                            lacksLock = owner.lacksLock,
                            onBack = {
                                owner.close()
                                if (session.flow.stage is BolusStage.Confirming) session.flow.backToEditing()
                                else if (said == null) {
                                    said = false
                                    PhoneBolus.answerApproval(false)
                                }
                            },
                            doseModifier = dose,
                        )
                    }
                }
                Front.FOLLOWS -> BolusProgress(
                    stage = if (stage is BolusStage.Sending && said == true) stage.copy(approved = true) else session.flow.stage,
                    connected = gate.connected,
                    onStop = { session.flow.stop() },
                    onClose = onClose,
                    doseModifier = dose,
                )
            }
        }
    }
}
