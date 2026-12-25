# Bolus: what behaves differently

The bolus was not only redrawn. Its logic was rewritten in `shared/.../shared/bolus/`, where it can be tested without a
phone or a pump: `BolusPlanner` (what would be given), `BolusFlow` (one bolus from the tap to the pump's last word),
`BolusSession` (what is typed and what the pump has answered) and `BolusWords` (everything that is said about it).

The rules that protect the user are the same as before: no bolus without a permission the pump has just given, the
signature, the option "Insulin delivery actions" and the pump's own limit. A bolus of the phone's own page takes two taps, see
below. One of the watch is approved on the phone.

## The dose

- The dose on the button, in the question and in the request is always the same number. It could differ: the request was
  worked out again after the question, and 2.01 u was sent as 2.00.
- A glucose typed in mmol/L counts. It was read as a whole number of mg/dL, or ignored.
- An empty or impossible glucose is never taken for 0. A field that cannot be read stops the bolus and says so.
- A glucose entered on the pump counts for 15 minutes in every time zone. In Asia one from hours ago looked current.
- Correcting for a glucose is a switch with its own number, and can be changed at any time. It was a question in between.
- A dose typed by hand stands next to what the calculator says, also in the question.
- Every reason why a dose cannot be given is written on the page. The button was grey without a word.
- The pump is asked for insulin on board, glucose and settings again whenever the page opens or comes back, every minute
  while it is open, and once more with the tap on Review. After 100 seconds without an answer the dose disappears: it
  could be typed into the pump by hand. What happens while the question stands has a part of its own below.
- When the pump refuses, or does not answer, the way on is back to the form, which works the dose out anew. The refusal
  asks the user to finish the bolus on the pump first, and that is just what makes the old dose wrong.
- How old a glucose from the pump is comes from the pump's own clock, even when that clock is set wrong.
- A glucose that was entered earlier is not written into the pump again. Each bolus made it new, so its 15 minutes never
  ended. One the calculator does not take (above 400 or below 40 mg/dL) no longer looks like a fault of the profile.
- "No insulin is suggested" gives the true reason: below target, covered by insulin on board, or left out by the user.
- The keyboard's Done key only closes the keyboard. It started the bolus.
- What was typed is kept for five minutes when the app is left. It was thrown away, except for the dose.
- A comma works as a decimal sign, in the fields and in links that open the page with numbers. "1,5" became 15.
- 12.5 g of carbs can be typed, and the field says that it counts as 13. In every field for whole numbers a point ends the
  number, so that it can never become ten times as large.

## While the question stands

- The pump is asked every five seconds for insulin on board, glucose, the profile's numbers and what it is giving, and the sum is made again
  with every answer (`BolusSession.stillHolds`). It was looked at once, when the question opened, and the question stands for up to a minute.
- When the sum has changed by 0.05 u or more, the question closes. The page shows the new sum, and under it "Was 1.50 u. The glucose has
  changed." The number on the button never changes, and what is sent is the number that stood there.
- 0.05 u is the line because it is the smallest bolus the pump gives: nobody would give less than that for its own sake. A glucose that moves by
  0.1 mmol/L stays below it for most people.
- Insulin on board goes down all the time. That alone never closes the question, however much it is: the dose on the button is then the
  smaller one of the two.
- Another bolus closes it also where the sum stays the same, as with carbs alone: it may have been for the same meal. It is seen by its number
  as soon as it runs, or by 0.2 u more on board.
- A dose typed by hand is the user's and stands. If other insulin was given, the question says so with the new number on board, "Deliver" fills
  once more, and a finger that was on its way counts for nothing.
- The reason that is given is what moved the dose the most by itself (`whatMoved`). Insulin on board is another number with nearly every answer, so
  "has it changed" would name it also when it was the profile.
- A question that nobody answers goes after a minute, as before, and with it the sheet for the finger. The form says so now: "The question ran out.
  Nothing was sent." It came back without a word, also after a tap on "Deliver" that came too late. The watch says "Too late, not sent".
- For half a second after the question has closed by itself the page takes no touch. A finger on its way to "Deliver" could switch the correction off
  there. In the same way "Deliver" is new again when a question about a bolus of the watch, which lay over it, goes away. Where the sheet for
  the finger was open it is a whole second, for the page and for "Deliver": the sheet needs some tenths of one to go.
  "Approve" for a bolus of the watch, which can lie under the sheet too, is new again in the same way, and so is "Deliver" when the phone was turned.
- The line about an extended bolus and the banners stand above the dose also when they come while the page is open and is longer than its room.
- When the link was gone while the question stood, the pump is asked as soon as it is back. It is also asked in the moment in which a dose goes to the
  phone for approval: it was up to ten seconds old then.
- What the pump gets with a typed dose after other insulin has the insulin on board of now. The glucose stays the one on the card, and stays the
  sensor's: with a newer reading beside it, it went into the pump's log as one from a finger.
- A bolus of the watch that waits for the yes on the phone is looked after by the watch in the same way, also with its page closed, because only the
  watch knows what the dose was made of. It takes the question on the phone back and says "This dose no longer holds". There other insulin ends a
  typed dose too: who approves it on the phone does not see what is on board.

## Two taps, and the page that follows the bolus

- "Review 1.50 units" on the page opens the question, "Deliver 1.50 units" in the question gives the bolus. It took a third tap,
  "Approve". Nothing on the phone asks once more after "Deliver", neither the page nor the notification.
- That holds only for exactly what stood on the card (`PhoneBolus.wasConfirmed`, byte by byte). `BolusManager` asks about every other
  request, whoever says it is from. Numbers from another app fill in the form and need both taps.
- One slip gives nothing. "Deliver" fills for half a second before it takes a tap, and a finger that came down before that does not count when it
  goes up. The time is counted, not animated, so it is as long with the animations of the phone switched off. In its first half
  second the card is not closed by a tap either: a double tap on "Review" opened it and closed it again.
- "Deliver" keeps out of the place where "Review" was tapped. With the keyboard up that is the middle of the screen, and the card moves up or down
  for it. On a phone on its side the two stand beside each other and nothing has to move. Where the window is too low and they do not, "Deliver" becomes the lower button and "Go back" the upper one (`placeOfQuestion`).
  The place is found once. A card that is too high for the window can be scrolled, and then its buttons go where the finger moves them.
- "Cancel the bolus" ignores a tap in the first half second of its page: on a phone on its side it comes up where "Deliver" was, and a double tap there
  cancelled the bolus. "Stop the bolus" works from the first moment, on the page and in the notification.
- "Approve", for a bolus of the watch, fills for half a second like "Deliver", because it can come up over anything, "Deliver" for another bolus too. A second
  request that takes the place of the first is as new. "Reject" works at once.
- "Ask again before a bolus" is gone from Settings. Its amount held for boluses of the watch too, and only that is left, as "Ask about
  watch boluses" with the same stored value. The page of the phone does not read it.
- A bolus that could not be passed on after "Deliver" says "The bolus was not sent". It said "Not approved" or "The watch did not answer".
- After "Deliver" the page changes at once. It does not wait for the service.
- A drop fills while the pump delivers. The pump only says that it delivers, not how far it is, so the level follows the time such a
  bolus usually takes on a t:slim X2 (Tandem's user guide), and the page says "About 2 min left". There is no percentage and no count
  of units, because nobody knows them. A Mobi's pace is not published: there the drop stands half full and no time is given.
- When it is over, the level is no guess any more. The drop is full, green and has a tick, or amber at the share the pump says it
  gave. The large number is what was given, not what was asked for.
- The end can be felt: one short tick when it was delivered, a double one for everything else.
- The screen stays on while the page follows a bolus.

## Stopping, and what is said about it

- Once the pump has taken a bolus it can be stopped, also when the pump does not list it as running yet. After 45 seconds without being listed, and at once
  when a bolus that was listed is not any more, the app says that it is over and looks for the record. A record of only a part of the dose counts as the
  result when the pump has said that nothing is running, or has confirmed a stop.
- Cancel is sent at once, and again every five seconds until the pump answers. It waited five seconds first, and was never
  sent if the page was closed in that time.
- A running bolus stays in reach: a bar above the tabs follows it on every page, and so does the notification.
- The result is what the pump says it gave: "4.10 units delivered" or "Stopped at 1.20 units". A bolus that was stopped
  early was called completed.
- "No insulin was delivered" is only said when it is certain. When the pump has not said what came of a bolus, the app says
  so and sends the user to the pump's own screen. A bolus that was stopped right after the app was started again is not
  called "never started", and neither is one the pump says it has stopped.
- A record with a later number does not prove that another bolus came after this one: this one gets its number with the permission, and the pump can give
  one of its own before the yes. "Look at the pump" came up then while the bolus ran. It now waits until the bolus is listed, or five seconds for its
  record. After that page is closed, and after a refusal, the pump is asked once more what is running, and the bolus is picked up.
- "Look at the pump" is not the end. The pump is asked on for a quarter of an hour, and after every reconnect. If it does give
  the bolus, that is followed again and can be stopped, and once there is a record of it the real result stands there instead.
- A record of the last bolus that is all zeros proves nothing. It was read as "came before this one", so "Cancelled. No insulin
  was delivered." could be said of a bolus that may have gone in.
- The button that stops keeps its place from "Cancel" to "Stop". "Close, let it run" came up exactly where "Cancel" had been, in
  the second the pump took the bolus.
- What came of a bolus is not shown any more when the page is opened more than an hour later. It stood in the way of the next one.
- What has not left the phone yet is over at once when it is cancelled, turned down or left waiting, also while the pump is
  out of reach. The same goes for a bolus from the watch that the watch does not give back after the approval.
- "Cancel" counts until the very moment the bolus is written to the pump. A bolus that had been approved could wait for seconds,
  behind other commands or because the pump had asked for a pause, and it still went out then, with the cancel after it.
- "Delivering since" is the time the pump gives, not the moment the app noticed.
- A refusal by the pump ends the bolus at once, with the reason. The page stayed "In progress" for ever.
- A bolus is followed by its number. Another one that starts later no longer appears under its name, and an old attempt to
  cancel can no longer hit the next bolus.
- A permission of the pump that is not used is given back, so the pump is free again at once: also after a "no", and after a
  question that ran out.
- The pump's answers name no question, and the phone and the watch hear the same ones. They are matched in the order the
  questions were asked, so a late answer no longer counts for the next question, and the watch keeps the permission it asked for.
  Should both use one number, only the latest request counts, and the other device says that it was replaced.
- Carbs and glucose are written into the pump's log together with the bolus they belong to, after the yes. They
  went out before it, so a bolus that was turned down left its carbs in the log, and in everything that is fed from it.

## Service and notification

- The app has one bolus, whether it is looked at on the page, in the bar or in the notification. The service feeds it
  (`PhoneBolus.serve`), so it goes on with the app closed. After a restart of the app the running bolus is picked up again. If it
  was to be stopped, the app goes on trying, as it had said.
- The buttons of the notification still work right after the app was started again. "Approve" said then that insulin delivery was
  switched off in the settings.
- Swiping the app away while a bolus is running no longer restarts the service, which would drop the connection to the pump.
  A restart that is asked for, by a setting, by "Restart the pump link" or from the watch, waits for the end of the bolus. When
  the pump is out of reach it does not wait: a stuck link is what it is for, and the bolus is picked up again after it.
- There is one bolus notification. It asks, follows, stops, and gives the result. It makes a sound only for a question or
  when something did not go as planned. A question goes away by itself when a yes would come too late.
- While a bolus runs, its notification stands open with the Stop button, and Android 16 shows the dose in the status bar.
- While the question stands on the page the notification says nothing, also when the app is left: that closes the question. From
  "Deliver" on it is there to follow the bolus and to stop it. What the open page says does not pop up either.
- A bolus from the watch asks in a notification while the app is out of sight, and in the app while it is open.
- "Approve" while the pump is out of reach says that nothing was sent. It said that the bolus "will be delivered".
- Approving twice, in the app and in the notification, sends the bolus once.
- The question about a bolus from the watch comes before the result of the last one, and goes away when the bolus is
  cancelled on the watch.
- The notification that stands while the service runs shows insulin on board, insulin left and battery, with the age of the
  numbers. "Temp rate" is left out on a t:slim X2, which does not take one from an app.
- The messages that popped up over other apps when the service started, ended or lost the pump are gone.

## Fingerprint before a bolus

- A switch in Settings. Off from the start. The phone's own sheet asks for the finger, the face or the
  screen lock (Android 11 and later; on an older one the switch is not there), with the dose on it: "Deliver 3.60 u".
- It comes right after "Deliver" in the question, once. Until then nothing has been handed over, and closing the sheet delivers nothing.
- The finger counts for the one question it was asked for. When the pump says something that changes it, when it runs out, when the
  phone is turned or the app leaves the screen, the sheet goes away and nothing goes out. A yes that comes in the same moment counts for
  nothing (`OwnerQuestion`, and the check in `BolusScreen`). One minute after "Deliver" the dose is worked out again, finger or not.
- Not for a bolus of the watch. `PhoneBolus.requestBolus` and what lies below know nothing of it.
- The notification cannot ask for a finger. So with the switch on it never asks about a request that is not from the watch, should one come
  that was not confirmed on the page; the app does when it is opened, or the question runs out.
- Switching it off asks for the finger too. Without a screen lock it cannot be switched on. When the lock was taken away later, a bolus is
  not sent, the page says why, and the switch can be switched off without asking: taking the lock away needed the lock.
- `OwnerCheck` is the interface, `LocalOwnerCheck` puts another one in its place in tests and pictures.

## Left as it was

- What a bolus is for is written into the request as before: 8 always, 1 more with carbs, 2 more with a correction (`BolusKind`).
  pumpX2 1.9.3 gave its names for these bits to others, which hold for the pump's history records and not for the request.
  `RequestBytesTest` holds every byte of the requests about insulin, as they were with pumpX2 1.9.0.
- An extended bolus cannot be given.

## An extended bolus that is still to come

- One line above the dose: "1.20 u of an extended bolus is still to come, until 7:40 pm." It is for reading. It is not in the calculation and does not
  change the dose. It goes as soon as the pump says that none runs, or the history has the record of its end, whatever the pump answers after that.
  Where the history knows how much was given, the count goes on from there. The page asks the pump about it (a question, nothing more).
