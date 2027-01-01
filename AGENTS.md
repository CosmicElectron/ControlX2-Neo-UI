# ControlX2 – Repository Guide

This document summarizes the structure, design, and common workflows inside the ControlX2 project. It is intended to help future AI agents orient themselves quickly when making changes.

## High-level architecture
- The project is an Android multi-module Gradle build with `mobile` (phone UI + background service), `wear` (Wear OS UI + complications), and `shared` (cross-module utilities and serializers) modules.
- Both apps depend on the external PumpX2 libraries (`pumpx2-android`, `pumpx2-messages`, `pumpx2-shared`) for the Tandem pump protocol, alongside Android Jetpack (Compose, Room, DataStore) and Google Play Services for Wearable messaging.
- The mobile app runs a long-lived `CommService` that speaks Bluetooth to the pump and mirrors data to the wear app through the Wearable Message/Data APIs. Compose-based UIs in both apps observe shared `DataStore` instances backed by `MutableLiveData` to display the latest state.

## Build & dependency notes
- Global Gradle config in `build.gradle` defines versions (`controlx2_version`, `pumpx2_version`, `compose_version`, `kotlin_version`, etc.) and optionally switches PumpX2 dependencies between Maven Central/JitPack vs. locally published artifacts via the `use_local_pumpx2` property.
- `mobile/build.gradle` and `wear/build.gradle` apply Compose and `hu.supercluster.paperwork` plugins, depend on the `shared` module, and include Play Services Wearable, Room (mobile only), and numerous Compose material libraries. The wear app also bundles Horologist and wear-compose libraries, plus watchface APIs for complications.
- Signing defaults to the provided debug keystore unless overridden with `RELEASE_*` system properties.
- To work on PumpX2 protocol messages you often need the PumpX2 repo checked out locally; follow the README’s instructions if you need to publish new jars/aar into `~/.m2` and flip `use_local_pumpx2`.

## Running & testing
- Android Studio remains the easiest path: open the repo, select either the `mobile` or `wear` run configuration, and click **Run** to install on a connected device or emulator. Pair an actual Tandem pump only when you need hardware tests—most UI adjustments can be previewed without hardware.
- Command-line builds:
  - `./gradlew :mobile:assembleDebug` / `:wear:assembleDebug` produce installable debug APKs.
  - `./gradlew :mobile:installDebug` (and the wear equivalent) deploy directly to a connected device over ADB.
  - `./gradlew :shared:lintDebug` runs lint on the shared code; `:mobile:lintDebug` and `:wear:lintDebug` catch Compose/manifest issues for each app.
  - `./gradlew testDebugUnitTest` executes JVM unit tests across modules (there are few today, but the task guards against regressions when new ones are added).
  - `./gradlew :mobile:connectedDebugAndroidTest` (or `:wear:connectedDebugAndroidTest`) runs instrumentation tests; requires an attached device/emulator with the service enabled.
- Command-line prerequisites when running inside the Codex container (fixes `SDK location not found` failures), for Codex runtime environment (repo-local, non-root):
  - `.codex/setup.sh`: installs command-line tools + SDK packages, accepts licenses, writes `local.properties`.
  - `.codex/build.sh`: runs `./gradlew :wear:compileDebugKotlin --console=plain` with the same repo-local SDK env.
  - `.codex/test.sh`: runs `./gradlew testDebugUnitTest --console=plain` with the same repo-local SDK env.
- Compose previews are heavily relied upon for iteration. Use `setUpPreviewState` (mobile) or the preview helpers inside wear UI files to seed fake data—this prevents Compose previews from crashing when new observable fields are introduced.
- A new PumpX2 version can change what the pump is told without a compile error (1.9.3 gave the names of the bolus types other values). `RequestBytesTest` compares every request about insulin and settings, byte by byte, with strings recorded under 1.9.0. Never record them again because it fails. Bits in the bolus request and in the answers about the running and the last bolus are named by `BolusKind` in `shared/bolus`; the library's `BolusType` is for history records only.
- When PumpX2 artifacts change, clear Gradle caches with `./gradlew --stop && ./gradlew clean` or `./gradlew build --refresh-dependencies` before rebuilding so the new protocol definitions flow through to both apps.

