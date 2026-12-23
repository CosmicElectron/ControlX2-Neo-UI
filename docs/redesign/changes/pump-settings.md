# Pump settings pages: Control-IQ, safety limits, quick bolus, sounds

All four pages are redrawn on the shared design kit (CxPage, cards, rows, change dialogs). Reads go through `rememberPumpRefresh`, writes through `rememberPumpChange` and `CxChangeDialog`, so every write waits for the pump's answer and shows Blocked, Refused or Silence states. Wording and byte building live in `PumpSettingsLogic.kt` and are unit tested. No shared file was touched. Pictures: `PumpSettingsGallery` (about 48 states, dark and light).

## Defects fixed (id: before, now)
- PST-D06: quick bolus page guessed the state from a switch and a step. Now it reads the pump's own setting, lists every choice, marks the current one, and sends one decision.
- PST-D07: weight unit ignored (kg shown as pounds). Now the page shows and takes the pump's unit. The library can only send pounds, so a pump in kg is read and shown but not changed from here. Unit unknown: Control-IQ changes are refused.
- PST-D08: total daily insulin read as a negative number above 127 and could be sent out of range. Now read as an unsigned byte and sent only within 10 to 255.
- PST-D09: sleep days were decoded with a broken library routine. Now decoded from the real bits ("Every day", "Mon to Fri").
- PST-D10: sleep schedule edit was offered on a pump that rejects it. Now editable on Mobi only; X2 shows it read-only with a note.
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

- While the pump is out of reach, or insulin delivery actions are off, nothing on the pages looks as if it could be changed: no
  "Change" on the limits, the switch and the rows do not answer, and the last known figures are grey. Only the dialog refused before.
- The two notices are called "The pump is out of reach" and "Insulin delivery actions are off" (grey, with a lock), as on every page.
- The words that say why Control-IQ cannot be changed stay readable. They faded with the switch.

## Not fixed
- PST-D25 / PST-Q01: library rule about the active profile; in the library, not this area.
- PST-E03: navigation highlight quirk is in Landing.kt (shared, not touched).
- The profile page belongs to another area.

## Weight unit choice
`ChangeControlIQSettingsRequest` has a fixed pounds byte, and every capture of it is in pounds. A pump that keeps kilograms is read and shown in kilograms, but nothing proves what it does with a weight sent in pounds, so the app does not offer the change for it and says so on the page.

## Not proven on a pump
- The change mask follows the library's captures: 2 quick bolus, 4 general, 8 reminders, 16 alerts, 32 alarms, 128 CGM. Bits 1 and 64 are in no capture. A CGM sound is sent with 128, as Tandem's own app does.
- Which sound the pump changes for the "general" byte is not proven. The row is read from the fill tubing byte, so a t:slim X2 calls it "Fill tubing".
- The pump never reports the CGM alert sound, so the app says it was sent and to check it on the pump.
- Weight 55 to 400 lb and TDI 10 to 255 are sanity limits, not pump limits.
- Sleep write flag kept at 0 (library capture shows 3).
- The Silence state is not drawn in the gallery; it is covered by the foundation's PumpChangeTest.
