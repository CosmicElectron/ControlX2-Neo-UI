# What goes to xDrip+ and to Nightscout: what behaves differently

Preference keys are unchanged. What is uploaded to Nightscout has the same fields and values as before. What xDrip+ does with a
message is taken from its public source (`NSClientReceiver`, `Treatments`, `BgReading`, `ExternalStatusService`).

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
  on. A repeated treatment or reading does not double on the site, which replaces what it already has.
- A wrong API secret is told also when there was nothing to send. Nightscout says so only in the text of its answer.
- "Last sent" is only about something that was sent. A check with nothing new says so.
- Failures are in words that say what to do. The error itself is in the debug log.
- Another pump with lower record numbers is started anew, with the look-back from the settings. Before, nothing of it was sent.
- One single new record is sent at once instead of waiting for the next. Nothing recent on the first upload means nothing is
  sent, not everything.
- More than 1000 records go in several requests, so that a long backlog is not refused as too large.
- Readings below and above the sensor's scale are sent as 39 and 401, which a site shows as LOW and HIGH. The pump writes down 0
  for them, and that was left out: a severe low was a gap.
- The pump's profile is sent when it has changed, and otherwise once a day. The app reads it more often than before, and a site adds
  an entry for every profile it gets.
- Records that are still on their way from the pump are not passed over. The history is read newest first, and an upload in the
  middle of that moved past the older ones for good. Now everything that is here is sent, and the next run begins again before the
  first gap that is still being filled.

## Reading the pump's history

- A gap in the middle is filled. When a connection was lost while the history was being read, and more than half of the last 5000
  records were there, only newer ones were asked for from then on. The gap stayed, in the chart, the estimates and the uploads.
- What is missing is looked up before every request, so nothing is read twice, and new records come before old ones also while a
  long history is being read.
- A record the pump does not give is asked for twice per connection. After that it holds nothing up.