## `shared` module
- Holds code shared between phone and watch:
  - `CommServiceCodes` enumerates the message types that `CommService`’s handlers understand.
  - Serializers (`PumpMessageSerializer`, `InitiateConfirmedBolusSerializer`, `PumpQualifyingEventsSerializer`) bridge PumpX2 message objects to JSON/byte blobs suitable for Wear messaging, notification extras, or persistence.
  - Enum wrappers (`BasalStatus`, `CGMSessionState`, `UserMode`) give more meaningful display strings.
  - Utility helpers (`SendType`, `UnitsRenderer`, `TimberUtil`, `DebugTree`) centralize formatting, logging configuration, and message routing into Timber. `setupTimber` is used by both apps to pipe PumpX2’s `L` logging callbacks through Timber with file logging gates via `ShouldLogToFile` (mobile) or verbose toggles.
  - `SendType` determines whether pump commands should be sent freshly (`STANDARD`), bust the cached response, re-use cached data, or trigger debug prompts. Respect these when adding new message flows so caching keeps working.

## `mobile` module
### Entry points & global state
- `MainActivity` hosts the Compose UI. It initializes logging, determines the navigation start destination (FirstLaunch → PumpSetup → AppSetup → Landing), binds to the Wearable Message API, and proxies UI actions back to the background service through lambdas (`sendMessage`, `sendPumpCommands`, `sendServiceBolusRequest`, etc.).
- `DataStore` (mobile) is a `MutableLiveData` hub for pump, CGM, and bolus state. UI layers observe it; service and message handlers update it. It also logs every mutation via Timber (heavy logging in production).
- `LocalDataStore` composition local exposes the singleton `DataStore` to Composables.
- `Prefs` wraps shared preferences and controls feature toggles (service enablement, pairing, insulin delivery actions, connection sharing, verbose logging, history-log auto-fetch). Always update prefs via this helper to keep behaviour consistent.

### Background service (`CommService`)
- Extends `WearableListenerService` and runs inside the phone app even when the UI is closed.
- Internally owns two `Handler` subclasses:
  - `PumpCommHandler` manages a `TandemPump` instance for real pump communication. It handles scanning, pairing (including `PumpFinder` hand-off), sending commands, caching recent responses (`lastResponseMessage`), bulk command routing, cache busting, bolus handling (with safety checks to require confirmation unless below threshold), and periodic refresh tasks.
  - `PumpLinkLoop` (`pumpcomm`) is the only one who decides that a connection is tried again: pauses, Android's own waiting, Bluetooth off and on, a refused pairing (never repeated). Whatever wants the link back calls it, and nothing else calls `startScan`. It holds the phone awake for the first seconds of a try and of a link (`LinkClock.stayAwake`), because the library and this app wait on timers there. Nothing may hold it awake while it waits. What it does is sent as `LinkState`; the cases are in `docs/redesign/changes/link.md`.
  - `PumpFinderCommHandler` is a lighter handler that uses `TandemPumpFinder` to discover pumps during initial setup.
- Message routing:
  - Wear ↔ Phone path strings follow a convention (`/to-phone/...` for watch→phone, `/to-wear/...` for phone→watch, `/from-pump/...` for pump→clients). The service re-broadcasts pump responses to both the phone UI and wear app using `sendWearCommMessage`.
  - `CommServiceCodes` values map to handler operations (start/stop, send command, cached command, pump finder, debug dumps, etc.). When adding new service actions, add enum cases and handle them in the relevant handler.
