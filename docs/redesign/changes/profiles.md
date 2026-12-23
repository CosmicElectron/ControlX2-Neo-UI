# Insulin profiles: what behaves differently

Reading
- The requests are the same as before (`IDPManager.nextMessages()`: list, settings, segments), on opening and on pull. They
  now also go out on every later opening, on coming back to the front, after a reconnect, after a change, when another
  profile became active, and after five minutes on an open page. A second opening sent nothing before.
- PST-D13: outstanding requests were sent again every 250 ms. Each goes out once, and again only after 4 seconds of silence.
- PST-D14: profiles went stale until pulled down. See above.
- PST-D12: after the app had been in the background nothing on the page worked. It does now.
- PST-D19: the wheel turned forever. After 20 seconds without news the page says that the pump did not answer. A pump that
  is not connected, or a link that is turned off, is named at once. Old values stay on the page and are marked as old.
- PST-D25: the active profile is the one in the pump's first slot (pumpX2's own captures show it). IDPManager took that
  profile's id for a slot number, so it could name the wrong one, or crash the app when there was no such slot. Put right in
  `idpManagerAfter`, so the profile sent to a Nightscout server is now the active one as well. Upload code is untouched.
- An answer that arrives after a reading was started over no longer crashes the app.

Showing
- PST-D05, PST-D24: carb ratio, correction factor and target are shown in grams and in the user's glucose unit, no longer as raw
  pump numbers. No profile ids or slots. New: the day as a drawing, basal per day, what holds now, insulin duration, carbs on or off.

Changing
- PST-D01: "Update segment" sent a new segment. It sends a change of that segment now, with its index. The request names only the
  fields that differ, as Tandem's own app does in pumpX2's captures (`modifySegmentMessage` in pumpX2 names all five).
- PST-D02: a carb ratio of 10 g is sent as 10000. It was sent as 10.
- PST-D03: a new segment takes the target and the correction factor in the user's unit. mmol/L was sent as if it were mg/dL.
- PST-D04: a value that was not changed goes back exactly as it came, not converted there and back.
- PST-D15: ranges are checked before anything is sent, and said in the user's unit: basal 0.1 to 15 u/h, carb ratio 1 to 300 g,
  correction 1 to 600 mg/dL, target 70 to 250 mg/dL, insulin duration 2 to 8 hours. 70 u/h went out as 4.464 u/h.
- PST-D16: no more silent defaults. An empty or unreadable field stops the change and says so. The name is limited to the 16
  plain characters the pump has room for. A new profile's insulin duration starts at 5 hours, visibly in the field.
- PST-D17: the first segment stays at midnight. A start time that is taken is refused. A segment can only move between its
  neighbours, because only that is known to work on a pump. The clock follows the phone's 12 or 24 hour setting.
- PST-D18: before sending, a question shows old and new side by side, what the change does to the insulin, and a warning when a value
  more than doubles or halves. It stays open until the pump has answered, and says a refusal or silence in words. "Segment
  changed" appears only once the profile was read back with the change in it. A yes without the change gets a red notice.
- PST-D23: numbers are rounded nowhere (8.03 u/h went out as 8.029).
- PST-D10: on a t:slim X2, creating, deleting and activating a profile are not offered. The page says where on the pump it is done.
- PST-D11, PST-E07: with "Insulin delivery actions" off, nothing can be started, and the page says so first. Segment changes went
  out regardless before; create, delete and activate could crash the app.
- A profile that is active cannot be deleted (Mobi). The pump does not allow it either.
- Nothing can be changed while the profiles are being read, or when the segment changed on the pump in the meantime.
- A new segment starts as a copy of what holds at that time, the way the pump does it. All fields were empty before.

Also different
- A question about a profile or a segment is locked when the profile, its slot or its segments change on the pump after it opened. A notice says why.
- A segment the pump shows late no longer leaves the red banner on.
- The time picker of the profile editor is also used for sleep schedules.
- A carb ratio and a correction factor read "1 u for 12 g" and "1 u for 3.0 mmol/L", as on the bolus page. They were "1 u : 12 g".
- What stands in the way is called as on every page: "The pump is out of reach", "Insulin delivery actions are off".
- With large text the unit of every field of a segment is in its label. The carb ratio kept its own at the side.

Not fixed here
- PST-Q02: whether a t:slim X2 takes a segment change from a phone at all is not known. The form says so, and the pump's answer shows.
- A basal rate of 0 can be kept but not entered: the app never sent a zero, and this rule was kept. The pump itself allows it.
- The pump's own basal limit is not checked in the app. The pump refuses a rate above it.
- Segments still cannot be removed. The app never offered it.
- "Now" follows the phone's clock, not the pump's.
- The watch's profile page still uses IDPManager's own rule for the active profile.
- PST-D06 to D09, D20 to D22, D26, D27 belong to the other pump settings pages.

Second round
- The clock for a start time (segments and the sleep schedule) always uses the upright layout. The side-by-side layout did not
  fit the dialog and put the face over the minutes. On a screen lower than 500 dp (a phone on its side, a split screen) there is
  no room for the face and the buttons, so the hour and the minute are typed.
- A change on its way to the pump is not called "Reading the profile". After a refusal "Try again" stays in its place and waits
  until the profiles have been read again.
- A carb ratio and a correction factor read "1 u for 12 g" and "1 u for 3.0 mmol/L", as on the bolus page. They were "1 u : 12 g".
- What stands in the way is called as on every page: "The pump is out of reach", "Insulin delivery actions are off".
- With large text the unit of every field of a segment is in its label. The carb ratio kept its own at the side.
