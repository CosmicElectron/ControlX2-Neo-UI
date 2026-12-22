package com.jwoglom.controlx2.presentation

/*
 * Copyright 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.ScalingLazyListState
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.currentBackStackEntryAsState
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.google.android.horologist.compose.layout.fadeAway
import com.google.android.horologist.compose.layout.fadeAwayScalingLazyList
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.components.BottomText
import com.jwoglom.controlx2.presentation.components.SingleNumberPicker
import com.jwoglom.controlx2.presentation.components.TopText
import com.jwoglom.controlx2.presentation.navigation.DestinationScrollType
import com.jwoglom.controlx2.presentation.navigation.SCROLL_TYPE_NAV_ARGUMENT
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.ui.CGMTransmitterScreen
import com.jwoglom.controlx2.presentation.ui.CgmChartScreen
import com.jwoglom.controlx2.presentation.ui.BasalDetailScreen
import com.jwoglom.controlx2.presentation.ui.HistoryLogScreen
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.navigateClearBackStack
import com.jwoglom.controlx2.presentation.design.LocalSwipeLock
import com.jwoglom.controlx2.presentation.design.SwipeLock
import com.jwoglom.controlx2.presentation.pump.LocalAppScope
import com.jwoglom.controlx2.presentation.pump.WatchBolus
import com.jwoglom.controlx2.presentation.ui.bolus.BolusNumber
import com.jwoglom.controlx2.presentation.ui.bolus.BolusPage
import com.jwoglom.controlx2.presentation.ui.bolus.BolusVisit
import com.jwoglom.controlx2.presentation.ui.bolus.CarbsWheel
import com.jwoglom.controlx2.presentation.ui.bolus.DoseWheel
import com.jwoglom.controlx2.presentation.ui.bolus.GlucoseWheel
import com.jwoglom.controlx2.shared.presentation.LifecycleStateObserver
import com.jwoglom.controlx2.presentation.ui.home.ExerciseQuestion
import com.jwoglom.controlx2.presentation.ui.home.InsulinQuestion
import com.jwoglom.controlx2.presentation.ui.home.SleepQuestion
import com.jwoglom.controlx2.presentation.ui.home.Waiting
import com.jwoglom.controlx2.presentation.ui.home.WaitingAction
import com.jwoglom.controlx2.presentation.ui.home.WaitingScreen
import com.jwoglom.controlx2.presentation.ui.home.WatchHome
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.prettyPumpName
import com.jwoglom.controlx2.presentation.ui.NightscoutSettingsScreen
import com.jwoglom.controlx2.presentation.ui.PairingCodeEntryScreen
import com.jwoglom.controlx2.presentation.ui.PairingUnsupportedOnWatchScreen
import com.jwoglom.controlx2.presentation.ui.ProfileSwitchScreen
import com.jwoglom.controlx2.presentation.ui.PumpBondedNeedsUnbondScreen
import com.jwoglom.controlx2.presentation.ui.PumpFinderSelectScreen
import com.jwoglom.controlx2.presentation.ui.RoleSelectionScreen
import com.jwoglom.controlx2.presentation.ui.SettingsHubScreen
import com.jwoglom.controlx2.presentation.ui.TempBasalScreen
import com.jwoglom.controlx2.presentation.ui.WatchNotificationsScreen
import com.jwoglom.controlx2.presentation.ui.FeatureFlagsScreen
import com.jwoglom.controlx2.presentation.ui.XdripSettingsScreen
import com.jwoglom.controlx2.presentation.ui.ScalingLazyListStateViewModel
import com.jwoglom.controlx2.presentation.ui.ScrollStateViewModel
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.shared.util.SendType
import kotlinx.coroutines.awaitCancellation

@Composable
fun WearApp(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberSwipeDismissableNavController(),
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    sendPhoneConnectionCheck: () -> Unit,
    sendPhoneCommand: (String) -> Unit,
    sendPhoneOpenActivity: () -> Unit,
) {
    // Lives as long as the app is on screen: what a question page still has to read back after it is gone.
    val appScope = rememberCoroutineScope()
    val swipeLock = remember { SwipeLock() }
    WearAppTheme {
      CompositionLocalProvider(LocalAppScope provides appScope, LocalSwipeLock provides swipeLock) {
        // Screens built from presentation/design bring their own clock, scroll mark and crown handling (WxList, WxStill).
        // The Scaffold below does it for the older ones, which say with SCROLL_TYPE_NAV_ARGUMENT that they scroll.
        val currentBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = currentBackStackEntry?.destination?.route

        val scrollType =
            currentBackStackEntry?.arguments?.getSerializable(SCROLL_TYPE_NAV_ARGUMENT)
                ?: DestinationScrollType.NONE

        val initialContext = LocalContext.current
        val initialRoute = remember {
            if (StatePrefs(initialContext).deviceRole() == DeviceRole.PUMP_HOST &&
                !WearPrefs(initialContext).pumpSetupComplete()
            ) {
                Screen.PumpFinderSelect.route
            } else {
                Screen.WaitingForPhone.route
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        val connectionCheckMinIntervalMs = 1500L
        var lastConnectionCheckTimestampMs by remember { mutableStateOf(0L) }
        val requestConnectionCheck = {
            val now = SystemClock.elapsedRealtime()
            if (now - lastConnectionCheckTimestampMs >= connectionCheckMinIntervalMs) {
                lastConnectionCheckTimestampMs = now
                sendPhoneConnectionCheck()
            }
        }

        LaunchedEffect(currentRoute) {
            if (currentRoute != null) {
                requestConnectionCheck()
            }
        }

        LaunchedEffect(lifecycleOwner) {
            lifecycleOwner.repeatOnLifecycle(state = Lifecycle.State.RESUMED) {
                requestConnectionCheck()
                awaitCancellation()
            }
        }

        // The phone does not say when it goes out of reach. Only a question that stays without an answer shows it.
        val everyMinute = intervalOf(60)
        LaunchedEffect(everyMinute) {
            if (everyMinute > 0) requestConnectionCheck()
        }

        // The bolus page and its wheels are one visit. While the app is away its numbers grow old.
        LifecycleStateObserver(onStop = { WatchBolus.session.appLeft() }) { WatchBolus.session.appBack() }

        val backToHome: () -> Unit = { navController.backToHome() }
        val goBack: () -> Unit = { navController.popBackStack() }

        Scaffold(
            modifier = modifier,
            timeText = {
                val timeTextModifier =
                    when (scrollType) {
                        DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING -> {
                            val scrollViewModel: ScalingLazyListStateViewModel =
                                viewModel(currentBackStackEntry!!)
                            Modifier.fadeAwayScalingLazyList {
                                scrollViewModel.scrollState
                            }
                        }
                        DestinationScrollType.COLUMN_SCROLLING -> {
                            val viewModel: ScrollStateViewModel =
                                viewModel(currentBackStackEntry!!)
                            Modifier.fadeAway {
                                viewModel.scrollState
                            }
                        }
                        DestinationScrollType.TIME_TEXT_ONLY -> {
                            Modifier
                        }
                        else -> {
                            null
                        }
                    }

                key (currentBackStackEntry?.destination?.route) {
                    TopText(
                        modifier = timeTextModifier ?: Modifier,
                        visible = timeTextModifier != null,
                    )
                }
            },
            vignette = {
                // Only show vignette for screens with scrollable content.
                if (scrollType == DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING ||
                    scrollType == DestinationScrollType.COLUMN_SCROLLING
                ) {
                    Vignette(vignettePosition = VignettePosition.TopAndBottom)
                }
            },
            positionIndicator = {
                // Only displays the position indicator for scrollable content.
                when (scrollType) {
                    DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING -> {
                        // Get or create the ViewModel associated with the current back stack entry
                        val scrollViewModel: ScalingLazyListStateViewModel =
                            viewModel(currentBackStackEntry!!)
                        PositionIndicator(scalingLazyListState = scrollViewModel.scrollState)
                    }
                    DestinationScrollType.COLUMN_SCROLLING -> {
                        // Get or create the ViewModel associated with the current back stack entry
                        val viewModel: ScrollStateViewModel = viewModel(currentBackStackEntry!!)
                        PositionIndicator(scrollState = viewModel.scrollState)
                    }
                }
            }
        ) {
            /*
             * Wear OS's version of NavHost supports swipe-to-dismiss (similar to back
             * gesture on mobile). Otherwise, the code looks very similar.
             */
            SwipeDismissableNavHost(
                navController = navController,
                startDestination = initialRoute,
                userSwipeEnabled = !swipeLock.held,
                modifier = Modifier.background(MaterialTheme.colors.background)
            ) {

                // Every wait before the pump is there. One screen, told what it waits for.
                fun waiting(screen: Screen, waiting: Waiting) = composable(screen.route) {
                    val context = LocalContext.current
                    val pumpName by LocalDataStore.current.setupDeviceName.observeAsState()
                    WaitingScreen(
                        waiting,
                        onAction = {
                            when (it) {
                                WaitingAction.OPEN_PHONE -> sendPhoneOpenActivity()
                                WaitingAction.STOP -> (context as? MainActivity)?.stopPumpService()
                                WaitingAction.TURN_ON -> (context as? MainActivity)?.reEnablePumpService()
                            }
                        },
                        onCheck = requestConnectionCheck,
                        pumpName = pumpName?.let(::prettyPumpName),
                    )
                }
                waiting(Screen.WaitingForPhone, Waiting.PHONE)
                waiting(Screen.WaitingToFindPump, Waiting.PUMP)
                waiting(Screen.ConnectingToPump, Waiting.PUMP)
                waiting(Screen.PairingToPump, Waiting.PAIRING)
                waiting(Screen.MissingPairingCode, Waiting.PAIRING_NEEDED)
                waiting(Screen.PumpDisconnectedReconnecting, Waiting.RECONNECTING)

                // --- Watch-as-pump-host pairing flow ---
                composable(Screen.PumpFinderSelect.route) {
                    PumpFinderSelectScreen(
                        navController = navController,
                        sendPhoneCommand = sendPhoneCommand,
                    )
                }
                composable(Screen.PairingCodeEntry.route) {
                    PairingCodeEntryScreen()
                }
                composable(Screen.PairingUnsupportedOnWatch.route) {
                    PairingUnsupportedOnWatchScreen()
                }
                composable(Screen.PumpBondedNeedsUnbond.route) {
                    PumpBondedNeedsUnbondScreen()
                }

                // --- Settings hub + sub-screens ---
                composable(Screen.SettingsHub.route) {
                    SettingsHubScreen(
                        navController = navController,
                        sendPhoneCommand = sendPhoneCommand,
                        sendPhoneOpenActivity = sendPhoneOpenActivity,
                    )
                }
                composable(Screen.NightscoutSettings.route) {
                    NightscoutSettingsScreen()
                }
                composable(Screen.XdripSettings.route) {
                    XdripSettingsScreen()
                }
                composable(Screen.FeatureFlags.route) {
                    FeatureFlagsScreen()
                }
                composable(
                    route = Screen.HistoryLog.route,
                    arguments = listOf(
                        navArgument(SCROLL_TYPE_NAV_ARGUMENT) {
                            type = NavType.EnumType(DestinationScrollType::class.java)
                            defaultValue = DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING
                        }
                    )
                ) {
                    val listState = scalingLazyListState(it)
                    val focusRequester = remember { FocusRequester() }
                    HistoryLogScreen(
                        scalingLazyListState = listState,
                        focusRequester = focusRequester,
                    )
                    RequestFocusOnResume(focusRequester)
                }
                composable(
                    route = Screen.BasalDetail.route,
                    arguments = listOf(
                        navArgument(SCROLL_TYPE_NAV_ARGUMENT) {
                            type = NavType.EnumType(DestinationScrollType::class.java)
                            defaultValue = DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING
                        }
                    )
                ) {
                    val listState = scalingLazyListState(it)
                    val focusRequester = remember { FocusRequester() }
                    BasalDetailScreen(
                        scalingLazyListState = listState,
                        focusRequester = focusRequester,
                        sendPumpCommands = sendPumpCommands,
                    )
                    RequestFocusOnResume(focusRequester)
                }
                composable(
                    route = Screen.ProfileSwitch.route,
                    arguments = listOf(
                        navArgument(SCROLL_TYPE_NAV_ARGUMENT) {
                            type = NavType.EnumType(DestinationScrollType::class.java)
                            defaultValue = DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING
                        }
                    )
                ) {
                    val listState = scalingLazyListState(it)
                    val focusRequester = remember { FocusRequester() }
                    ProfileSwitchScreen(
                        scalingLazyListState = listState,
                        focusRequester = focusRequester,
                        sendPumpCommands = sendPumpCommands,
                    )
                    RequestFocusOnResume(focusRequester)
                }
                composable(Screen.TempBasalSet.route) {
                    // No outer FocusRequester / scalingLazyListState wiring:
                    // TempBasalScreen is driven entirely by SingleNumberPicker,
                    // which manages its own rotary focus internally — same
                    // pattern as BolusSelectCarbs / BolusSelectBG above.
                    TempBasalScreen(
                        sendPumpCommands = sendPumpCommands,
                        onDone = { navController.popBackStack() },
                    )
                    BottomText()
                }
                composable(
                    route = Screen.Notifications.route,
                    arguments = listOf(
                        navArgument(SCROLL_TYPE_NAV_ARGUMENT) {
                            type = NavType.EnumType(DestinationScrollType::class.java)
                            defaultValue = DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING
                        }
                    )
                ) {
                    val listState = scalingLazyListState(it)
                    val focusRequester = remember { FocusRequester() }
                    WatchNotificationsScreen(
                        scalingLazyListState = listState,
                        focusRequester = focusRequester,
                        sendPumpCommands = sendPumpCommands,
                    )
                    RequestFocusOnResume(focusRequester)
                }
                composable(
                    route = Screen.CGMTransmitter.route,
                    arguments = listOf(
                        navArgument(SCROLL_TYPE_NAV_ARGUMENT) {
                            type = NavType.EnumType(DestinationScrollType::class.java)
                            defaultValue = DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING
                        }
                    )
                ) {
                    val listState = scalingLazyListState(it)
                    val focusRequester = remember { FocusRequester() }
                    CGMTransmitterScreen(
                        scalingLazyListState = listState,
                        focusRequester = focusRequester,
                        sendPumpCommands = sendPumpCommands,
                    )
                    RequestFocusOnResume(focusRequester)
                }
                composable(Screen.CgmChart.route) {
                    // CGM chart is a fixed Canvas — no scaling-lazy-column,
                    // no rotary scroll. Just render and let the user swipe
                    // back to dismiss.
                    CgmChartScreen()
                    BottomText()
                }
                composable(Screen.Landing.route) {
                    val context = LocalContext.current
                    WatchHome(
                        onOpen = { navController.navigate(it.route) },
                        onBolus = { navController.navigate(Screen.Bolus.route) },
                        bolus = WatchBolus.bridge,
                        onTurnLinkOn = { (context as? MainActivity)?.reEnablePumpService() },
                        sendPumpCommands = sendPumpCommands,
                    )
                }

                composable(Screen.RoleSelection.route) {
                    RoleSelectionScreen(
                        onCancel = { navController.popBackStack() },
                    )
                    BottomText()
                }

                composable(Screen.SleepModeSet.route) { SleepQuestion(sendPumpCommands, goBack) }
                composable(Screen.ExerciseModeSet.route) { ExerciseQuestion(sendPumpCommands, goBack) }
                composable(Screen.SuspendPumpingSet.route) { InsulinQuestion(sendPumpCommands, goBack) }

                composable(Screen.Bolus.route) { entry ->
                    val visit: BolusVisit = viewModel(entry)
                    LaunchedEffect(visit) { visit.begin(WatchBolus.bridge) }
                    BolusPage(
                        onChoose = {
                            navController.navigate(
                                when (it) {
                                    BolusNumber.DOSE -> Screen.BolusSelectUnitsScreen
                                    BolusNumber.CARBS -> Screen.BolusSelectCarbsScreen
                                    BolusNumber.GLUCOSE -> Screen.BolusSelectBGScreen
                                }.route
                            ) { launchSingleTop = true }
                        },
                        onHome = backToHome,
                    )
                }
                composable(Screen.BolusSelectUnitsScreen.route) { DoseWheel(WatchBolus.bridge, goBack) }
                composable(Screen.BolusSelectCarbsScreen.route) { CarbsWheel(WatchBolus.bridge, goBack) }
                composable(Screen.BolusSelectBGScreen.route) { GlucoseWheel(WatchBolus.bridge, goBack) }
            }
        }
      }
    }
}

