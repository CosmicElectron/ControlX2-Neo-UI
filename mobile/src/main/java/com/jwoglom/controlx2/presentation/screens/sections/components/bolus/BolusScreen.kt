package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.view.View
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
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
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
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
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

/** Nothing that lies below gets a touch. */
private fun Modifier.takingEveryTouch() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
}

/** On the sheet that asks for the finger. */
internal fun ownerTitle(units: Double): String = "Deliver ${unitsText(units)} u"

/**
 * A bolus, on the whole screen: the form while it is being worked out, the question on a card in front of it, then the page that
 * follows the bolus to its end. "Deliver" in the question is the only yes.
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
    /** Where the history of the pump is read from, for an extended bolus that is still to come. */
    history: HistoryLogViewModel? = null,
    /** Who has to say that it is the owner, after "Deliver". Null: nobody. */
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
    val front = when (stage) {
        is BolusStage.Editing -> Front.FORM
        is BolusStage.Confirming -> Front.QUESTION
        else -> Front.FOLLOWS
    }
    val orientation = LocalConfiguration.current.orientation
    // Where the finger was when it asked for the question.
    var reviewButton by remember(orientation) { mutableStateOf<Rect?>(null) }

    // Whoever was about to tap in a question that goes away by itself must not tap in the form that lies below it.
    var isLeftByHand by remember { mutableStateOf(true) }
    LaunchedEffect(front) { if (front == Front.QUESTION) isLeftByHand = false }

    // The finger is for exactly the question in front of it. A new state, or a turned phone, takes the sheet away.
    LaunchedEffect(stage, orientation) { owner.close() }
    // Also a moment after that, when the next thing comes in.
    val isUnderSheet = rememberIsSheetGoing() || owner.isOpen
    /** "Deliver" was tapped in [question]. It goes out when it is the owner, and everything about it is still as it was. */
    fun deliver(question: BolusStage.Confirming, view: View) {
        if (session.flow.stage !== question) return
        owner.ask(ownerCheck, ownerTitle(question.order.units)) {
            if (session.flow.stage !== question) return@ask
            isLeftByHand = true
            session.flow.confirm()
            if (session.flow.stage is BolusStage.Sending) view.feel(isGood = true)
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
            onReview = { reviewButton = it },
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
                Front.FORM -> {
                    // Is the sheet for the finger still open? What has just taken the question away takes the sheet away too.
                    val newFor = remember { if (isUnderSheet) NEW_AFTER_SHEET_MS else NEW_FOR_MS }
                    Box(Modifier.fillMaxSize().then(if (!rememberAfterAMoment(newFor) && !isLeftByHand) Modifier.takingEveryTouch() else Modifier))
                }
                Front.QUESTION -> {
                    val view = LocalView.current
                    // On its way out the card keeps its look.
                    var last by remember { mutableStateOf(stage as? BolusStage.Confirming) }
                    var sheetsTaken by remember { mutableIntStateOf(OwnerQuestion.takenAway) }
                    if (stage is BolusStage.Confirming) {
                        last = stage
                        sheetsTaken = OwnerQuestion.takenAway
                    }
                    last?.let {
                        // Another question is another card, which is new again and takes no touch at first.
                        key(it.since) { BolusQuestionCard(
                            order = it.order,
                            permission = it.permission,
                            unit = glucose.unit,
                            calculated = session.plan(glucose.unit, gate)?.takeIf { plan -> plan.isTyped }?.calculated?.total,
                            onConfirm = { deliver(it, view) },
                            lacksLock = owner.lacksLock,
                            onBack = {
                                isLeftByHand = true
                                owner.close()
                                session.flow.backToEditing()
                            },
                            doseModifier = dose,
                            reviewButton = reviewButton,
                            otherInsulin = it.otherInsulin,
                            isUnderSheet = isUnderSheet,
                            sheetsTaken = sheetsTaken,
                        ) }
                    }
                }
                Front.FOLLOWS -> BolusProgress(
                    // A watch that holds the connection wants to hear the yes once more. It gets it by itself, and nobody here waits for anything.
                    stage = if (stage is BolusStage.Sending && stage.isWaitingForApproval) stage.copy(approved = true) else session.flow.stage,
                    connected = gate.connected,
                    onStop = { session.flow.stop() },
                    onClose = onClose,
                    doseModifier = dose,
                )
            }
        }
    }
}
