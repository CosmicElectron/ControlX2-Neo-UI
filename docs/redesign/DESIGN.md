# How ControlX2 looks and speaks

Read this before drawing or changing a screen. The phone's home page (`Dashboard.kt`, `components/home/`) is the
example to follow.

## What it is for

Someone looks at this app many times a day, often for two seconds, sometimes half asleep, sometimes low. So:

1. **The answer first.** The thing a screen is for is the largest thing on it. Everything else steps back.
2. **One screen, one job.** At most one filled button on a page. Rarely used things go one level down.
3. **Never look surer than the pump.** A value that is old, unknown or merely sent says so. Nothing looks done before
   the pump has said yes.
4. **Calm.** Neutral surfaces, few lines, generous space. Strong colour is kept for meaning.

## Colour

Always through `Cx.colors` (or `CxTone`). Never a literal colour in a screen, never `MaterialTheme.colorScheme`.

| Meaning | Token |
|---|---|
| Page, card, raised (dialog), input field | `background`, `surface`, `surfaceRaised`, `surfaceInput` |
| Lines | `hairline` (between things), `outline` (around things) |
| Text: main, supporting, least | `text`, `textSecondary`, `textMuted` |
| Something to tap, and insulin | `accent`, `bolus`, `basal` (`basalQuiet`: basal on a chart, grey so that a bolus on its line stands out) |
| Glucose | `glucose(range)`: urgent low and low red, in range green, high amber, very high orange |
| Carbs, sleep, exercise | `carbs`, `sleep`, `exercise` |
| Stops, deletes, went wrong | `danger`, `dangerSoft` |

Colour never carries a meaning alone: there is always a word, an icon or an arrow with it. Dark comes first, light is
just as finished. Every text colour in the table reads at 4.5:1 or better on every surface (a test holds that).

## Type

Inter. `MaterialTheme.typography` for words, `CxNumbers` for figures people act on (`Hero`, `Dose`, `Large`, `Medium`,
`Small`). Nothing smaller than 12 sp. A unit stands smaller and quieter than its number: "4.10 u".

Digits of equal width belong to figures only: `CxNumbers` has them, and `TextStyle.forValue(text)` gives them to a value in a
row. In running text they also widen the hyphen, and "Control-IQ" falls apart.

## Parts

All in `presentation/design` unless noted. Use them as they are; do not restyle them in a screen.

- **Page**: `CxPage(title, onBack, innerPadding, refreshing, onRefresh, bottomBar) { item { … } }`. Brings the title
  line, the scrolling list, pull to refresh, room for the keyboard and the "Reconnecting" pill. A button that stays in view
  stands on a bar with an edge while the list goes on under it. Tab pages (Alerts,
  Pump, Settings) get their title from the frame and use `CxRefreshBox` with a `LazyColumn`.
  A row with a name (`item("dose")`) keeps what is in it, and the list holds on to it: what comes in above the first one lies
  out of sight. `CxPage` takes care of that; a list of its own with names needs `StayAtTop(list)`.
- **Cards**: `CxCard`, or `CxRowCard` for rows with `CxDivider(inset = CxRowTextInset)` between them. Never a card
  inside a card. `CxSectionTitle` names a group, 24 dp under the one before and 10 dp above its own. Its `place` says what
  the list around it already adds.
- **Rows**: `CxRow` (icon, title, subtitle, value, arrow), `CxSwitchRow`, `CxChoiceRow`. The whole row is the target. A row
  that is off fades, but not its subtitle and its value: they say why. A subtitle has one line, two at most.
- **Buttons**: `CxButton` with `PRIMARY`, `TONAL`, `DANGER`, `DANGER_SOFT`, `TEXT`; `CxIconButton`; `CxSegmented` for two
  to four choices.
- **Input**: `CxNumberField` (shows exactly the value it reports), `CxTextField`. In the light theme they have a thin edge.
- **States**: `CxBanner` (something to know, with what to do about it), `CxNote` (one that can wait: a low row with a cross), `CxEmptyState`, `CxLoading`, `CxPill`, `CxGauge`,
  `CxSteps`. A grey banner looks like a card, so that a quiet button can be seen on it.
- **Home chart**: labels in a row never lie over each other. Carbs without room for two labels share one ("45+15g", "80g in 4"),
  and of boluses the largest get their figure first.
- **Dialogs**: `CxDialog`: buttons full width and stacked, the main one first. For anything that changes something on
  the pump: `CxChangeDialog`.
- **Short "it worked"**: `CxNotices.show("Insulin stopped")`. Never for something that went wrong.

Icons: `Icons.Rounded.*`, and `CxIcons.Drop`, `.Pump`, `.Basal`. An icon stands next to a word, except in a title line.

## A phone on its side

`CxPage` and `CxDialogCard` put the button beside the content by themselves where the window is low and wide (`isLowAndWide()`). A page of its own that stacks things has to do the same. Look at every page
at 923 x 412 dp too, and at a page with a field also with the keyboard (`PhoneEdges`). A part that holds input is moved there, never composed anew. See `changes/sideways.md`.

## Motion

Motion shows where something went, or that something is done. It never makes anyone wait.

- Between two steps it is over in a quarter of a second (170 to 280 ms), and only one thing moves.
- What is the same before and after stands still. The dose keeps its place from the first question to the end of the bolus.
- A new page covers the old one, which does not fade at the same time. Two pages that fade into each other let what lies behind
  both shine through.
