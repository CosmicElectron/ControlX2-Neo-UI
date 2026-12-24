# Pump settings pages: Control-IQ, safety limits, quick bolus, sounds

All four pages are redrawn on the shared design kit (CxPage, cards, rows, change dialogs). Reads go through `rememberPumpRefresh`, writes through `rememberPumpChange` and `CxChangeDialog`, so every write waits for the pump's answer and shows Blocked, Refused or Silence states. Wording and byte building live in `PumpSettingsLogic.kt` and are unit tested. No shared file was touched. Pictures: `PumpSettingsGallery` (about 48 states, dark and light).

## Defects fixed (id: before, now)
- PST-D06: quick bolus page guessed the state from a switch and a step. Now it reads the pump's own setting, lists every choice, marks the current one, and sends one decision.
- PST-D07: weight unit ignored (kg shown as pounds). Now the page shows and takes the pump's unit. The library can only send pounds, so a pump in kg is read and shown but not changed from here. Unit unknown: Control-IQ changes are refused.
- PST-D08: total daily insulin read as a negative number above 127 and could be sent out of range. Now read as an unsigned byte and sent only within 5 to 200.
- PST-D09: sleep days were decoded with a broken library routine. Now decoded from the real bits ("Every day", "Mon to Fri").
- PST-D10: sleep schedule edit was offered on a pump that rejects it. Now editable on Mobi only; X2 shows it read-only.
- PST-D12: refresh reread unrelated fields. Now each page refreshes only its own fields.
- PST-D18: a refused max-basal answer was silent. Now shows "Not changed, the pump said no".
- PST-D19: endless spinner when the pump never answers. Now a "not reported" text after a wait.
- PST-D20, PST-D21: CGM alert sound shown as raw numbers and a debug dump. Now named choices, "Not known" when unreported, nothing preselected.
- PST-D22: unknown sound ids crashed or showed blanks. Now "Not known" and sent back as they came.
- PST-D23: limits were truncated. Now rounded half up, with the exact allowed range in the message.
- PST-D24: unclear words and units. Now plain sentences with units beside every figure.
- PST-D27: snooze dialog preselected a value the pump had not said. Now nothing is preselected.

## Also different
- A question about something that can change on the pump (a limit, quick bolus, a sound, Control-IQ, a sleep schedule) is locked when the pump reports something else after it opened: the button is off and a notice says why. A question already being sent is left alone.
- A t:slim X2 names the general sound "Fill tubing" and the button row "Keypad". The page says "the button on the pump" for quick bolus.
- The lowest maximum basal rate that can be sent is 0.2 u/h, as both user guides of Tandem say (t:slim X2 chapter 4.10, Mobi 6.3). It was 1 u/h, the limit of pumpX2 before 1.9.5.
- The safety limit hint says "From this app" for the range the app sends, and the max basal text says Control-IQ is not held by the limit.
- A sleep schedule is set with the same time picker as the profile editor, not typed in fields.
- Refusals read "The pump did not accept this. Look at the pump's screen to see why." on every page.
- A general error of the pump without the request's name counts as the refusal of the one change that waits. With two waiting it is nobody's, and a bolus of this phone on its way keeps it for itself.
- (Replaced in round 5: a t:slim X2 is not offered a change at all, see the end of this file. What the app remembered about refusals is gone.)
- A Control-IQ change marks exactly what changed in the request (switch, weight, total daily insulin). Before, only the switch was marked and the pump ignored a new weight or total daily insulin. The dialog lists only what is sent. A change
  that changes nothing cannot be sent.
- A sleep schedule marks what differs from the schedule on the pump, as Tandem's app does in the library's captures (it was always 0 before). Nothing is sent when nothing differs.

- While the pump is out of reach, or insulin delivery actions are off, nothing on the pages looks as if it could be changed: no
  "Change" on the limits, the switch and the rows do not answer, and the last known figures are grey. Only the dialog refused before.
- The two notices are called "The pump is out of reach" and "Insulin delivery actions are off" (grey, with a lock), as on every page.
- The words that say why Control-IQ cannot be changed stay readable. They faded with the switch.

## Is the daily insulin that is set still true?

- Under the two figures of the Control-IQ page stands what is really used: "You use about 51 u a day", "Over 14 days", and the pump's own estimate. It is the average
  of the whole days among the last 14, basal and bolus (`wholeDays` in `shared/forecast/DailyInsulin.kt`). A day with missing records, with a changed clock, with the pump off
  for six hours, or on which the pump was changed does not count. With fewer than five days nothing is said.
- The card is amber when one of the two numbers is more than a quarter larger than the other: "Set to 40 u, you use about 51 u", that Control-IQ starts from the set number after a restart, and to ask the diabetes team. On a t:slim X2 the way is the last line of the page. Then the
  home page has one notice, "Total daily insulin looks off", and the row on the Pump tab a small mark. The notice can be put away, and comes again when one of the numbers has moved by more than a tenth.
  Neither is there while Control-IQ is off, or while the pump is out of reach for more than some seconds.
- The pump's own estimate is `tdiEstimate` of the newest record 227 or 327, if that is not older than three hours.
- It is a check of a setting. It proposes no number, changes none, and nothing of it reaches a dose.

### Another check beside it

A check is a `SettingCheck` (`shared/settings`): its name for good, the set and the real number, the words for both, where the real one is from and of when, whether it is off, and
what to do. Put it into `SettingChecks.more` (`presentation/pump/SettingChecks.kt`), on the main thread, whenever its numbers change, and take it out when they are not known any more or belong to another pump. That is the only place:

