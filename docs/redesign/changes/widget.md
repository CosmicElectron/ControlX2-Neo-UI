# Widget

The "Glucose" widget for the home screen: `mobile/.../widget`, `res/layout/widget_*.xml`, `res/xml/glucose_widget.xml`. Every state in every size is in
`WidgetGallery` (`src/test/snapshots/gallery/widget-*.png`).

## What it is

- One widget that can be made larger and smaller. **Small** (2 x 1 and up): the number with its arrow in the colour of its zone, under it how old it is. **Wider** (190 dp and
  more): insulin on board beside it. **Two rows high and wide** (120 dp high, 190 dp wide and more): the last three hours as in the notification. No button, no name of the app. All of it
  opens the app.
- It is made from the same `PumpCard` as the pump's notification (`widgetFace`), with the rules of its closed form, so the two cannot disagree: a headline ("Pump out of reach",
  "Bluetooth is off", "Looking for the pump") stands in place of the number, an alarm stands in red (under the number, or in its place without glucose; an old number has its age beside the alarm, "Occlusion, 27 min ago", and where that does not fit the alarm stands alone), an old reading is grey with
  "Old reading, 27 min ago" (only "27 min ago" where there is no room for more, and TalkBack always says all of it), LOW and HIGH are words, and with no sensor insulin on board is the large number.
- Android 12 and later get all sizes (`RemoteViews` with a map of `SizeF`) and choose by themselves, with Android's own corners and its dark and light. Before that the options of the widget say
  how much room there is (`sizeFor`). Text sizes are worked out from the smallest room of each size and the user's text size (`WidgetLook`), because a launcher cannot measure for us.
- Name "Glucose", description "Glucose with its arrow and age, and insulin on board". The picture in the list is `widget_preview.png` (before Android 12) and `widget_preview.xml` (from there on).

## When it is drawn

- By the service, whenever the content of the pump's notification is made (`WidgetKeeper`, three lines in `CommService`): when it says something new, and with the minutes only while the screen is on. With the screen off the news are
  drawn without the chart, which is ten pictures; the screen coming on draws it all.
  `updatePeriodMillis` is 0. With no widget on a home screen nothing is drawn, asked or kept but the last thing said.
- After a restart of the phone, and in a process that Android has begun anew, before the service has said anything: "No reading yet, Open the app". When the service ends: "Pump not
  connected, Open the app to go on". Never the last number.
- A widget that is put on the home screen, or that Android asks about, shows what was said at most 90 seconds ago, and otherwise makes the service say it again first.
- If the service says nothing for 11 minutes (it was ended without a word, or the pump is silent and the screen is off), an alarm that does not wake the phone looks at the widget. With the service there it is asked to say it again, without
  it the widget says that there is no reading.