- What the user has just said counts at once on the screen. The page does not wait for the service to repeat it.
- The drop of a running bolus (`BolusDrop`) is the only thing that keeps moving. It is blue like insulin, never red.
- With Android's "Remove animations" everything jumps to its end and nothing is missing.

`BolusFlowFilm` and `BolusMotionGallery` draw these steps frame by frame on a clock that is moved by hand. Look at them after every
change: what flickers for three frames is not seen in a picture of the end.

## Talking to the pump

`presentation/pump` has the only two patterns.

**Reading.** `rememberPumpRefresh(fields, sendPumpCommands) { commands }` asks when the page opens, comes back to the
front, after a reconnect, every 60 seconds and on pull. Old values stay on the page while new ones are on their way.
Never blank a field to force a refresh, and never cancel a `rememberCoroutineScope`: it stays dead afterwards.

**Changing.** `rememberPumpChange(sendPumpCommands)` with `CxChangeDialog`:

```kotlin
val change = rememberPumpChange(sendPumpCommands)
var asking by remember { mutableStateOf(false) }

CxButton("Stop insulin", onClick = { asking = true }, style = CxButtonStyle.DANGER)

if (asking) CxChangeDialog(
    change,
    title = "Stop insulin?",
    text = "The pump stops basal and any running bolus until you start it again.",
    confirmText = "Stop insulin",
    confirmStyle = CxButtonStyle.DANGER,
    doneText = "Insulin stopped",
    onConfirm = { change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest())) },
    onClose = { asking = false },
)
```

It sends one request at a time, waits for the pump's yes or no, and shows a refusal or no answer in words. It also
refuses, before anything is sent, what this pump does not take from a phone, what is switched off by "Insulin delivery
actions", and everything while the pump is not connected.

Rules:

- What is sent is exactly what the dialog shows. Work the request out once, when the dialog opens, and show its values
  from the request, not from the input fields.
- A field that cannot be read as a number is an error in words. It is never silently zero or a default.
- Check ranges before the dialog, with the allowed range in the message.
- Glucose in and out in the user's unit (`ds.glucoseUnitPreference`), one decimal for mmol/L. A value the user did not
  touch goes back to the pump exactly as it came, never converted there and back.

**A t:slim X2 takes a bolus from a phone, and nothing else.** One rule decides (`PhoneChanges` in `shared/pump`, asked by `changeBlocker` and by the pages through `rememberPumpOffers()`): a bolus (permission, request, carb and
glucose entries, release, cancel) goes to every pump; everything else goes only to a Tandem Mobi; while the model is not known nothing else is offered. What a t:slim X2 does not take is **not offered at all**: no greyed button, no switch that
cannot be moved, no pencil, no "Change", no "Send it anyway". Its pages show the values, and the last item of the page is one quiet line with the way on the pump ("Change these on the pump: Options, My Pump, Personal Profiles, Pump
Settings."), from `ChangeGroup` in `PumpRefusal.kt`. What only explained the changing is left out. A pump of unknown model gets the values and no line.

A plain refusal by a Mobi keeps its words ("The pump did not accept this. Look at the pump's screen to see why.") and its "Try again". The app no longer remembers refusals per pump.

## Words

- Plain, full words. "Insulin on board" (not IOB), "Temp rate", "Basal", "Bolus". No protocol names, no raw numbers from
  the pump, no "cargo", "segment index" or "stage 5 of 7".
- Sentence case everywhere: "Stop insulin", not "Stop Insulin".
- A button says what will happen: "Deliver 4.10 units", "Save profile". Not "OK", "Yes" or "Submit".
- Units after the number with a space: `4.10 u`, `0.85 u/h`, `45 g`, `7.2 mmol/L`, `1 u for 12 g`. In a confirmation write "units" out.
- Times as people say them: "2 min ago", "at 3:05 pm", "Mon to Fri".
- One state has one name. "The pump is out of reach" and "Insulin delivery actions are off" (grey, with a lock) are the titles on
  every page, and the sentence under them says what it means there. Tandem's own app is called what Android calls it, and only named where it can be in the way (`TandemApp`). "Try again", not "Retry".
- What was heard before the link was lost is in the past tense and grey: "Control-IQ was on". Only an alarm, and that insulin was
  stopped, keep their red on Home: nobody may have seen to it yet.
- An alert has its name wherever it is shown, and the same colour as on the Alerts page.
- Say what to do next. "No sensor running. Start one on the pump." beats "CGM inactive".
- No exclamation marks, no jokes, no blame.

## Every page has all of these

Loading, nothing to show, disconnected (old values stay, greyed or marked, and nothing looks as if it could be changed), on a t:slim X2 (values and the one line, nothing to press), delivery actions
off, refused by the pump, no answer, and the longest text at a font size of 200 %. Touch targets are at least 48 dp.
TalkBack reads a row as one thing.

## Pictures

`mobile/src/test/java/.../test/snapshots/GalleryTest.kt` draws whole screens at the size of a Pixel 9, dark and light:

```kotlin
class PumpGallery : GalleryTest() {
    @Test fun connected() = shoot("pump-connected") {
        setUpPreviewState(dataStore)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    // `act` taps and types before the picture is taken
    @Test fun stopDialog() = shoot("pump-stop-dialog", act = { onNodeWithText("Stop insulin").performClick() }) { … }
}
```

Record with `./gradlew :mobile:recordRoborazziDebug --tests "*PumpGallery*"`, then look at every picture.