- `Landing` hands the list to the page (`moreChecks` of `ControlIQSettingsActions`, empty by default), and the page draws a card for each.
- `rememberChecksThatAreOff` adds it to the one of daily insulin, for the notice (`SettingCheckNotice`) and for the mark (`SettingCheckMark`). Several that are off share one notice.
- `title` is a thing that can "look off": "Control-IQ's weight". `says` and `saysOff` have no full stop at the end, `todo` has one.
- Under its `id` is kept for which numbers the notice was put away.

## Not fixed
- PST-D25 / PST-Q01: library rule about the active profile; in the library, not this area.
- PST-E03: navigation highlight quirk is in Landing.kt (shared, not touched).
- The profile page belongs to another area.

## Weight unit choice
`ChangeControlIQSettingsRequest` has a fixed pounds byte, and every capture of it is in pounds. A pump that keeps kilograms is read and shown in kilograms, but nothing proves what it does with a weight sent in pounds, so the app does not offer the change for it and says so on the page.

What is known by December 2026: the byte before the total daily insulin is the unit of the weight (1 pounds, 2 kilograms; the pump's answers and Tandem's history records name it so), and the library always writes 1. The
original app and TandemKit turn kilograms into pounds and send them as pounds. Neither says that this was tried on a pump that keeps kilograms. If such a pump did not look at the unit, 70 kg would become 154 kg, and
Control-IQ would give more insulin. What is missing is one capture of Tandem's own app changing the weight on a pump in kilograms, or one test on such a pump that reads the weight back.

## Quick bolus: only what was chosen
- The request is made of its fields, which pumpX2 1.9.5 offers (`forChange`): switch, what the button counts in, the step for units, the step for carbs, and a mask of what the pump is to take. It starts from what the pump reported, marks what
  differs and sends the rest back as it was. Before, each choice was one captured request: "1 unit" marked only the step, so a button that was off stayed off, and "2 g" did not mark the change from units to carbs.
- For the settings a capture was made in, the bytes are the same as before (`RequestBytesTest`).

## Not proven on a pump
- The change mask follows the library's captures: 2 quick bolus, 4 general, 8 reminders, 16 alerts, 32 alarms, 128 CGM. Bits 1 and 64 are in no capture. A CGM sound is sent with 128, as Tandem's own app does.
- Which sound the pump changes for the "general" byte is not proven. The row is read from the fill tubing byte, so a t:slim X2 calls it "Fill tubing".
- The pump never reports the CGM alert sound, so the app says it was sent and to check it on the pump.
- Weight 20 to 440 lb and total daily insulin 5 to 200 are the ranges of Control-IQ+ (FDA 510(k) K232382), the widest of any Control-IQ. An older one takes less (55 to 308 lb, 10 to 100 units) and refuses the rest itself. Only what is changed has to be in its range, and both when Control-IQ is turned on, so it can always be turned off.
- The marks of a Control-IQ change for weight (2) and total daily insulin (4) are the library's documented bits, built by its own test (00ab00012306), but no capture of Tandem's app has them. The switch (1) is captured. The marks of the sleep
  schedule are all captured.
- That a t:slim X2 begins with the set daily insulin after a restart is the word of the library, from its records.
- Whether a t:slim X2 takes any setting from a phone: the owner of one says that the beep and the time do not work, the library says that nothing but a bolus is supported, and software 4.1 refused everything else. So none is offered.
- The Silence state is not drawn in the gallery; it is covered by the foundation's PumpChangeTest.

## On a t:slim X2: values, no way to change them (round 5)
- One rule for what a pump takes from a phone: `PhoneChanges` (`shared/pump`), asked by `changeBlocker` on the phone and on the watch. A bolus (permission, request, carb and glucose entries, release, cancel) goes to every pump;
  everything else only to a Mobi; while the model is not known nothing else (new blocker: "The app does not know yet which pump this is"). Whether an X2 takes a dismissed alert is not shown anywhere (the library's one capture is of an
  unknown model), so it is not offered.
- Safety limits, quick bolus, Control-IQ with the sleep schedules, sounds, profiles, sensor and cartridge show their values on a t:slim X2 and have no "Change", no switch, no pencil, no "New profile", no choice list. The last item of
  each page is one quiet line with the place on the pump ("Change these on the pump: Options, My Pump, Control-IQ."; "Change it ..." where there is one value, and "Start and stop a sensor on the pump: Options, My CGM."). The sentences that only explained the changing are gone (the range "From this app", "Segments cannot be removed from this
  app", the old notes about sleep schedules and profiles, the closing note of the sounds page). Places, from Tandem's user guide for the t:slim X2 with Control-IQ: Control-IQ is Options, My Pump, Control-IQ; quick bolus is Options, My Pump,
  Personal Profiles, Pump Settings, Quick Bolus; the clock is Options, Device Settings, Time and Date; the cartridge is Options, Load; the sensor is Options, My CGM. Where a pump's model is not known the pages show the values and no line.
- Sounds on an X2: one list with the keypad and bolus rows next to the others, no "CGM alerts" row, no explanations.
- Settings: "Make the pump beep" is only there for a Mobi (nothing on the pump replaces it). The clock row of an X2 is there only when the clock is known to be five minutes or more off: by how much, and where it is set on the pump. The notice
  about the clock on the home page says the place on the pump and leads nowhere.
- What was kept for a refusal by a t:slim X2 is taken out: `RefusalMemory`, the stored list "refused-changes-*", `ChangeState.Doubtful` ("The pump may not take this"), "Send it anyway", the final refusal without "Try again". A plain
  refusal by a Mobi keeps its words and its "Try again".
- The temp rate: no button in the notification and no switch for it in Settings unless the last pump was a Mobi (before: also while the model was not known); no launcher shortcut (it is published by `PhoneShortcuts` for a Mobi only,
  the manifest no longer has it); a link, an old shortcut or another app that asks for the temp rate form opens nothing on another pump. The form itself closes at once if it is ever shown on an X2.
