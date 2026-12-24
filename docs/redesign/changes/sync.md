# What goes to xDrip+ and to Nightscout: what behaves differently

Preference keys are unchanged. What is uploaded to Nightscout has the same fields as before, and one more for
readings that were sent again. Different are the time when the pump's
clock is off, and what is sent about boluses and carbs (see below). What xDrip+ does with a
message is taken from its public source (`NSClientReceiver`, `Treatments`, `BgReading`, `ExternalStatusService`).

With pumpX2 1.9.5 a few values in Nightscout changed because the library reads them rightly now. The pump's battery is the
percentage the pump recorded (75 was sent as 64). The notes name the parts of a bolus as Tandem does (`NOW`, `LATER`, `OVERRIDE`,
`CORRECTION`, `CARB`; they were `FOOD1`, `CORRECTION`, `EXTENDED`, `FOOD2`, and were wrong), and some alarms and alerts by their real name
(`CARTRIDGE_ALARM_MOTOR_STALL` was `CARTRIDGE_ALARM11`). Their numbers, which stand beside the names, are the same.

## xDrip+

- A bolus goes out once, when it has ended, with the insulin that was given and the time it ended. Before, each state of a
  bolus was an entry of its own with the full amount asked for, so one bolus could count twice and a stopped one in full.
- Nothing goes out for a bolus that was only asked for or is running: xDrip+ cannot change or remove an entry later. The two
  parts of an extended bolus are two entries, each when that part has ended.
- Boluses given on the pump, or while the phone was out of reach, arrive too: the service asks for the last bolus every 5
  minutes, and the pump's history (if it is read) brings those before it, up to 2 days back.
- What was sent is written down (`xdrip_sent`), so a restart sends nothing again. Boluses from before the switch was turned on,
  or from before another pump was paired, are not sent. After this update nothing older is sent again either. Wrong entries xDrip+
  already has stay there until they are deleted in xDrip+.
- Times come from the pump's clock as measured against the phone's. Boluses and readings wait until the pump has said what its
  clock shows.
- A glucose reading keeps its own time and is sent once. "No reading" is no longer sent as 0. Below and above the sensor's
  scale is sent as 39 and 400, which xDrip+ shows as LOW and HIGH.
- The trend arrow was far too steep: the pump's rate is in tenths of a mg/dL per minute and was read as whole ones.
- "At least this long between messages" is gone for readings and boluses, and a stored wait is ignored for them: a message
  inside the wait was lost, not delayed. It stays for pump status and the status line.
- The status line starts with the time of its oldest number and gives glucose in the chosen unit, with the unit and the time of
  the reading. Pump values not heard for 15 minutes are left out of it and of the pump status.
- No longer sent, because xDrip+ skips it or takes it as a second copy: "Temp Basal" treatments and `NEW_FOOD`. xDrip+ reads the
  basal rate from the status line.
- The page names the switches in xDrip+ by their names there, says that readings only arrive when xDrip+ is a Sync Follower,
  that carbs are not sent, and warns against entering a bolus by hand as well. "Boluses and carbs" is now "Boluses".

## Nightscout

- A kind of data that was refused is a failure on the page, and is sent again next time from where it stopped. The other kinds go
  on. What is repeated carries exactly the time it had the first time, because that is how a site knows it: it then replaces what
  it already has, and another time would make a second bolus of it.
- A wrong API secret is told also when there was nothing to send. Nightscout says so only in the text of its answer.
- "Last sent" is only about something that was sent. A check with nothing new says so.
- Failures are in words that say what to do. The error itself is in the debug log.
- Every pump has its own list of what was sent. Another pump starts with the look-back from the settings, whether its record
  numbers are lower or higher, and a pump that comes back goes on where it was. Before, there was one position for all.
- One single new record is sent at once instead of waiting for the next. Nothing recent on the first upload means nothing is
  sent, not everything.
- More than 1000 records go in several requests, so that a long backlog is not refused as too large.
- Readings below and above the sensor's scale are sent as 39 and 401, which a site shows as LOW and HIGH. The pump writes down 0
  for them, and that was left out: a severe low was a gap.
- The pump's profile is sent when it has changed, and otherwise once a day. The app reads it more often than before, and a site adds
  an entry for every profile it gets.
- Records that are still on their way from the pump are not passed over. The history is read newest first, and an upload in the
  middle of that moved past the older ones for good. The app now writes down which records were sent (`nightscout_sent`) and not
  only how far it was. Each record goes out once, whenever it arrives: after a gap, days later, or after the database was emptied.
