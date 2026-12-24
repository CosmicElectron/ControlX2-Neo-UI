# Watch: the everyday pages (watch-daily)

Alerts, glucose chart, basal, sensor, profiles, temp rate, history and More, redrawn on the `Wx` parts. Nothing here
was tried on a real pump, phone or watch: see "Not proven" at the end.

Pictures: `WatchDailyGallery` (240 dp) and `WatchDailyGallerySmall` (192 dp) in
`wear/src/test/java/com/jwoglom/controlx2/test/snapshots/WatchDailyGallery.kt`, 130 states each, dark only, with the
large text size (1.6) and scrolled states.

## Defects fixed

- WCR-D04 (controls the X2 does not take): temp rate, profile switch, sensor start/pair/stop and alert clearing are
  offered only on a Mobi. On an X2 each page says where it is done ("Set it on the pump", `ON_THE_PUMP`, "Alerts are
  cleared on the pump") and nothing is sent. Before: the buttons were there and sent commands the pump ignores.
- WCR-D09 (alerts "No active alerts" while loading): "No alerts" is said only when the pump has answered alerts,
  alarms, glucose alerts and malfunctions since the page was opened. Otherwise the page says asking, incomplete (with
  "Ask again") or out of reach. Reminders are now asked for (`ReminderStatusRequest`, only where the pump's API has it).
- WCR-D10 (chart label truncates, constants disagree): the chart's numbers come from `GlucoseConverter` in the user's
  unit, one decimal in mmol/L, and the band limits are the same 70 and 180 mg/dL the phone draws. Before: 5.55 printed
  as "5" and two conversion factors were mixed.
- WCR-D11 (basal promises history): the basal page lists recent changes only when the watch holds the pump link and
  says "This watch keeps no basal history. The phone app has it." otherwise.
- WCR-D12 (G7 code and G6 start): the forms check the transmitter id (6 letters or digits), the sensor code and the
  pairing code (4 digits, kept as typed with leading zeros) before the question; the question shows exactly what is
  sent; the G6 start is not offered on a pump that cannot take it.
- WCR-D13 (last bolus line): not on these pages (home page). History shows a bolus cut short as "Bolus stopped early:
  2.10 of 4.10 u" and uses the local clock and date format.
- WCR-D16, WCR-D17, WCR-D18: only the parts on my pages. Alerts and History show words, never enum names (D18);
  rows keep their words whole on both sizes, with no overlap and no cut text (D17). The suspend chip, ControlIQ row and
  the bolus limits belong to the home and bolus pages.
- WBL-D26 (temp basal offered on an X2): the page says "Set it on the pump" and offers nothing.
- WBL-D27 (blank wheel positions): both wheels hold only values that can be sent (0 to 250 %, 15 minutes to 8 hours);
  every position is what is set.
- WBL-D28 (result never checked): the Set and Stop answers are read (`StatusMessage` status) and shown: "Temp rate set",
  "Not changed" with the pump's word, or "No answer". The read-back runs in the app scope, so it outlives the page.
- WBL-D29 (branch from old data): what the page offers is chosen only after the pump has answered since the page opened.
- WBL-D30 (no retry): six tries, then "No answer" with "Try again".
- WBL-D31 (u/h from the current rate): the meaning line works from the profile's own rate
  (`CurrentBasalStatusResponse.profileBasalRate`): "0.80 becomes 1.20 u/h until 2:13 am".

## Also changed

- Profiles: the active profile, its rates by stretch of the day, the others by name. IDP answers go through
  `idpManagerAfter`, so the active profile is the one the pump says.
- Chart: a line over the range band coloured like the phone, newest reading as a dot, its age ("Old reading, 41 min
  ago" when stale), 3 h by default, tap or crown to 6 and 12 h only when there is data for them. Opens from More and by
  tapping the glucose dial on the home page. The watch keeps what it hears for 13 hours (`glucose_trace`).
- No page turns for ever: every one has loading, empty (with a way to ask again where that helps) and out of reach.
- More: a short list of what this pump and role can do, "Open on phone", the version at the very end.

## Decisions

- The duration wheel steps by 5 minutes (the old one had every minute).
- Basal rate changes are left out of History (Control-IQ changes them every 5 minutes); they are on the Basal page.
- Units-per-hour entry for a temp rate was dropped; the meaning line shows the u/h instead.
- A chart and the wheels cap the text size at 1.15 so that their fixed geometry holds; the whole is read out by the
  page's description.
- Rows drop their icon on the small watch where the words would otherwise break in the middle of a word.

## Not fixed

- WBL-D40 (temp basal with delivery actions off may crash the phone service): not fixable in the watch UI. The watch
  now sends nothing in that state, but the phone-side handling is untouched.
- Basal limit caveat ("over the pump's basal limit") is not given on the watch: the limit is not read there.

## Not proven

- Nothing was tried against a real pump, phone or watch. Set/Stop temp rate, profile switch, G6/G7 and alert clear
  are written against pumpX2's own message classes and tests with made-up answers only.
- `ReminderStatusRequest` and the other requests now asked are unverified on a real X2.
- The chart's host-role history, the basal events and the History page read the database, which pictures cannot use.
- Crown behaviour on the wheels and the chart is untested on a watch.

## The protections of the phone

- Alerts: "No alerts" belongs to one visit. A visit starts anew when the page comes back to the front or the link comes back, answers count for
  two minutes, and answers from the phone's memory do not count as new. The page names what has not answered yet.
- Alerts, out of reach: "No alerts when last read" with its age, only when every kind was read. Otherwise "Alerts are not known" and what was
  never read.
- On the small watch with large text a long word such as "malfunction" is not broken, in any row. The icon gives way and the
  name grows a little less.
- More: "Force reload" is called "Restart phone app" and asks first. One tap sent it at once, also while a bolus was running,
  and the link over which that could be stopped was gone for a moment.
- Clearing an alert, switching a profile, setting or stopping a temp rate, starting or stopping a sensor: locked with "Out of date" when that
  has changed on the pump since the question opened, and closed when the app goes out of sight.
- A general error of the pump that names no request is the answer to the one change that waits. With two waiting it is nobody's, and it is never the
  answer to a bolus. The change ended in "no answer" before. The rule is the phone's (`refusedOne` in `shared/.../pump/PumpErrors.kt`), and so are the words.
- Temp rate: after the app was away the pump is asked again before anything is offered, and the wheels start anew after five minutes.
- Temp rate and basal: the time left is right when the pump's clock is not. The basal page shows a temp rate only once the pump has said in this
  visit that it runs; it showed the one of the last visit.
- Chart: a sensor below or above its scale is drawn at the edge of it and called LOW or HIGH. It was a hole in the line, just when the glucose was
  lowest, and the number above it was the last one before.
- Chart of a watch that holds the pump link: readings that were sent again are drawn when they were taken, each once.
- History: carbs are there once their bolus has given insulin, an extended bolus is one row with what it has given, and a bolus that has given nothing yet is no row.
