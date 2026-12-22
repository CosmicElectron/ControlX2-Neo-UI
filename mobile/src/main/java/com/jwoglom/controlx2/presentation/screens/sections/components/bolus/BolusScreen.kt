package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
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
@Composable
fun BolusScreen(
    session: BolusSession,
    onClose: () -> Unit,
    openSettings: () -> Unit,
    gate: BolusGate = rememberBolusGate(),
) {
    val ds = LocalDataStore.current
    val glucose = rememberGlucoseNow()

    LifecycleStateObserver(onStop = { session.appLeft() }) { session.appBack() }

    // Every new reading can change the dose.
    val readAt by ds.cgmReadingTime.observeAsState()
    LaunchedEffect(readAt, glucose.reading) { session.refresh() }

    BackHandler(onBack = onClose)

    val stage = session.flow.stage
    AnimatedContent(
        targetState = stage is BolusStage.Editing || stage is BolusStage.Confirming,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "bolus",
    ) { editing ->
        if (editing) {
            BolusForm(
                session = session,
                gate = gate,
                glucose = glucose,
                bottom = WindowInsets.navigationBars.asPaddingValues(),
                onClose = onClose,
                openSettings = openSettings,
            )
            (session.flow.stage as? BolusStage.Confirming)?.let {
                BolusConfirmDialog(
                    stage = it,
                    unit = glucose.unit,
                    calculated = session.plan(glucose.unit, gate)?.takeIf { plan -> plan.isTyped }?.calculated?.total,
                    onConfirm = session.flow::confirm,
                    onAskAgain = session.flow::askPermissionAgain,
                    onBack = session.flow::backToEditing,
                )
            }
        } else {
            BolusProgress(
                stage = session.flow.stage,
                connected = gate.connected,
                onStop = session.flow::stop,
                onClose = onClose,
            )
        }
    }
}
