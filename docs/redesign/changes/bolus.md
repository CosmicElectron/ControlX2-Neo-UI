# Bolus: what behaves differently

The bolus was not only redrawn. Its logic was rewritten in `shared/.../shared/bolus/`, where it can be tested without a
phone or a pump: `BolusPlanner` (what would be given), `BolusFlow` (one bolus from the tap to the pump's last word),
`BolusSession` (what is typed and what the pump has answered) and `BolusWords` (everything that is said about it).

The rules that protect the user are the same as before: no bolus without a permission the pump has just given, the
signature, the option "Insulin delivery actions", the pump's own limit, and the second question for a bolus above the
threshold from Settings.

## The dose

- The dose on the button, in both questions and in the request is always the same number. It could differ: the request was
  worked out again after the question, and 2.01 u was sent as 2.00.
- A glucose typed in mmol/L counts. It was read as a whole number of mg/dL, or ignored.
- An empty or impossible glucose is never taken for 0. A field that cannot be read stops the bolus and says so.
- A glucose entered on the pump counts for 15 minutes in every time zone. In Asia one from hours ago looked current.
- Correcting for a glucose is a switch with its own number, and can be changed at any time. It was a question in between.
- A dose typed by hand stands next to what the calculator says, also in the question.
- Every reason why a dose cannot be given is written on the page. The button was grey without a word.
- The pump is asked for insulin on board, glucose and settings again whenever the page opens or comes back, and every
  minute while it is open. Nothing is worked out from older numbers.
- The keyboard's Done key only closes the keyboard. It started the bolus.
- What was typed is kept for five minutes when the app is left. It was thrown away, except for the dose.
- A comma works as a decimal sign, in the fields and in links that open the page with numbers. "1,5" became 15.
- 12.5 g of carbs can be typed, and the field says that it counts as 13. In every field for whole numbers a point ends the
  number, so that it can never become ten times as large.

## Stopping, and what is said about it

- Cancel is sent at once, and again every five seconds until the pump answers. It waited five seconds first, and was never
  sent if the page was closed in that time.
- A running bolus stays in reach: a bar above the tabs follows it on every page, and so does the notification.
- The result is what the pump says it gave: "4.10 units delivered" or "Stopped at 1.20 units". A bolus that was stopped
  early was called completed.
- "No insulin was delivered" is only said when it is certain. When the pump has not said what came of a bolus, the app says
  so and sends the user to the pump's own screen.
- A refusal by the pump ends the bolus at once, with the reason. The page stayed "In progress" for ever.
- A bolus is followed by its number. Another one that starts later no longer appears under its name, and an old attempt to
  cancel can no longer hit the next bolus.
- A permission of the pump that is not used is given back, so the pump is free again at once.

## Service and notification

- The app has one bolus, whether it is looked at on the page, in the bar or in the notification. The service feeds it
  (`PhoneBolus.serve`), so it goes on with the app closed. After a restart of the app the running bolus is picked up again.
- Swiping the app away while a bolus is running no longer restarts the service, which would drop the connection to the pump.
- There is one bolus notification. It asks, follows, stops, and gives the result. It makes a sound only for a question or
  when something did not go as planned. A question goes away by itself when a yes would come too late.
- "Approve" while the pump is out of reach says that nothing was sent. It said that the bolus "will be delivered".
- Approving twice, in the app and in the notification, sends the bolus once.
- The notification that stands while the service runs shows insulin on board, insulin left and battery, with the age of the
  numbers. "Temp rate" is left out on a t:slim X2, which does not take one from an app.
- The messages that popped up over other apps when the service started, ended or lost the pump are gone.

## Left as it was

- Carbs and glucose are written into the pump's log when the first question is answered, before the second one. A bolus
  that is then rejected leaves them there. Changing the order could not be tried on a pump.
- An extended bolus cannot be given.