- The positions of the version before are taken over once, at the first upload after the update. Nothing from before is sent again.
- Every record goes out with the moment it really happened. The pump's clock was taken for the time of the phone's zone, so after a
  flight, or with a clock that was off, everything stood hours wrong on the site. The app writes down how far the clock was off and
  since when (`pumpdata_clock`), so what was written before the clock was set keeps its time.
- A clock that is right by the minute counts as right, so those times are the same as before.
- Records around a change of the clock wait until the pump has said its time again, at most five minutes while it is connected.
  So do the newest records of a long gap: the one that tells of a change of the clock may still be on its way behind them.
  Nothing that would lie in the future is sent, and nothing before the pump has said its time for the first time, which it does at
  every connection.

## Nightscout: one bolus, one entry

How a site adds up is taken from its public source (`treatment-fallback-key.js`, `treatments.js`, `profilefunctions.js`, `ddata.js`).

- A normal bolus is one entry, when it has ended, with what was given and the time it ended. Its start was a second entry of 0 units.
  A bolus that was stopped has what it gave, and one that gave nothing has no entry.
- An extended bolus is one "Combo Bolus" at the time it began. It was sent at its start and again at its end, each time with insulin.
  `insulin` is the part given at once, `relative` (units an hour) for `duration` minutes is what was given later. A site adds up
  just these. `enteredinsulin` is the whole and is only shown. All are what was given and not what was asked for.
- It is sent while it runs and again when more was given, always with the same time and the same `insulin`, because that is how a site
  knows that it is the same entry. So the first time is when the part at once is complete.
- When its start is not on the phone and may still come from the pump, it waits. Else it is sent at its end, and when it began is
  worked out from what it gave.
- Carbs are sent once the bolus they belong to has given insulin, and never when it did not come: typed on the pump and given up, or
  a bolus from the pump or the app that ended with 0 units. The pump writes them down before the bolus, and a site is never told to
  forget an entry. A bolus that was stopped after some insulin keeps its carbs (`shared/history/Carbs.kt`).
- What a sensor sends again after a gap or a restart of the pump (`shared/cgm/SentAgain.kt`) goes out with `date` as the reading's own
  time and with `"backfill": true`. Live readings are as before: the time the pump wrote them, and no such field. A receiver that
  looks for the present reading can pass over those with the mark.
  - A reading that went out live does not go out once more. While older records may still come from the pump, a reading that was sent
    again waits, because the live one may be among them. The two times are some seconds apart, and a site would keep both.
  - The look-back goes by when the reading was taken.
  - One whose own time cannot be used (none, or days off) is not sent. Nobody knows when it was, and with the time of writing a site would take it for the reading of now.
  - What went out at a wrong time before stays: a site knows an entry by its time and type (`lib/server/entries.js`), so a right one
    would stand beside it and not take its place. It can be deleted on the site.
- The notes about stopping and starting insulin said "IOB" for the insulin left in the cartridge, and a thousandth of it.
- What was sent wrongly before stays on the site. Records that got back their right kind (see below) are not sent again: what was
  sent is remembered by the numbers of the records, whatever kind they are.

## The history on the phone

- Records of the wrong kind: with pumpX2 1.9.0 a bolus from the phone was also stored as "charger plugged in" and "pulled out", and other
  records as carbs, a basal change or a new cartridge. The update to version 5 of the database reads the kind of each row from the pump's
  own bytes, in one statement: it happens as a whole or not at all, and takes well under a second for 100,000 rows on a PC.
- A history that can never be opened (damaged, from a newer version of the app, tables that are not understood) no longer ends the app.
  The file goes to `no_backup/unusable-history` under another name, a new one is begun, and Home says so until it is read. Room would have
  deleted a damaged file and thrown at every start for the others.
- An error that can pass (a full disk, a busy file, an error while reading) leaves the file alone. Pages show what they show for
  an empty history and ask again after 30 seconds, and reading from the pump goes on with the next status.
- When the damage is met while pages are open, they ask the new file every 30 seconds until the app starts again: Room watches the
  tables only of the file it opened first.

## Reading the pump's history

- A gap in the middle is filled. When a connection was lost while the history was being read, and more than half of the last 5000
  records were there, only newer ones were asked for from then on. The gap stayed, in the chart, the estimates and the uploads.
- What is missing is looked up before every request, so nothing is read twice, and new records come before old ones also while a
  long history is being read.
- A record the pump does not give is asked for twice per connection. After that it holds nothing up.
- A pump that is silent for a moment is not taken for one that does not have the records. After a request without any answer the
  app asks for one record it knows, and when that does not come either it stops and goes on with the next status.
  The same when it breaks off in the middle of an answer.
- After "Empty the database" the newest records come back at once. They were thrown away as already seen until the next connection.
