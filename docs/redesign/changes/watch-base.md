# Watch: home page, waiting screens, questions, watch face: what behaves differently

## Defects fixed

- WCR-D01: glucose had no age and no validity. It now carries the time the sensor took it and the pump's word on whether it can be
  used. Older than 11 minutes, or from a link that is gone, it is grey, has no arrow and says how old it is, also in the arc of
  the other pages. A sensor off its scale says LOW or HIGH. A reading whose time is missing or lies ahead says "Time unclear".
- WCR-D02: after a start of the watch app a mmol/L user saw mg/dL until the next pump connection. The unit is now kept on the
  watch and known from the start. If the phone has never said it, the home page writes "mg/dL" beside the number, under the arrow.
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
- A reading for which the pump gives no time says "Time unclear", also when it is a live one.

## The protections of the phone

- **The pump's clock.** The ages of the glucose, of the last bolus and of the sensor, on every page, in the chart and on the watch face,
  are right when the pump's clock is not. The pump is asked what its clock shows with every refresh, and what it said is kept between
  starts. When somebody sets the pump's clock, what happened before stays where it was. Readings heard before the pump first said its
  time are moved to their place once.
- **Alarms.** The word under the clock is red and says "Pump alarm", "2 alarms" or "Malfunction", before everything except a lost link.
  An occlusion was one of "3 alerts" in amber. The row names it. A malfunction is no longer hidden by a reminder or an alert with the
  same number. "None" stands there only when the pump has just answered about every kind; before, two of six kinds were enough, and an
  answer from last night counted.
- The home page also asks for reminders, which it counts, and no longer for what the pump's software does not know. A pump that does not
  know a request answers with an error, and that could stand on watch and phone as "The pump rejected a request".
- The watch learns the version of the pump's software from the pump's answer, which passes by on its way to the phone, and asks for it as
  long as it does not know it. The library in the watch only guessed.
- **Basal.** A stopped pump shows 0.00 whatever was heard before. In a language with a decimal comma "0,85" became "085".
- **Hours later.** When the app comes back to the front, insulin on board from five hours ago is grey and says so until the pump answers. So
  are the levels at the edge and the rows. It all looked like now.
- **Questions.** "Stop insulin?" became "Start insulin?" in the same place when somebody stopped the pump itself. Now it says "Out of date".
  Questions close when the app goes out of sight, and "Try again" is not offered for something from before that, nor when the pump has
  meanwhile done it.
- When the pump says no, the words are those of the phone, without the numbers of the protocol.
- "Pump error" is no longer said for something that passes by itself, such as a pump that is busy for a moment. The phone never did. The
  waiting screens say what is wrong instead of only waiting.
- When another pump is paired, nothing of the last one stays on the watch or its face.

## The watch face

- A figure grows old by itself, also while neither the app nor its service runs: after eleven minutes it is an old one with its age, after
  an hour the number is gone and only its age is left ("--", "2h"). Many watch faces leave out the small signs of age, and then a
  number from two hours ago looked like one of now. The battery keeps its number for twelve hours.
- A reading without a time, or with one that lies ahead, is no number there. It was one, without any age.
- After a restart of the watch, or an update of the app, the watch listens to the phone again by itself. The face got nothing new until the
  app was opened. This needs the permission to be told of a restart, which Android gives without a question.
- The chart also fills while the app is closed, from the same readings as the face.
- **The arrow.** The small image of the glucose is the pump's trend arrow while the reading is of now, a drop when the arrow is not known,
  and a clock when the reading is old. It was a line that rises, whatever glucose did. TalkBack says "rising slowly". The arrow is kept with
  its reading: it goes when that is eleven minutes old, one from before the reading does not stand next to it, and one that comes when the
  next reading is due waits for that. When the pump shows none any more, it goes at once. Another pump forgets it. The waiting screens show
  the last number without it.
- **Two glucose figures** in the list of the watch: "Glucose with age" is the one that was "Glucose", with the same class, so faces keep it.
  "Glucose with arrow" is new. It has no title, because many faces have one place for either the title or the small image. Without an age next
  to it an old number would look like one of now, so there it is gone after eleven minutes and not after an hour.
