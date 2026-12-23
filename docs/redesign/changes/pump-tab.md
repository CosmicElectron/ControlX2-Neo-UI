# Pump tab and temp rate: what behaves differently

## Fixed

- ACT-D01: "Stop insulin" could be tapped and confirmed on a t:slim X2, went out to the pump, and the dialog closed as if it
  had worked. A t:slim X2 now gets no such button. A card says where stopping insulin, a temp rate, exercise and sleep are in
  the pump's own menus. The menu names are those of Tandem's user guide for software 7.4.
- ACT-D02: with "Insulin delivery actions" off, a tap could bring the app down. Nothing is offered then, and nothing is sent.
- ACT-D03: nothing said if a change had worked. Each question now stays open until the pump says yes or no, or 10 seconds pass.
- ACT-D04: a change was dropped without a word while the pump was away. The rows do nothing then, and say so.
- ACT-D05: an emptied percent field became 0 %. It is empty now, and nothing can be sent from it.
- ACT-D06: a number too long to hold was read as nothing. It is out of range now.
- ACT-D07: the temp rate form opened on a t:slim X2, from the notification and from other apps. It now says at once that this
  is done on the pump and how. What another app asked for is shown.
- ACT-D08: units per hour were worked out from the rate that ran right now. They are worked out from the profile's rate. If
  that is not known, that way in is not offered.
- ACT-D09: after the app had been in the background, stopping a temp rate and pulling to refresh did nothing.
- ACT-D10: after each change the pump is read once at once and then five times, a second apart, for sleep and temp rates too.
  This goes on when the page is left.
- ACT-D11: the temp rate screen waits for a new answer from the pump before anything can be sent. It shows a temp rate that
  runs, that insulin is stopped, and that Control-IQ is on.
- ACT-D12: "Checking pump load state..." could stay for ever. After 10 seconds it says that the pump gave no answer.
- ACT-D13: a pump that gives nothing right now was shown as delivering. It says "No basal right now" and why.
- ACT-D14: old values looked current. They are grey, told as past, and say when the pump was last heard.
- ACT-D15: the spinner could turn for ever.
- ACT-D16: the banner with the pump's raw model name is gone. While the pump is not known, nothing is promised.
- ACT-D17: a temp rate shows the time left, and start and end as times of day. When the clocks of pump and phone do not fit
  together, no time left is given.
- ACT-D18: exercise and sleep say the real reason when they cannot be turned on: the other one is on, Control-IQ is off, or the
  pump has not said yet.
- ACT-D19, D20: the fields show exactly the number that is used, and turn red when it is wrong. An untouched form shows no error.
- ACT-D21: a decimal comma is read as a point, and the profile's rate comes as a number, not out of a text.
- ACT-D22: no bolus icon on a temp rate. Every row says in words what it does.
- ACT-D23: the question about stopping insulin says what stops and that it does not start again by itself. All questions close
  with the back button or a tap beside them, except while waiting for the pump.
- ACT-D24: the units are emptied together with the other fields.

## Also different

- Opening the tab also asks for the basal status, and for the history status while insulin is stopped. The temp rate screen also
  asks for basal, home screen, Control-IQ and basal limit. All are plain reads.
- Starting insulin asks for the cartridge state as before, past the cache, and only the answer to that very question counts.
- "Insulin is stopped" says since when, if the pump's history is complete up to its newest record.
- When a cartridge change is still open, "Start insulin" leads to the Cartridge page.
- A second request from another app fills the form again while it is already open.
- The active profile's name comes from the pump's first slot. pumpX2's own `getActiveProfile` can name the wrong one.
- Control-IQ being on is a warning on the temp rate screen, not a stop. pumpX2 and the 7.4 guide say it must be off, but Tandem's
  support page says that Control-IQ+ accepts a temp rate and goes on adjusting it.

- For a t:slim X2 the list of what is done on the pump itself stands last, so the sensor and the cartridge are in sight. While
  insulin is stopped it stays on top: then it holds the answer.
- "Control-IQ was on" while the pump is out of reach. The temp rate page says so too, and "Insulin was stopped".

## Settings rows
- The rows for profiles, Control-IQ, limits and quick bolus show what the pump said on this visit. They are asked for on opening, on a pull, after a reconnect and every five minutes, not with every reading.
- Quick bolus reads "On, 1 unit per press".
- With a very large font, the start and end of a temp rate sit one above the other.
- A temp rate question stays closed while the app is away, and is locked if the basal changes under it.

## Second round
- Every question that changes something on the pump is locked once the page was put away while it was open (phone locked, another app in front): its confirm button is off and it says "Out of date, close it and look again". Until then what it holds is only what the app read before, and for some seconds after coming back nothing says that the pump still has it. This holds for every question on every page (stop insulin, temp rate, modes, sensor, cartridge workflows, profiles, limits, quick bolus, sounds, sleep schedule, clearing an alert, the pump's clock), through one rule in `rememberOvertaken`.
- A temp rate that got no answer while the phone was away is not offered again when it comes back: the notice stays and only Close is left. "Try again" is no longer shown on any locked question.
- Start insulin (Mobi) counts the visit from when it asked the pump if it is ready. An answer that comes in while the phone is away does not count as new when it comes back.
- Start insulin (Mobi) is also locked when the app learns from the pump, while the question is open, that a cartridge change or a tubing fill is open. The cannula fill is offered only at its own step, and stopping a sensor only for the sensor the question was about.
- A pump that never answers one of the questions a page asks is asked six times, 2.5 seconds apart, and then only with the refresh of every minute. The moving line stops and the page uses its words for "the pump did not report this". This was already so on the watch.
- The Profiles row on the Pump tab names the active profile within a minute: while the profiles are not complete, the next round of questions goes out as soon as the one before is in.
- A refusal that nobody on the screen waits for (a page was left before the pump said no) opens a box in plain words, no longer "Failed Pump Request" with the name of a library class. If the pump refuses only the carbs or the glucose that were written right before a bolus, the box says that this is not about the bolus. A refusal of the bolus permission after the user went back from the question opens no box. A refused bolus that no page of the phone shows is called a bolus.

## Not fixed

- ACT-D02, the other half: the missing `catch` around sending is in `pumpcomm`, which is not touched here.
- The numbers are still wiped when the app is put away or the question is cancelled. That is on purpose (ACT-M07).