- Bolus flow: `BolusManager.confirmBolusRequest` stores the request with a secret of its own. One that was confirmed on the bolus page of this phone (`PhoneBolus.wasConfirmed`: exactly what stood on its card) goes on at once: "Review", then "Deliver", and nothing asks again. A button that gives insulin never comes up under the finger that tapped the one before (`placeOfQuestion`, `SlowButton`, `BolusTapsTest`). Any other is asked about: in the app when it is on the screen, else in a notification (`BolusNotifier`). Every yes, wherever it is given, goes through `BolusNotificationBroadcastReceiver`, which checks it, signs it with `InitiateConfirmedBolusSerializer` and hands it to `sendPumpCommBolusMessage`. The service feeds every answer of the pump to `PhoneBolus`, so a bolus is followed with the app closed, and is picked up again after the process was ended.
- `HistoryLogFetcher` coordinates background retrieval of pump history logs (with `LruCache`, concurrency control via coroutines + `Mutex`, and DB persistence).
- `AppVersionCheck` scheduled via `checkForUpdatesTask` hits `https://versioncheck.controlx2.org` shortly after service start when the user allows update checks.
- Service also listens to BLE state broadcasts, maintains a persistent notification summarizing pump status, and saves recent pump data into `DataClientState` (so the wear app can access last-known values via DataClient/SharedPreferences).

### Data persistence & DB layer
- `HistoryLogDatabase` is a Room database storing `HistoryLogItem` entities keyed by sequence ID + pump SID. `HistoryLogDao` exposes typed queries for counts, ranges, and latest logs, while `HistoryLogRepo`/`HistoryLogViewModel` provide coroutine/LiveData wrappers for the UI.
- Whoever changes `HistoryLogDatabase` raises its version and adds a migration to `HistoryMigrations`. `HistoryFileFactory` puts a file that can never be opened aside and begins a new one; errors that may pass go on to the caller. So every question to the history can throw (`SQLiteException`) and has to be caught outside the view model, whose flows give "nothing" and ask again. An uncaught one ends the app, and with it the Stop button for a bolus.
- When a glucose record was measured is said once, in `shared/cgm` (`sentAgain`, `recordedReadings`): after a gap or a restart the pump writes hours of readings down again. Never take the record's time for a reading, and ask `lastLive` for the present one.
- Which carbs were eaten and what an extended bolus has given is said once, in `shared/history` (`eatenCarbs`, `extendedBoluses`). The pump writes several records about each; never add them up.
- `HistoryLogFetcher` uses the repo to detect missing IDs and issues batches of `HistoryLogRequest`s until the DB is filled.
- `db/util/Converters` handle `LocalDateTime` ↔ epoch conversions.

### UI structure (Compose)
Read `docs/redesign/DESIGN.md` before drawing or changing a page: colours, type, parts, motion, words, and how a page talks to the pump. `docs/redesign/changes/*.md` say page by page what is deliberate, so
that nobody "repairs" it.

- `presentation/design` holds the parts (`CxPage`, `CxRow`, `CxButton`, `CxNumberField`, `CxDialog`, `CxBanner`, `CxChangeDialog`…), `presentation/theme` the theme. Colours, fonts and the glucose ranges are in
  `shared/.../shared/design`, because the watch uses them too. Never a literal colour or a Material part of its own in a page.
