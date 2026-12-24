# The watch

Read `DESIGN.md` first: its rules on words, colour, honesty and talking to the pump hold here too. This page is about what is
different on the wrist. The example to follow is `wear/.../presentation/ui/home/`.

## What is different

- **One glance.** The first view of a page answers its question without a touch. Everything else is below it.
- **Pure black.** `Wx.colors` are the phone's dark colours on black. There is no light theme. Glucose is the only large
  coloured thing.
- **Round.** Nothing important in the corners. `WxList` and `WxStill` keep the space free. Look at every page at 240 dp and at
  192 dp (`isSmallScreen()`), and at 216 dp, the 40 mm watch. Nothing written comes nearer to the round edge than `WxEdgeMargin`
  (measured at the corner of its box); `edgeInset` gives the distance from the screen's side for a thing that stands at a given height.
- **Three sizes.** `isSmallScreen()` is 192 dp, `isLargeScreen()` begins at 44 mm (240 dp), and the 40 mm watch is between them: letters as on a large one, less air. The button along the edge
  has `edgeButtonHeight()`. A line that must stay whole goes into `FitWidth`.
- **Sizes.** `WxType` for words, `WxNumbers` for figures, nothing under 12 sp, 48 dp for every target. Lists grow with the text
  size the user has chosen. Only a view that must fit the screen whole may stop it, with `CapFontScale`.
- **Crown.** Every list turns with it. `WxList` and `WxStill` bring that; do not add focus requesters.

## Parts (`presentation/design`)

```kotlin
WxList(title = "Alerts") {                                   // clock, list, scroll mark, crown
    item { WxRow("Basal", icon = WxIcons.Basal, value = "0.85", unit = "u/h", note = "Raised by Control-IQ") { open() } }
    item { WxSwitchRow("Send readings", on, ::setOn, note = "Every five minutes") }
    item { WxRow("History", icon = Icons.Rounded.History, quiet = true) { open() } }  // only leads somewhere
}
```

| Part | For |
|---|---|
| `WxList`, `WxTitle`, `WxGroupTitle` | A page with rows |
| `WxStill` | A page with one thing in the middle; `bottom` for a button along the edge |
| `WxRow`, `WxSwitchRow` | A fact, a way on, a switch. `dimmed` for old values, `tone` for meaning |
| `WxEdgeButton` | The one main action, along the lower edge. Must touch the bottom and have the whole width |
| `WxButton`, `WxTextButton` | `MAIN`, `QUIET`, `DANGER`, and the smaller way out below them |
| `WxQuestion`, `WxResult` | One question, or what came of something, on the whole screen |
| `WxChangeQuestion` | A question that changes the pump, see below |
| `WxWheelFrame` | Around a number wheel: name, range, band, and a button with the number in it |
| `WxGaugeArc` | A level along the side, always with a figure next to it |
| `WxLoading`, `WxEmpty`, `WxEdgeWait` | The first answer is still to come; the pump has answered and there is nothing |
| `WxEdgeLevel` | A ring around the edge that fills: a bolus under way, the time that is left for a yes. `alive` lets its end glow, for what goes on by itself |

A page built from these gets no scroll argument in `WearApp`. The Scaffold there draws clock and scroll mark only for the older
pages that still carry `SCROLL_TYPE_NAV_ARGUMENT`. Use `backToHome()` to go home, never `navigate(Landing)`: that puts a second
home page on top of the one below.

## The pump (`presentation/pump`)

**Reading.** `rememberPumpRefresh(fields, sendPumpCommands) { commands }`, as on the phone. Old values stay. It gives up on a
value that never comes after six tries and leaves it to the refresh of every minute.

**The link.** `rememberPumpLink()`: `CONNECTED`, `RECONNECTING`, `NO_PHONE` (the phone left a check without an answer) or `OFF`.
Anything but `CONNECTED` makes every figure grey.

**Changing.** `WxChangeQuestion` with `rememberPumpChange`. It sends one request, waits for the pump's yes, and says a no or a
silence in words. While it waits the page cannot be swiped away.