/**
 * Home, with nothing on top of it. Never a second home page over the question that was just answered: a swipe back from
 * there would land on that question again, one tap away from sending it.
 */
internal fun NavController.backToHome() {
    if (!popBackStack(Screen.Landing.route, inclusive = false)) navigateClearBackStack(Screen.Landing.route)
}

@Composable
private fun scrollState(it: NavBackStackEntry): ScrollState {
    val passedScrollType = it.arguments?.getSerializable(SCROLL_TYPE_NAV_ARGUMENT)

    check(passedScrollType == DestinationScrollType.COLUMN_SCROLLING) {
        "Scroll type must be DestinationScrollType.COLUMN_SCROLLING"
    }

    val scrollViewModel: ScrollStateViewModel = viewModel(it)
    return scrollViewModel.scrollState
}

@Composable
private fun scalingLazyListState(it: NavBackStackEntry): ScalingLazyListState {
    val passedScrollType = it.arguments?.getSerializable(SCROLL_TYPE_NAV_ARGUMENT)

    check(
        passedScrollType == DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING
    ) {
        "Scroll type must be DestinationScrollType.SCALING_LAZY_COLUMN_SCROLLING"
    }

    val scrollViewModel: ScalingLazyListStateViewModel = viewModel(it)

    return scrollViewModel.scrollState
}

@Composable
private fun RequestFocusOnResume(focusRequester: FocusRequester) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        lifecycleOwner.repeatOnLifecycle(state = Lifecycle.State.RESUMED) {
            focusRequester.requestFocus()
        }
    }
}
