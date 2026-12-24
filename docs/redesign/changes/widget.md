# Widget

The "Glucose" widget for the home screen: `mobile/.../widget`, `res/layout/widget_*.xml`, `res/xml/glucose_widget.xml`. Every state in every size is in
`WidgetGallery` (`src/test/snapshots/gallery/widget-*.png`).

## What it is

- One widget that can be made larger and smaller. It has glucose with its arrow in the colour of its zone and under it how old it is, insulin on board, and the last three hours. 2 x 1 on a Pixel
  (172 x 104 dp) has all of it. **Lower than 84 dp** the chart is not there, and insulin on board only from 158 dp of width on. **Narrower than 150 dp** there is only glucose. **High and narrow** (150 dp and
  more, 2 x 2) insulin on board has its own row. No button, no name of the app. All of it opens the app.
- It is made from the same `PumpCard` as the pump's notification (`widgetFace`), with the rules of its closed form, so the two cannot disagree: a headline ("Pump out of reach",
  "Bluetooth is off", "Looking for the pump") stands in place of the number, an alarm stands in red (under the number, or in its place without glucose; an old number has its age beside the alarm, "Occlusion, 27 min ago", and where that does not fit the alarm stands alone), an old reading is grey with
  "Old reading, 27 min ago" (only "27 min ago" where there is no room for more, and TalkBack always says all of it), LOW and HIGH are words, and with no sensor insulin on board is the large number.
- A reading of now has its change before its age, "+0.3 · 3 min ago", in the words of the notification. It is an extra: it is written only where every number, every word and the chart stay
  exactly as they are without it (`look` compares the two). So a 2 x 1 with insulin on board has only the age, and larger sizes have both. Never the change without the age, never of an old
  reading, LOW or HIGH, and never beside an alarm.
- An old reading in a 2 x 1 says "27 min ago" in amber under a grey number, and not two small lines. An alarm with an old number leaves insulin on board out there, so that both words can be read.
- Name "Glucose", description "Glucose with its arrow and age, and insulin on board". The picture in the list is `widget_preview.png` (before Android 12) and `widget_preview.xml` (from there on).

## How it fits

- It is drawn for **exactly the sizes the widget has** (`roomsOf`): Android 12 and later say them for each widget, upright and on its side (`OPTION_APPWIDGET_SIZES`), and get one set of views for each. Before, and
  with a launcher that leaves the list empty, upright is the least width with the most height, and on its side the other two. While nothing is said it is 172 x 104. It is drawn again when a size changes. There is
  no list of sizes of our own.
- One function decides what is shown and how large (`look`): it takes the width, the height and the user's text size, and everything grows with the height without steps. The edge goes from 10 to 18 dp, the
  number up to 64, insulin on board up to 34, the words up to 17. The chart has the rest, at least 26 dp, and about half of the height in a 4 x 2. With larger text the chart gives its room first, then words go.
  Without a chart the numbers are larger and stand in the middle.
- The card is filled: a digit begins where the edge ends. A line of text has air above and below its letters, a quarter of the size of the number. `WidgetLetters` measures it with the phone's own font, and the
  views take it away with an edge below zero (`setViewPadding`). Do not "repair" these negative numbers.
- The chart's picture has exactly the size of its place. A low one uses all of its height and has no letters. From 64 dp on it has the two limits at its left edge, as on the home page, where the line leaves room for
  them.
- `WidgetRoomTest` measures all of this on the laid out views, in the rooms of real launchers (`Room`), for every state, at text 1.0, 1.3 and 2.0.
- The picture in the list (`widget_preview.xml`) has fixed letters in dp that fit 140 x 80, and its chart takes what is left. A horizontal `LinearLayout` is only as high as its highest child, also when its texts stand
  on one line: that is why the number in the row of its own keeps room below it.

## When it is drawn

- By the service, whenever the content of the pump's notification is made (`WidgetKeeper`, three lines in `CommService`): when it says something new, and with the minutes only while the screen is on. With the screen off the news are
  drawn without the picture of the chart. Its room stays empty, so nothing moves when the screen comes on and it is drawn. The pictures are kept as long as nothing in them has changed.
  `updatePeriodMillis` is 0. With no widget on a home screen nothing is drawn, asked or kept but the last thing said.
- After a restart of the phone, and in a process that Android has begun anew, before the service has said anything: "No reading yet, Open the app". When the service ends: "Pump not
  connected, Open the app to go on". Never the last number.
- A widget that is put on the home screen, or that Android asks about, shows what was said at most 90 seconds ago, and otherwise makes the service say it again first.
- If the service says nothing for 11 minutes (it was ended without a word, or the pump is silent and the screen is off), an alarm that does not wake the phone looks at the widget. With the service there it is asked to say it again, without
  it the widget says that there is no reading.
