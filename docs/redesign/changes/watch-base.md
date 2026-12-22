# Watch: home page, waiting screens, questions, watch face: what behaves differently

## Defects fixed

- WCR-D01: glucose had no age and no validity. It now carries the time the sensor took it and the pump's word on whether it can be
  used. Older than 11 minutes, or from a link that is gone, it is grey, has no arrow and says how old it is, also in the arc of
  the other pages. A sensor off its scale says LOW or HIGH. A reading whose time is missing or lies ahead says "Time unclear".
- WCR-D02: after a start of the watch app a mmol/L user saw mg/dL until the next pump connection. The unit is now kept on the
  watch and known from the start. If the phone has never said it, the home page writes "in mg/dL" under the number.
- WCR-D03: left to the bolus area (the glucose picker).
- WCR-D04, home page and questions: sleep, exercise, stopping and starting insulin, temp rate and profiles are only offered for a
  Mobi. A t:slim X2, or a pump not known yet, does not see them, and an old way in says "Not from here". Nothing is sent.
- WCR-D05: a question sent its command and stayed as it was, or put a second home page on top of itself. It now waits up to 12
  seconds for the pump's answer, says "Sleep is on", "Not changed" or "No answer", and goes back to where it came from. After a
  swipe back from the home page the stop question no longer reappears. While the pump is being asked the page cannot be left.
- WCR-D05: the five reads after stopping or starting insulin were cancelled when the page closed. They now run to their end.
- WCR-D06: refreshing emptied the whole page. The old values stay. A value that never comes no longer makes the watch ask every
  2.5 seconds for ever: six times, then with the refresh of every minute.
- WCR-D06, E03: refreshing was dead for good once the screen had been off. It works again.
- WCR-D07: the sensor row counts days in use and names the 10 days it measures against, instead of "in 9d23h" and a promised end.
  A tap shows when the sensor was started and that its transmitter battery is fine. The transmitter has no row of its own any more:
  its trouble stands in the sensor row.
- WCR-D08: "null" at the lower edge is gone. A pump that is away is no longer called a missing phone (the phone's "not connected"
  answer was not read). A phone that leaves a check without an answer for 10 seconds is noticed: "No phone link", all figures grey.
  Waiting screens ask again every 10 seconds, other pages every minute.
- WCR-D13, home page: a bolus that was cut short says "Stopped early". Its age is given in words, not as month/day.
- WCR-D14: the battery on the watch face failed when nothing was stored. All three figures now show "--" then, turn grey with
  their age when older than 11 minutes, and are also stored when the watch itself holds the pump link.
- WCR-D14: a glucose reading was stored with the pump's clock taken for UTC. In Singapore it looked new for eight hours. It is now the
  real moment, and its age stands next to the number on the watch face, which goes on counting by itself.
- WCR-D15: a tap on the watch face or the bolus icon did nothing the second time, and threw away a bolus being entered. The bolus
  icon now always opens the bolus with the home page behind it, a bolus that is open stays open, and plain opening only opens.
  Pump replies left over from an earlier bolus are cleared on this way in (part of WBL-D06). The figures entered are not (WBL-D07).
- WCR-D15: the first waiting screen was there twice. Clearing the way back only worked from the first screen, so pages piled up.
- WCR-D16, D17: one row for each thing, in words. No overlapping text, nothing under 12 sp.
- WCR-D18: "Sleep" instead of "SLEEP". An unpaired pump says what to do. Insulin on board has two decimals, also on the watch face.
  The watch app is no longer debuggable in a release build.
- WCR-D19: the colour of the number comes from the number and no longer from the pump's alert icon, which arrives separately.
- Not in the inventory: the profile page fell over whenever its data was not complete yet. One line, the page itself is not redrawn.
- Not in the inventory: the coloured bars on the watch face were drawn without colour (`Color.value` is not an Android colour).

## Other deliberate changes

- The home page also asks for active alerts (seven reads more, with every refresh) and shows how many there are.
- New on the first view: what the reading means, and one short word under the clock for the most important thing: no link, a pump
  error, insulin stopped, alerts, temp rate, exercise or sleep, in that order.
- Colours start at the phone's limits: battery amber below 25 % and red below 10 %, insulin amber below 50 u and red below 20 u
  (were 50 and 25 %, 75 and 35 u).
- A pump error stands in a row of its own with its whole headline. The other pages say "Pump error" at their lower edge.
- "Stop" on the waiting screens did nothing on a watch that listens to the phone. There it is now "Open on phone". It stays, as
  "Stop trying", on a watch that holds the pump link.
- The five unused colour themes are gone. Older pages take the new colours and the Inter font.
- The texts of the watch's own notification and the names of the watch face figures are plain words.
- `Prefs` keys are added, none is changed: `StatePrefs_cgmStatus`, `StatePrefs_pumpModel`.

## Not fixed here

- WCR-D03, D03b: glucose picker. Bolus area.
- WCR-D04, settings page, temp basal, profiles, alerts and sensor pages: they still offer what an X2 does not take. Those pages are
  redrawn later; `isMobi()` and `WxChangeQuestion` are ready for them. Sleep and exercise in the settings page already end in "Not from here".
- WCR-D09 to D12, and the rest of D13 and D18: the pages they are about are redrawn later.
- G18: whether the phone app survives a command it may not send while "Insulin delivery actions" is off is not known. That code is off
  limits here. The watch cannot see the switch, so it can only say "No answer" and name it.
- The pump's clock is taken to show the time of the zone the watch is in, as everywhere in the app. If the pump's clock is slow or in
  another zone, readings look older than they are. If it is fast by more than ten minutes they say "Time unclear". If it is fast by
  less, an old reading can look up to ten minutes younger.