- `presentation/pump` holds what every page needs to talk to the pump:
  - `rememberPumpRefresh` asks for what a page shows, on opening, every minute, on pull, and after a reconnect.
  - `rememberPumpChange` + `CxChangeDialog` send one change and wait for the pump's yes, no or silence. A page never says that something worked before the pump did.
    A general error of the pump without the request's name is the answer to the one change that waits (`refusedOne` in `shared/.../pump/PumpErrors.kt`, for phone and watch), never with two waiting and never to a bolus. A plain refusal keeps its words and its "Try again".
  - What a pump takes from a phone is one rule, `PhoneChanges` (`shared/pump`): a bolus goes to every pump, everything else only to a Tandem Mobi, and nothing else while the model is not known. `changeBlocker` (phone and watch) asks it,
    and a page offers a change only where `rememberPumpOffers().changes` says so. A t:slim X2 is **not offered** what it does not take (no disabled button, no switch, no "Send it anyway"): its pages show the values and end with
    `OnThePumpLine(ChangeGroup.X)`, the way on the pump. Nothing is remembered about refusals any more. The temp rate has no button in the notification (`takesTempRates`), no shortcut (`PhoneShortcuts` publishes it only for a Mobi)
    and no link that opens it. The developer commands under Settings, Debug stay as they are.
  - A Control-IQ request marks exactly what differs from the pump (switch, weight, total daily insulin), and a sleep schedule request what differs from the schedule it replaces. Never send an unmarked change: the pump ignores it.
  - `rememberOvertaken` closes the way of a question whose ground has changed while it was open.
  - `toldApiVersion` (in `pumpcomm`) is what the pump has said about its protocol, or null. `PumpState.getPumpAPIVersion()` guesses as long as it does not know: good for choosing a request, wrong for
    telling the user what the pump can do.
  - Notifications are built with `buildCard` and never with `build` alone: right after an installation Android may not be able to draw the app's own layouts, and would end the app for it (`CardTrial`).
    They are shown and taken away with `Shade.show` and `Shade.takeAway`, never with `NotificationManager` itself, and end by themselves with `goesAfter`, never with `setTimeoutAfter`: Android 16 folds, mutes and mixes them up otherwise
    (`docs/redesign/changes/notifications.md`, "Several at once"). Only the card of the service goes its own way.
  - `PumpLastsKeeper` (service) gives the notification how long insulin and battery last (`PumpLasts`), from the pump's messages and the same estimates as the home page. It learns from two weeks of records at most every three hours (every 15 minutes while fewer than five days are known), never on the main thread, and works only when asked and only with the screen on. It reads messages by `PumpLevels.kt`, as `MainActivity` does.
  - `PhoneNoticeKeeper` (service, `pump/PhoneNotices.kt`) shows the two notices with a switch each: "Data has stopped" (rules in `DataGaps`, with one exact alarm (`wakeUpAt` in `WakeUps.kt`, the only place that sets any) for the time a gap is 30 minutes old, never a wake lock; it says since when, and never how long) and the quiet note about Control-IQ's boluses (`AutoBolusNotes`, from the answer about the last bolus). Both rules are plain classes with a clock from outside; change them there, with a test.
  - `NightAlertKeeper` (service, `pump/NightAlertKeeper.kt`) is the alerts for the night: the bedtime check, "The pump may be off", "No insulin for 20 minutes". Rules in `NightAlerts` (tested with whole nights, `PretendedNight`), exact alarms
    of Android that come to `NightAlertReceiver` in the manifest. The app rings by itself (`NightBell`), beside a silent notification that rings only where the bell cannot. `questionsAfter` asks for the sign of stopped insulin. It shares `PumpContact` with `DataGaps`, and one gap is never told by both. See `docs/redesign/changes/night-alerts.md`.
  - The Glucose widget (`mobile/.../widget`) is drawn by the service from the same `PumpCard` as the notification (`WidgetKeeper`, called from `showPumpNotification`): `widgetFace` holds the rules, `roomsOf` the sizes a widget really has, `look` what is shown in a room and how large, `WidgetViews` the RemoteViews. See `docs/redesign/changes/widget.md`.
  - `TandemApp` (`pump/TandemApp.kt`) is whether Tandem's own app can be holding the pump: for this pump, on the phone, switched on, not stopped. Then the home page, the notice and the setup name it first, always with "may be", and nobody is told to pair again. Otherwise nobody hears of it. See `docs/redesign/changes/link.md`.
  - `rememberIsThereOrWasJustNow` is for what would make a page jump if it came and went with every short drop of the link. Never for a number, nor for what is sent.
  - On a phone on its side (`isLowAndWide()`) `CxPage` and `CxDialogCard` stand in two columns and the tabs at the edge (`LandingRail`). One layout for both directions, so that nothing typed is lost: `docs/redesign/changes/sideways.md`.
  - `PhoneBolus` is the phone's one bolus. It lives as long as the process; the page, the bar above the tabs and the notification all show it.
- `MobileApp` wraps the root `NavHost`: FirstLaunch → PumpSetup → AppSetup → Landing. The pairing is the state machine `PumpSetupStage`; `screens/setup/PairingSteps.kt` turns a stage into a page.
- `Landing` is the app after the setup: the title line and tab bar (`LandingBars.kt`), the tabs and their pages (`LandingSection`, with `parent` for the way back), and the bolus and temp rate pages, which lie over
  everything.
