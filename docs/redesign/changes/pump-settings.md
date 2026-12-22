# Pump settings pages: Control-IQ, safety limits, quick bolus, sounds

All four pages are redrawn on the shared design kit (CxPage, cards, rows, change dialogs). Reads go through `rememberPumpRefresh`, writes through `rememberPumpChange` and `CxChangeDialog`, so every write waits for the pump's answer and shows Blocked, Refused or Silence states. Wording and byte building live in `PumpSettingsLogic.kt` and are unit tested. No shared file was touched. Pictures: `PumpSettingsGallery` (about 48 states, dark and light).

## Defects fixed (id: before, now)
- PST-D06: quick bolus page guessed the state from a switch and a step. Now it reads the pump's own setting, lists every choice, marks the current one, and sends one decision.
- PST-D07: weight unit ignored (kg shown as pounds). Now the page shows and takes the pump's unit. The library can only send pounds, so kg is converted and the dialog says so. Unit unknown: Control-IQ changes are refused.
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

## Not fixed
- PST-D25 / PST-Q01: library rule about the active profile; in the library, not this area.
- PST-E03: navigation highlight quirk is in Landing.kt (shared, not touched).
- The profile page belongs to another area.

## Weight unit choice
`ChangeControlIQSettingsRequest` hard-codes the pounds byte. For a pump in kg we convert to whole pounds (rounding changes the stored weight slightly) and say so before sending. Whether the pump then shows pounds is not known.

## Not proven on a pump
- Sound change bitmask meaning (library captures use other bits); General maps to the fill-tubing byte (inferred from old code).
- If the pump ignores the bitmask, untouched CGM alerts would be sent as vibrate.
- Weight 55 to 400 lb and TDI 10 to 255 are sanity limits, not pump limits.
- Sleep write flag kept at 0 (library capture shows 3).
- The Silence state is not drawn in the gallery; it is covered by the foundation's PumpChangeTest.
