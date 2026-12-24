# Watch: the bolus: what behaves differently

The watch now uses the same bolus as the phone (`shared/.../shared/bolus/`): the same dose, the same way from the tap to the
pump's last word, the same words. `presentation/pump/WatchBolus.kt` is its way over the phone, `presentation/ui/bolus/` the
pages. The watch works out nothing itself.

What protects the user is as before: the pump's permission first, then the question on the watch, then the phone, which asks,
signs and sends back; the watch compares, and only then the phone gives it to the pump.

## Dangerous before, fixed

- WBL-D01, WCR-D03: the glucose wheel said mmol/L and counted mg/dL, so 12.0 was entered as 6.7. The wheel now runs in the
  user's own unit, 1.1 to 33.3 mmol/L in tenths or 20 to 600 mg/dL. Wheel, button and stored number are one text.
- WBL-D02, WCR-D03b: 401 to 440 mg/dL were stored as 0. A number outside the range cannot be set, and the button says the range.
- WBL-D03: Cancel waited five seconds before it did anything, and an approval in that time still delivered. Before the approval
  it is over at once: the watch gives nothing back to the phone any more, tells it to forget the request, and sends the pump a
  cancel as well. A running bolus is told to stop at once, and again every five seconds until the pump answers.
- WBL-D04, D05: swiping hid a bolus and with it the way to stop it, and a cancel died with the page. The bolus belongs to the
  app and not to a page. The home page shows it in the place of the Bolus button, and every way in leads to it.
- WBL-D06: answers left over from another bolus made a new one look delivered. A bolus is followed by its number.
- WBL-D08: looking at the dose wheel put a declined correction back in. It opens on the dose the form shows.
- WBL-D09: a finger-stick from hours ago counted as current in Asia. The rule and its fix are the phone's (`BolusPlanner`).
- WBL-D10, D11: "No insulin was delivered" is only said when it is certain. When the pump does not say what came of a bolus, the
  watch says "Look at the pump".

## Wrong or confusing before, fixed

- WBL-D07: every visit starts with an empty form. Only a look at the watch face or another app keeps what was entered, for five
  minutes, and the pump is asked again.
- WBL-D12: every wait ends. No phone after 15 seconds: "The phone did not answer". No approval in the phone's time (60 seconds,
  or the time for "goes ahead by itself" and 30 more): "Not approved in time". No permission after 10 seconds: back to the form.
- WBL-D13: the unit is known from the start (done with the home page). When nobody has said it, the glucose wheel asks.
- WBL-D14: a dose that cannot be given leaves the button grey, with the reason in the place of "Calculated" and in full below.
- WBL-D15: looking at the dose wheel does not make the dose the user's own ("Keep 5.65 u"). "Use calculated", "Use sensor" and
  "Clear" lead back. A glucose that nobody chose cannot be set by a tap: "Turn to choose".
- WBL-D16, D17: each digit has a wheel of its own, so none moves another. Every hundredth of a unit up to just below the pump's
  limit can be set, also with a limit of 7.5.
- WBL-D18: the pump is asked again every minute, with every new reading, and with the tap on Deliver. The sensor's age stands next
  to the number.
- WBL-D19: glucose and carbs are written to the pump together with the approved bolus. They went out before the phone had approved it,
  so a bolus that was turned down left its carbs in the pump's log.
- WBL-D20: a finished bolus says what the pump gave, and its button is "Done". Polling goes on until the end.
- WBL-D21, WCR-D15: complication and icon open the running bolus, and never throw one away.
- WBL-D22: a bolus rejected on the phone only ends the watch's own, and only while one waits.
- WBL-D23: the approval is compared with the request itself, and no longer with a field a new entry can overwrite. It used to
  crash. Carbs, glucose and insulin on board in it must be the same as well, not only the amount.
- WBL-D24: "Approve it on your phone, 52 s left" and "Goes ahead by itself in 12 s", counted from when the phone has the request.
- WBL-D25: the same refusal twice in a row no longer hangs. After a refusal the way on is the form, with new numbers: what the pump
  asks for then, such as finishing a bolus of its own, changes the dose.
- WBL-D32: carbs that the pump's profile does not count stop the bolus and say so.
- WBL-D33, D34, D39: the correction is a switch with its number, not a question in between. No notices are left over.
- WBL-D35: no raw names of the pump, no "null".
- WBL-D36, D37: 2.01 u is sent as 2010 and not 2009. A correction the user has left out is not sent as one. (`BolusRequests`)
- WBL-D38: after the end the home page is the only page, and a swipe back leaves the app.

## Other deliberate changes

- An approval gets through on any page and with the app closed. It used to need the bolus page open, or ended in "blocked".
- The watch vibrates once briefly when the phone has approved, and three times long when the bolus did not end as planned. New
  permission: VIBRATE.
- A bolus given from the phone shows up on the watch and can be stopped there. After a start or a reconnect the watch looks for a
  running one.
- The permission of the pump is given back when the question is left without a yes.
- The button of the question does not work for 0.7 seconds, because the form's button lies in the same place.
- The screen stays on while the question or a bolus under way is shown.
- While the pump delivers, the ring around the edge fills and the page says "About 2 min left". As on the phone this is the time such a
  bolus usually takes on a t:slim X2, because the pump does not say how far it is. For a Mobi the light runs on as before.
- When the bolus is over, the ring closes from where it was, turns green, and the tick comes up, in half a second and with a short tick
  on the wrist. After a stop it stands, amber, at the share the pump says it gave. A result that is only read later does not move.
- While the question stands on the watch or on the phone, the dose is worked out again every five seconds and when it goes to the phone, by the rules of the phone (see
  `bolus.md`). If it has changed, the form is back and says "New, was 1.50 u".
- Leaving the correction for a low glucose out is a warning, in the form and in the question.
- The last bolus is asked for in the form for pumps that take remote boluses (LastBolusStatusV2), as the phone does. The watch does
  not know the pump's version, and the library then took it for an old one.
- One more read when the form opens and with every refresh: the sensor's reading, for its age.
- The maximum bolus is no longer asked for separately. It is part of the answer the dose is worked out from.
- The pages "blocked", "not enabled" and "rejected" are gone. Each reason still has its own words, in the bolus itself.
- A watch that holds the pump link itself says that no bolus can be given from it. It used to send one that nobody could approve.
- A result that went as planned leaves the home page after ten seconds, or is dropped after two minutes. Any other stays until read,
  with its age.
- Shared, so on the phone as well: a dose that comes to nothing is no longer always blamed on a glucose below target. It is also
  said when insulin on board covers a high one.

## Not fixed

- WBL-D26 to D31, D40: temp basal, another area.
- WBL-M13: the empty lines after the largest number are gone, so a hard turn can end on it. The number stands on the wheel, the
  button, the form, the question and the phone before anything is given.
- The phone's "no" does not say why. Too late, pump out of reach and a tap on Reject all read "Not approved" on the watch.