- **The bar is a scale**, asked for by a user who had a grey one: low, in range, high and very high in their colours, with the borders at 3.9 and
  10.0 (70 and 180). "Glucose with arrow" gives the face these colours, and the bar reaches as far as the reading. A third figure, "Glucose on a
  colour scale", shows the whole scale with a white mark at the reading, and the part it is in shines. It stands in the list only where the face can
  draw a bar in pieces. Not known: which faces of Samsung use the colours of an app at all.
- 181 mg/dL is "10.0" like 180, and was amber beside a green one. In mmol/L the number that is written decides the colour, on the watch as on the
  phone.
- The face is asked to draw the glucose only when it looks different, and waits up to two seconds for the arrow of a new reading. Android wants
  no more than one such request in five minutes on average, and the pump sends the same reading many times over.
- When the phone connects to another pump, the figures of the last one go from the face at once.

## Services and storage

- The notification of the service that listens to the phone names the time it last heard something, and notices a pump that is away. It said
  "Pump connected" for as long as nobody said otherwise.
- On a watch that holds the link itself: the service asks for the same things every five minutes as the phone's (basal, clock, last bolus,
  glucose and the arrow are new), its notification says what the phone's says, and forgets the old numbers on a reconnect. A restart after a setting also comes when
  the app is left right after the tap.
- Nothing of the watch goes into a backup or to a new watch. The pairing code, the keys to the pump and the secret of the Nightscout site were
  in it.
- New `StatePrefs_` keys: `pumpClockShown`, `pumpClockAt`, `pumpClockConfirmed`, `cgmReadingSent`, `cgmReadingHeard`, `pumpName`, `pumpApi`, `arrow`,
  `cgmReadingArrow`, `faceAsked`. None is changed.

## Left

- The watch cannot take over the link to the pump: its service waits for an agreement to the terms (`tos-accepted`) that nothing on the watch asks
  for, and for the permission for nearby devices, which nothing asks for either. This was so before the redesign, and the way there is hidden behind
  a feature flag. The pages for it are kept right, and that is all.
- The history of a watch that holds the link itself is put in its place by the pump's clock of now. If that clock was set lately, what the pump
  wrote down before is off by that much there. The phone reads the change from the records.
- Not tried on a watch: that the face of a Galaxy Watch goes through the later looks by itself. If it does not, it draws them with its
  next regular update, as before. "Glucose with arrow" could then keep an old number for up to five minutes longer.

## Glucose and change

- New figure "Glucose and change" (`GlucoseChangeComplicationDataSourceService`) beside "Glucose with arrow": the same number and arrow, and the
  change since the reading before as its title ("+0.3"). The watch keeps its own short trace of readings (`GlucoseTrace`) to tell it. With no
  second reading four to seven minutes before, or an old one, there is no title. A round slot has no room for the arrow beside a title, so the name does not promise it. It is not set for a face by itself.
- Not tried on a watch: whether a Samsung face shows a title above the number.

## A 40 mm watch (216 dp)

- It has the letters of a large watch and less room, and the lines stood on each other. Now the button along the edge is 49 dp high instead of 54 (`edgeButtonHeight`, below 225 dp), and what it gives up is
  the air between the lines, on the home page as on the bolus pages. It is still a target of 48 dp. At 240 dp only the arcs of the home page end a little lower.
- Home page: the arcs of battery and insulin left end below a wide number ("22.4"), which touched them. Such a number is a little smaller at 216 dp, and what stands under it keeps its place. A line that is too
  wide for the room between the arcs ("Old reading, 1 h 5 min ago" in large text) gets smaller as a whole (`FitWidth`) and is never cut.
- A word on the button along the edge ("Review 12.35 u") fits into its curve at every text size.
- A question with two buttons has no icon there, so "Cancel" is seen without scrolling. Rows leave their icon out in large text where a word is long ("Weekday", on a
  larger watch "Nightscout"). Before that the word was broken. The title of a question that fills the screen stands where the round is narrow: it gets a little smaller, or breaks sooner, and is not cut (`RoundScreenTest`).
- `HomeRoomTest` measures the first view of the home page at 192, 216 and 240 dp, in normal and large text, with the widest numbers. The gallery has the same as `home-216-*`.

## In the release

- A release has no preview page of Compose any more (`ui-tooling`, which horologist brought along too). Any app on the watch could open it. The phone's release never had one.
