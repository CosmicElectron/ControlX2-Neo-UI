# Home page and frame: what behaves differently

- DSH: pulling down or tapping refresh no longer blanks every figure. The old ones stay until the pump has answered.
- DSH: refreshing works again after the app has been in the background (the page's scope was cancelled for good).
- DSH: the chart draws sleep and exercise only for as long as they lasted. The records that end a mode were thrown away.
- DSH: the chart's "now" moves on while the page is open.
- DSH: a glucose below or above the sensor's scale says LOW or HIGH. It said nothing before.
- DSH: a reading older than 11 minutes turns grey and says how old it is. It looked current before.
- DSH: a stopped pump is named in red at the top of the page and in the basal tile.
- A bolus and a temp rate open full screen, and close with the cross or the back button. The old sheet closed with a swipe.
- Back leads from a page inside a tab to that tab, then to the home page, then out of the app. It left the app at once before.
- While reconnecting, the line at the top says so. Help appears after 15 seconds, or at once for a known error.
- Shared helper for changes on the pump (`presentation/pump/PumpChange.kt`): waits for the pump's answer, and sends nothing
  that this pump does not take, that "Insulin delivery actions" forbids, or while the pump is not connected. An error the
  pump gives to a request that is on screen is shown there and no longer kept as a general error.
- Changes to segments, profile settings, Control-IQ settings, limits and the sleep schedule count as insulin delivery actions
  too. pumpX2 does not mark them, so they went out with the option switched off.
- The app is not debuggable any more in a release build, which makes it faster. Debug builds still are.
- The phone can be turned, or switched between dark and light, without the app starting over. A running bolus stays on screen.
- New: dark, light or the phone's theme.
- `pumpTimeToLocalTz` uses the daylight saving of the day it converts. It used today's.

## Later: what is known, and no more

- **Every time of the pump is the real moment**, also when its clock is off: the age of the glucose, of the last bolus, the
  sensor's days, a temp rate, fills, "stopped since", the chart. Ages used the pump's clock as if it were the phone's.
  An answer that comes before the pump has said its time is put right as soon as it has. Home asks for the pump's time with
  every refresh, so a clock set by hand is noticed, and what happened before that stays where it was, on the chart too. That holds
  for the whole length of the chart, also when the clock was put forward, and with a pump that writes seldom.
- A time that lies more than ten minutes in the future reads "time unclear". It read "just now", in full colour. So does a
  reading for which the pump gives no time.
- New: when the pump's clock is five minutes or more off, Home says so once, with the way to "Set the pump's clock".
- An alarm or a malfunction on Home is red and has its name. It was one of "2 pump alerts", in amber. Home and the number on
  the Alerts tab count the cards of the Alerts page, and Home now asks for reminders, because it counts them.
- The chart draws basal, sleep and exercise only as far as the pump's records tell: up to now while they are all here, else to
  ten minutes after the last one, and not across a silence of more than an hour and a half. It drew the last rate up to now.
- The chart asks the database a question that stays the same for ten minutes, reads each record once, and not on the main
  thread. It read everything again every minute, reaching back to the moment the pump connected.
- Readings below and above the sensor's scale are on the chart, along its lower and upper edge, and are called LOW and HIGH
  under the finger. They count as outside in the time in range. The pump writes down 0 for them, which was a gap: a day with a
  severe low looked better than it was.
- Right after the first pairing the chart, the time in range and the estimates fill in. They needed a restart of the app.
- Another Tandem pump nearby no longer changes the name of the pump in the app, and with it the model it believes to talk to.
- An app that is opened after the service has connected knows that it is connected. It said "Can't reach the pump".
- The question for the battery is the one this pump's software understands best. The old one does not tell about charging, and
  "Charging" disappeared again after a minute. An answer without that word no longer counts as "not charging".
- A stopped pump shows 0.00 u/h. The rate from before could stay up for a moment.
- Where the phone's language has a decimal comma, the basal reads "0,85" and not "085", and the estimate uses the same number.
- "Last 24 h" under the time in range needs 22 hours of readings, not two readings that are 22 hours apart.
- The notification forgets insulin on board and the other numbers when the pump connects again, and asks for them at once. They
  stood there with the time of the connection, however old they were.
- With large text the choice of hours goes under the Control-IQ pill, names of tiles take two lines, and the chart gives its
  letters more room. The names under the tabs grow to one and a half times at most: five of them have no room for more.
- The notice about the pump's alerts is as red as the Alerts page. "Battery very low" and an urgent low were amber and one of "3 pump
  alerts". Every alert has its name there now, and reminders alone are blue.
- "Control-IQ on" becomes "Control-IQ was on", in grey, while the pump is out of reach. Sleep and Exercise lose their colour then.
- "Insulin is stopped" becomes "Insulin was stopped" while the pump is out of reach, and says to look at the pump. It stays red.
- The line at the top says times like the rest: "Last heard 1 h 15 min ago" and not "1h15m ago".
- The title of the help with a lost link is "The pump is out of reach", as on every other page.
- In the chart, carbs that are close together share one label ("45+15g", four and more "80g in 4"). The dot of one lay over the
  label of the other. Of boluses that are close together the largest has its figure, and no figure crosses another bar.
- Insulin on board that is not known is grey and not blue.
- An error with the link offers "Try again" where it said "Retry".
- Carbs are on the chart once the bolus they belong to has given insulin, with the last figure that was typed. Without a bolus, or
  with one that gave nothing, they are not there: the pump writes them down before the bolus. Two meals stay two.
- A reading that the sensor sent again after a gap or a restart of the pump is drawn when it was taken. All of them stood in one
  upright line where the pump wrote them down. One that is there already counts once, also in the time in range, and none of them is ever
  the latest reading (`CgmDataPoint.isSentAgain`, `lastLive`). Rows from before are drawn right too; nothing in the database changes.
- An extended bolus is one bar where it began, with all it has given. The pump writes down every few minutes how much that is so far, and each
  of these records was a bar of its own.
- New: when the history on the phone had to be begun anew, Home says so once, with the reason and that the pump is not affected.