- Pages are in `screens/sections`, their parts in `screens/sections/components/<area>`:
  - **Home** `Dashboard.kt`, `components/home`: glucose, chart, tiles, what is wrong with the link, and "How long it lasts" (`ForecastPage`, arithmetic in `shared/forecast`). The change since the last reading is `shared/design/GlucoseChange.kt`, Control-IQ's forecast for the chart (3 h and 6 h only) is `shared/forecast/ControlIqForecast.kt`, and what is still to come of an extended bolus is `shared/history/ExtendedBolusLeft.kt`. All three are for reading only and never reach `shared/bolus`.
  - **Alerts** `Notifications.kt`, `components/alerts`. Words for all alerts are in `shared/alerts`.
  - **Pump** `Actions.kt`, `components/pump`, and from there `CGMActions`, `CartridgeActions`, `ProfileActions`, `ControlIQSettingsActions`, `SafetyLimitsActions`, `QuickBolusSettingsActions`, `SoundSettingsActions`
    with their folders. What a t:slim X2 does not take from a phone is not offered there: the pages show the values and the way on the pump. Whether a number set in Control-IQ is still true is a `SettingCheck` (`presentation/pump/SettingChecks.kt`).
  - **Settings** `Settings.kt`, `components/settings`, and from there `NightAlertsSettings`, `NightscoutSettings`, `XdripSettings`, `Debug`, `FeatureFlags`.
  - **Bolus** `components/bolus`: `BolusScreen` (form → question → the page that follows the bolus), `BolusForm`, `BolusDialogs`, `BolusProgress`, `BolusDrop`. All logic is in `shared/bolus`: `BolusPlanner`
    (the dose), `BolusSession` (what is typed and answered), `BolusFlow` (one bolus from the tap to the pump's last word), `BolusWords`. Change it there, with a test, and never in a page. While a question about a dose stands, `BolusSession.stillHolds` works it out again every five seconds: the number on a button never changes, the question closes.
    The finger before a bolus (`presentation/pump/OwnerCheck.kt`) is asked for by the page right after "Deliver", and nowhere below it.
- Words and arithmetic live in plain functions beside the pages (`…Text.kt`, `…Words.kt`, `…Logic.kt`) and are tested without drawing.
- `PreviewState.kt` has `setUpPreviewState` (a store full of believable values), `CxPreview` and `LandingForPreview`, for previews, galleries and tests. When adding LiveData fields, add them there.

### Messaging helpers & utilities
- `DataClientState` writes summarized pump data into the Wearable `DataClient` (key/value pairs) for complications; `PhoneCommService` on the watch reads them back via `StatePrefs`.
- `AppVersionCheck/AppVersionInfo` look for a newer release of this fork on GitHub and say so in a notification.
- `ShouldLogToFile` gates file logging based on prefs.
- `AppVersionCheck`, `VolleyQueue`, and network calls rely on the `android.permission.INTERNET` declared in the manifest.
- `LaunchCommServiceBroadcastReceiver` starts the service again after the phone was restarted (`BOOT_COMPLETED`) or the app was updated (`MY_PACKAGE_REPLACED`), under the conditions in `PumpServiceStart`.

## `wear` module
### Entry points & navigation
- `MainActivity` (wear) initializes Timber, reads the start route from the launching intent, creates `WearApp`, and wires send lambdas similar to the mobile activity. It also listens for Wearable messages to update the local `DataStore` and routes actions to the phone via `sendMessage` or `sendPumpCommands`.
- `WearApp` defines a `SwipeDismissableNavHost` whose destinations come from `wear.presentation.navigation.Screen` (waiting states, landing dashboard, bolus flow, mode prompts, etc.). It wraps everything in a Horologist `Scaffold` so the time text, vignette, and position indicator automatically hide/show while scrolling.
  - Theme colors are read from `WearAppTheme`; user toggles for vignette/time text are persisted via `rememberSaveable`.
  - Scroll state is hoisted through `ScalingLazyListStateViewModel`/`ScrollStateViewModel`, allowing `PositionIndicator` and fade-out time text to reuse state on process death.
  - Bolus inputs (units/carbs/BG) live in hoisted mutable state so intermediate pickers can round-trip values before calling the phone service.
  - `RequestFocusOnResume` ensures rotary input focuses the active list when returning to Landing/Bolus, and `BottomText` renders the watch face footer on each screen.
  - Waiting/alert routes lean on `IndeterminateProgressIndicator`, `Alert`, or `FullScreenText` helpers, while `ReportFullyDrawn` marks startup completion for performance tools.
- The wear `DataStore` mirrors the fields in the phone store but omits some phone-only aspects. It also logs every update via Timber for debugging.

### Communication service & state sharing
- `PhoneCommService` (wear) mirrors `CommService` but only handles Wearable messaging, notifications about connection state, and updates `StatePrefs` for complications. It starts in the foreground, listens for pump status messages from the phone (`/from-pump/...` paths), and forwards them to the watch UI via `LocalDataStore`. It also ensures notifications are shown when the phone disconnects or background actions occur.
- `StatePrefs` persists small bits of state (connection, battery, IOB, CGM reading) in shared preferences; use this when complications need last-known values offline.
- `UpdateComplication` triggers watchface complication refreshes when new data arrives.
- `BolusActivity` is a simple launcher that opens `MainActivity` directly to the bolus screen (used by complications).

### UI & theming
Read `docs/redesign/DESIGN-WATCH.md` first. The watch has its own parts for a round screen in `presentation/design` (`WxScreen`, `WxList`, `WxStill`, `WxEdgeButton`, `WxRows`, `WxQuestion`, `WxEdgeLevel`…), and the
same helpers as the phone in `presentation/pump`.

- `ui/home`: `WatchHome` (glucose, insulin on board, the two gauges, rows to everything else), `WaitingScreen` (no phone, no pump, connecting), `ModeQuestions`.
- `ui/bolus`: form, wheels, question and stages. `WatchBolusBridge` (`presentation/pump/WatchBolus.kt`) runs the shared `BolusSession` over the link to the phone; the second yes is given on the phone.
- `ui/alerts`, `ui/chart`, `ui/basal`, `ui/sensor`, `ui/profiles`, `ui/temprate`, `ui/history`, `ui/more`, and `ui/setup` for the watch that holds the pump link itself (feature flag).
- Every page has its words in a `…Text.kt` beside it.

### Complications
- Complication services under `wear/complications` supply pump battery, pump IOB, CGM reading (one with its age, one with the trend arrow, one with the arrow and the change since the reading before, one as a scale of colours with a mark), and quick actions (bolus/app launch). They share helper data classes (e.g., `ButtonComplicationData`) and use `StatePrefs` to read cached values. When adding new complications, follow the existing pattern: build data via `DataFields`, respect recency thresholds, and provide preview data.
- `ComplicationToggleReceiver` and `ComplicationToggleArgs` support interactive complications (currently mostly boilerplate for future toggles).

## Messaging patterns & helper enums
- Message paths:
  - Phone UI ↔ service: Compose screens call `sendMessage` or `sendPumpCommands` (with `SendType`) which forward to `MainActivity` → Wearable MessageClient → `CommService`.
  - Phone service → UI/watch: `CommService` uses `sendWearCommMessage` to broadcast pump events (`/from-pump/...`) and service state updates.
  - Watch → phone: `MainActivity` (wear) or `PhoneCommService` sends `/to-phone/...` messages that `CommService` handles in `onMessageReceived`.
- When introducing new pump operations, decide whether they should bypass cache (`BUST_CACHE`), request cached data (`CACHED`), or just send raw commands. Update the corresponding command list constants so the periodic refresh logic keeps them in sync.
- `CommServiceCodes` + handlers are the authoritative map of what the service understands. Always add new codes there and ensure both handlers deal with them if needed (e.g., PumpFinder vs PumpComm).

## Debugging & logging
- Timber is globally configured via `setupTimber` with a custom `DebugTree` that can write to files (`debugLog-*.txt`) when enabled. File logging path is `/data/user/0/com.jwoglom.controlx2/files/`.
- The mobile Debug screen lets users send arbitrary pump messages, inspect caches/history logs, share logs, and toggle developer settings (Only Snoop Bluetooth, verbose logging, etc.). When you add new debugging utilities, hook them into this screen for easy access.
- `ShouldLogToFile` uses prefs to restrict which tags are persisted; keep tags consistent (e.g., `L:Messages`, `CommService`) to benefit from existing filters.

## Versioning & update checks
- Build metadata is provided by the Paperwork plugin (`build_time`, `build_version`) and shown in Settings (`AboutGroup`).
- `AppVersionCheck` asks GitHub for the latest release of this fork and sends nothing about the device. Releases are counted: their tag is the name of the version, such as `1.0.0-20261223-r7`, and the number at its end is `fork_release` in `build.gradle`. Respect the `Prefs.checkForUpdates()` toggle before initiating network calls.
- Releases must always be signed with the same private key, which is not in the repository (see the README). An app signed with another one cannot be installed over the last, and the pump would have to be paired again.

## Previews, galleries & tests
- `./gradlew testDebugUnitTest` runs all tests of all modules. They need no phone and no pump. Test data is made up; the repository is public.
- A test that opens `MainActivity` closes it at its end and lets the main looper `idle()`, see `PermissionQuestionsTest`. What is left in its queue is lost with the test, and Compose may wait for it for ever after: in another
  order (Gradle runs what failed last time first) every page test that came later timed out with `AppNotIdleException`.
- Galleries draw whole pages in every state, dark and light, without a phone: `<Area>Gallery : GalleryTest()` in `mobile/src/test/java/.../test/snapshots`, `Watch…Gallery` in `wear`. Record with
  `./gradlew :mobile:recordRoborazziDebug --tests "*HomeGallery*"`; the pictures land in `src/test/snapshots/gallery` and are not committed. After a change of a page, record its gallery and look at the pictures,
  also those at large text. `BolusFlowFilm`, `BolusMotionGallery` and `WatchBolusFilm` draw movements picture by picture.
- `AppWanderTest` uses the whole phone app at random with a pretended pump and looks after rules that must always hold. `WANDER_STEPS=2000 WANDER_SEED=7` makes it walk further and elsewhere.
- `BolusSimulationTest` and `WatchBolusSimulationTest` run hundreds of boluses with late, lost and doubled answers. Run them after every change in `shared/bolus`, with `BOLUS_SEEDS=6000` (and `--rerun`) after a larger one.
- The snapshots in `mobile/src/test/snapshots/roborazzi` are kept in the repository and compared by CI. Record them again when a change is meant to look different.

## Safety toggles & preferences
- Insulin delivery (bolus) actions are disabled by default: `Prefs.insulinDeliveryActions()` must return true before bolus commands are forwarded. UI surfaces and notifications respect this, so any new insulin-affecting feature must check the same preference.
- Connection sharing (`Prefs.connectionSharingEnabled()`) toggles whether the service enables PumpX2 features that coexist with the official t:connect app. It is switched off for good in this version (`FeatureFlags.ConnectionSharing`), and its row in the settings is hidden.
- Many screens abort their refresh loops if `Prefs.serviceEnabled()` is false—keep this guard in mind when adding new polling coroutines to avoid busy loops when the service is stopped.

## Additional development tips
- LiveData observers in `DataStore` log aggressively. When adding new fields, follow the same pattern (initialize `MutableLiveData`, optionally seed a default, and add `observeForever` logging if useful).
- When creating new pump commands, prefer using PumpX2 request builders (`CurrentBatteryRequestBuilder`, etc.) to ensure correct opcode/cargo formatting.
- The watch relies on phone state via Wearable DataClient (`DataClientState`) and SharedPreferences (`StatePrefs`); keep both in sync when introducing new data that complications or offline screens should display.
- What is typed on the bolus page is kept in `BolusSession`, and the temp rate in the fields of `DataStore`. Input that leads to insulin must survive a turn of the phone and must not come back hours later.
- Respect the message throttling/caching logic (`CacheSeconds`, `lastResponseMessage` map). Clearing the cache too aggressively can increase BLE load and battery consumption.
- `HistoryLogFetcher` uses coroutines with `Mutex` to serialize fetch ranges. If you adjust fetch sizes/timeouts, update the constants (`InitialHistoryLogCount`, `FetchGroupTimeoutMs`) thoughtfully.

## Cursor Cloud specific instructions

### Environment prerequisites
- The VM has JDK 21 pre-installed, which satisfies AGP 8.13.2's JDK 17+ requirement.
- Run `.codex/setup.sh` to bootstrap a repo-local Android SDK at `.android-sdk/`, accept licenses, install required packages (`platforms;android-35`, `platforms;android-36`, `build-tools;35.0.0`, `platform-tools`), and generate `local.properties`.
- The helper scripts are self-contained and use `python3` directly (no extra `python` symlink step is required).

### Running builds
Before any Gradle command, export the SDK environment variables (or source them from the helper scripts):
```
export ANDROID_SDK_ROOT="/workspace/controlX2/.android-sdk"
export ANDROID_HOME="/workspace/controlX2/.android-sdk"
export PATH="/workspace/controlX2/.android-sdk/cmdline-tools/latest/bin:/workspace/controlX2/.android-sdk/platform-tools:$PATH"
export GRADLE_USER_HOME="/workspace/controlX2/.gradle-home"
```
Then use the standard commands documented in the "Running & testing" section above.

### Key gotchas
- This is an Android-only project — there is no web frontend, backend server, or Docker dependency. The "hello world" verification is a successful `assembleDebug` producing APK files, since running the app requires an Android device or emulator.
- `compileSdk` is 36; ensure platform 36 is installed (the current `.codex/setup.sh` handles this automatically).
- The root `build.gradle` reads `local.properties` eagerly at configuration time. If `local.properties` is missing, Gradle will fail immediately. Always run `.codex/setup.sh` first.
- Roborazzi screenshot tests: record with `./gradlew :mobile:recordRoborazziDebug :wear:recordRoborazziDebug`, verify with `./gradlew :mobile:verifyRoborazziDebug :wear:verifyRoborazziDebug`. Golden images are stored in each module's test snapshots directory.

## Claude Code cloud sandbox specific instructions

The Claude Code cloud sandbox bootstraps the Android SDK and Robolectric offline JARs automatically before the agent starts, by running `.claude/cloud-setup.sh`. After that script completes:

- The Android SDK lives at `/home/user/controlX2/.android-sdk` with `build-tools;35.0.0`, `platforms;android-35`, and `platforms;android-36` pre-installed and `package.xml` files in place.
- `local.properties` is written with `sdk.dir=/home/user/controlX2/.android-sdk` and `use_local_pumpx2=false`.
- Robolectric instrumented JARs are pre-placed in `~/.robolectric/` and `CI=true` is exported so `mobile/build.gradle` activates Robolectric offline mode (no test-time downloads needed).
- `ANDROID_HOME` and `ANDROID_SDK_ROOT` are exported to `/home/user/controlX2/.android-sdk` via `$CLAUDE_ENV_FILE` and `~/.bashrc`.

### Running builds and tests
No manual env exports are needed. From the repo root:
```bash
./gradlew :mobile:compileDebugKotlin
./gradlew :mobile:testDebugUnitTest --tests "com.jwoglom.controlx2.CommServiceIntegrationTest"
./gradlew :mobile:testDebugUnitTest
```

### If the SDK appears missing
If a Gradle command reports "SDK location not found" or `$ANDROID_HOME` looks wrong (e.g. resolves to a literal `$REPO_ROOT/.android-sdk`), the session env drifted from what `.claude/cloud-setup.sh` writes. Re-run the bootstrap from the repo root:
```bash
bash .claude/cloud-setup.sh
```
The script is idempotent — it re-asserts env vars in `$CLAUDE_ENV_FILE` and `~/.bashrc`, prints a `WARNING` if the running env still doesn't match the installed SDK path, and reinstalls any missing SDK components. If you see the warning, the platform-level session env is overriding the script's write and needs to be fixed at the cloud-config level rather than in the repo.
