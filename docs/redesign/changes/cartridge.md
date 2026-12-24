# Cartridge page and its three workflows: what behaves differently

Ids are the ones in the inventory (CRT-D...). Nothing here was tried on a real pump.

## On a t:slim X2 (or a pump whose model is not known)

- CRT-D1: the page is a read-only guide. It shows the insulin left and the last cartridge, tubing and cannula fills, and
  "Change it on the pump: Options, Load." The steps to do on the pump are behind the row "How to change it", closed at first, and say that the pump's own guide comes first. No button starts a mode, a
  fill, a stop or a start from the phone, because the library marks Stop, Start and Fill cannula as Mobi only. It sent them
  anyway before.
- CRT-M13: the red "Disconnect the tubing from your body first" warning is the first thing under the insulin card, and is
  step 2 of the list.
- The page no longer asks a t:slim X2 how far its loading is (`LoadStatusRequest`). It did when it opened and every minute, for
  nothing, and pumpX2 1.9.5 notes that a t:slim X2 answers with an error and ends the connection.

## On a Mobi

- The menu has three rows with one plain line each. A row that must wait for another says which one. A workflow that was
  started stays marked "In progress" until it is finished or ended.
- Each workflow is a full page: "Step n of m", one large instruction, "The pump reports" (insulin, the mode, the pump's
  button, alerts) and one main button. The leave button is always there and says what it does to the pump.
- CRT-D4: a result only counts when it arrived after the workflow was opened. The old "done" of an earlier run is ignored.
  The second fill no longer opens at "complete".
- CRT-D5: "tubing filled" counts only when this run asked to leave fill mode and the pump answered in the short form of the
  message. The general pumping-state message that shares its code no longer ends the workflow. The handler is in
  `MainActivity` (shared) and is not changed.
- CRT-D6: "Disconnect the tubing from your body first" is on every step before the infusion set goes back on. Tubing fill asks
  "Is the tubing off your body?" with a switch before the enter message is sent. Fill cannula says the set must be on the body.
- CRT-D2, D7, D9: every request goes through the shared change helper. It says "Nothing was sent" (not connected, insulin
  delivery actions off, or not supported by this pump), "The pump did not do it" (the pump's own answer), or "No answer from
  the pump, look at the pump" (silence). The button no longer says "Working..." for ever and nothing crashes.
- CRT-D3: the refresh and the five polls after a stop or a start run again after the app was in the background.
- CRT-D8: when the pump is in change or fill mode and this app does not remember it, leaving asks and sends the exit.
- CRT-D10: after each workflow, "Insulin is still stopped" is said large, with "Start insulin" (the Start dialog is kept).
  Leave buttons say "insulin stays stopped" while it is.
- CRT-D11: "no alerts" is shown only after the pump answered in the last two minutes, about every kind the Alerts page asks for. Before that the button says it is
  checking, or that every alert must be cleared first.
- CRT-D12: Fill cannula asks first with the amount large. It says the app cannot stop it once sent. After it was sent the
  fill button is never offered again in that run.
- CRT-D13: "Change the cartridge now" only shows while the pump says it is in change mode and ready, and is not shown again
  after "the new cartridge is in".
- CRT-D14 (partly): on a Mobi an alert can be cleared from the list with "Clear on pump" (not a malfunction). On any other pump the row says
  "Clear it on the pump." The page is no longer silent about it.
- CRT-D15, D27: the amount is a stepper and a slider in whole tenths, 0.1 to 2.0 u, default 0.3. What is shown is what is
  sent. The text field is gone.
- CRT-D17: a pause by Basal-IQ is not "stopped". The page says Basal-IQ paused it, and to stop it yourself first.
- CRT-D18: leaving during the cartridge check says so and asks first.
- CRT-D19: a press of the pump's button is proven also by the release message, so a press while the screen was off counts.
- CRT-D20: the "finishing" state shows only after this run asked to finish.
- CRT-D21: LoadStatus and the home screen are read again whenever the page moves, so a finished workflow is not demanded again.
- CRT-D22: after Start the page says "Insulin is running".
- CRT-D23: the page no longer jumps to a workflow the pump wants. A banner says so, with a button to go there.
- CRT-D24: the percentage is shown only for the long form of the message. The short form shows "checking".
- CRT-D25: the first-load wait ends on its own; the page shows "--" and "Not read yet" and is usable.
- CRT-D26: steps are named by what to do, not "Important" / "Step n:".

## What came after the first version

- The t:slim X2 guide says how an X2 fills its tubing: tap Start, and Stop after 3 drops. Holding the button is a Mobi. The tubing is
  connected after the new cartridge is on.
- What the pump says wins over what the page remembers. When insulin runs, a change or fill that was begun is over: the page says so and
  starts at the first step. Another pump ends everything that was going on. "Change the cartridge now" needs insulin stopped.
- A finished workflow is forgotten when its page closes, and an unfinished one after two hours, so none opens at the end of an old one.
- Every wait ends: 60 s for "ready", 60 s after the last word about the cartridge check, 20 s for "tubing filled", 90 s for "cannula
  filled". Then the page says that the pump has not confirmed it, and closes it on "I looked at the pump, close this". A later
  word from the pump still counts. The times are chosen, not known from Tandem. A cannula fill is not offered again before that.
- Only messages that came after this run's own request finish it. The last figures of a change that was ended do not.
- "Disconnect the tubing from your body first" is on every step of the cartridge change until it is finished.
- Alerts have the same names, texts and button as on the Alerts page.
- With large text the pump's reports stand under their labels.

- "Insulin delivery actions are off" is grey with a lock, as on every page. It was amber.
- While the pump is out of reach, or insulin delivery actions are off, the buttons that stop, start or fill are off. They were lit
  and refused only after a tap. Leaving a step works as before.

## Deliberate differences from "must not change"

- CRT-D16 and CRT-M1: the amount is sent as tenths x 100 milliunits (0.7 u sends 700, it sent 699). This changes bytes on the
  wire. Whether the pump takes 699 at all was never known (CRT-Q5).
- CRT-M1 and CRT-D18: Cancel while the pump checks the cartridge does not send the exit message again, because that message
  starts the check. The page tells the user to look at the pump instead.
- CRT-M6: alerts are cleared with a "Clear on pump" button, not by swiping.
- CRT-M10: CGMStatusRequest is no longer in the reads of this page (nothing here shows a glucose reading).
  InsulinStatusRequest (insulin left) and ReminderStatusRequest are added. TimeSinceReset is sent when a workflow opens.

## Second round
- The questions about alerts on the Cartridge page follow the pump's software as it is now. They were worked out once per process, so a page opened before the pump said its version left out the newer malfunction question for good and the buttons of the change stayed shut on a Mobi.
- Stop insulin, start insulin, the cannula fill, "Is the tubing off your body?" and ending a mode are locked when the page was put away while they were open. The cannula fill is also locked unless the page is still at the step where it is offered.

## Not fixed

- Tapping the bottom bar while a workflow is open leaves without a question (`Landing.kt`, shared). The workflow stays as it
  was in memory and the menu shows "In progress". System back does ask.
- CRT-D5 at its root (`MainActivity` turns the pumping-state message into an exit message). Only refused here.
- CRT-Q1 (what a t:slim X2 does with the enter and exit messages), Q2 (tubing filled is 0 or 1), Q3, Q4 (LoadStatus of an idle
  pump may demand a workflow), Q5 (699 or 700), Q6, Q7, Q9: unknown. The page says what is known and no more.