```kotlin
val change = rememberPumpChange(sendPumpCommands)
WxChangeQuestion(
    change,
    title = "Stop insulin?", confirmText = "Stop insulin", doneText = "Insulin stopped",
    confirmStyle = WxButtonStyle.DANGER, tone = WxTone.DANGER,
    onConfirm = { change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest()), readTimes = 5) },
    onClose = { navController.popBackStack() },
)
```

Work the request out from the same value as the words, and keep both as they were when the question opened (`ModeQuestions.kt`
shows how). A question never follows the pump: it would turn into its opposite under the finger. Tell `WxChangeQuestion` with
`overtaken` when what it names has changed meanwhile (`rememberOvertaken`), and it says "Out of date" and can only be closed. It
closes by itself when the app goes out of sight, and what was refused or not answered before that is not offered again.

**What a t:slim X2 cannot do is not offered.** `isMobi()` tells; a pump not known yet counts as an X2. `PumpChange` refuses it as
well, before anything is sent, by the same rule as on the phone (`PhoneChanges` in `shared/pump`: a bolus goes to every pump, everything else to a Mobi only). The phone's switch "Insulin delivery actions" cannot be seen from the watch: with it off the phone
sends nothing, and the change ends as "No answer".

**Glucose** never stands without its age. `rememberGlucoseNow()` gives the reading with its own time, `glucoseLine()` the words,
`isCurrent()` whether it may have its colour. A reading from more than ten minutes in the future has an unclear time, not a new one.

**Times of the pump** are readings of its own clock, which can be hours off. They go through `presentation/StoredTimes.kt`, which puts
real moments into the store and corrects them once the pump has said what its clock shows. A page that shows an age asks
`TimeSinceResetRequest` along with the rest. `StatePrefs` does the same for what is kept between starts and for the watch face.

**Nothing is only empty.** "None" and "No alerts" need an answer to every question, in this visit and not older than two minutes
(`alertsKnowledge`). Insulin on board, the levels and the rows turn grey after eleven minutes without an answer.

**On the watch face** a figure has to grow old without the app: `figureTimeline` gives the face its later looks along with the first.
After eleven minutes it is an old one with its age, after an hour there is no number any more (battery: twelve hours). A figure
that sends no age (`neverAge`, "Glucose with arrow") has to go after eleven minutes.

The small image is the trend arrow (`FaceText.trend`, `ic_face_arrow_*`), and only while `GlucoseNow.trendAt()` gives one: the home page
and the face share that rule. Which reading an arrow is about is decided in `isArrowOf`. `StatePrefs.glucose()` gives the arrow
of an old reading too, so ask `trendAt()` and never draw `trend` as it is. Vectors of one colour, never a `<rotate>`: another app
draws them. Services in `complications/` keep their class names for ever, because faces remember them; the label may change. Ask for a redraw
with `UpdateComplication`, which leaves out what would look the same.

**The bar of glucose is a scale.** `FaceText.scale` has seven colours, because a face takes no more, each on the same length, and from 33 to 290 mg/dL
two of the borders are 70 and 180. "Glucose with arrow" sends that, "Glucose with age" one colour for the whole bar. `FaceText.pieces` is the same
with true lengths and a white mark at the reading, for faces that draw a bar in pieces (`WEIGHTED_ELEMENTS`): "Glucose on a colour scale" offers only
that, so a face lists it only when it can draw it. Whether a face uses the colours it is given is up to the face.

## Pictures

```kotlin
class AlertsGallery : WatchGalleryTest() {
    @Test fun two() { dataStore.ordinary(); dataStore.alerts(2); shoot("alerts-two") { AlertsPage() } }
    @Test @Config(qualifiers = SMALL_WATCH) fun small() = …
}
```

`./gradlew :wear:recordRoborazziDebug --tests "*AlertsGallery*"` writes them to `wear/src/test/snapshots/gallery/`.
