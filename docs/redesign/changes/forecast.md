# How long insulin and battery last: what is new

A new feature, so there are no defect ids.

- The insulin tile and the battery tile say how long they last: "About 3 days", "Until about 6 pm tomorrow", "Probably until
  tomorrow evening", "About 14 h, until 6 am". Amber when it is less than a day or possibly not through the night, red when it ends before 7 am tomorrow.
- "Change the cartridge" and "Charging" stay where they were. They matter more than an estimate.
- A tap on either tile opens "How long it lasts": the answer, what is most likely, the way down drawn, and what it is worked
  out from. For insulin also "With basal alone", the simple estimate.
- The notes in all six tiles may take two lines. They were cut off at a large font.
- Nothing new is sent to the pump. The history database is only read, its layout is unchanged.

## How it is worked out

- **Insulin.** From now on hour by hour, less the basal and the boluses that are usual at that hour of the day. Learned from
  the last 14 days at most; a day counts half after 7 days. A bolus taken a short while ago is not expected again.
- **Likely range.** From 5 days on: the past days are lived again in 200 random orders. In a test with 400 made-up people the
  real end lay inside in 83 %.
- **Weekends** count apart only with two whole weekends known and a difference that chance does not explain.
- **Basal alone.** The same way without boluses. Without history, the rates of the active profile hour by hour, which the home page reads for it. Not
  the rate of this moment: Control-IQ may hold it at 0 for hours of the first night, and the estimate then said weeks, or nothing. While the
  profile has not been read, or when it says something else than the pump does, it is the profile's rate of this moment for all hours. Around the
  minute in which one segment follows the other the pump's word may be about either of them. A rate of 0 at night is a rate.
- **Battery.** The real fall per day while not charging, down to 5 %. There a t:slim X2 warns for the last time and switches
  off 30 minutes later (Tandem's support pages).
- Hours with missing records do not count at all. Under about a day of known hours there is no smart estimate, and the page
  says how many hours are known.
- No estimate either while insulin is stopped, while charging, or when the level is older than 12 hours. A level the pump
  knows only as "180+" gives "or more" and "or later". Out of reach, it is counted from when the pump was last heard.

- With "Read the pump's history" switched off the tiles say "Needs the history", and the page where to switch it on.
- When the pump's clock is off, habits and the hours ahead are both counted on the pump's clock.
- The notification says the same in a few letters (`insulinGlance`, `batteryGlance` in `ForecastWords`): never rounded up, and nothing at all where the tile only has basal alone. Its habits may be three hours old; the boluses of the last hours are read anew.

## What pumpX2 says differently

- `DailyBasalHistoryLog.getDailyTotalBasal()` is the total since midnight. Its comment says "since the previous message"; the
  real records in pumpX2's own tests show otherwise.
- `getBatteryChargeRaw()` is used, and only for the speed of the fall: it is not always the figure on the pump's screen.
  (`getBatteryChargePercent()` was wrong until pumpX2 1.9.5 and is now the same number.)

## Not done, or not certain

- Habits change slowly. After two days of double boluses, in an illness, the estimate is shorter but still too long (81 hours
  against 58 in a test).
- An extended bolus is counted at the moment it ends, not spread over its time.
- Whether the battery figure in the history falls exactly as fast as the one on the pump's screen is not known. The range is
  therefore never narrower than 10 % each way.
- Whether a Mobi also gives its last warning at 5 % is not known. The page says only that it counts down to 5 %.
- Pumps with old software do not tell the phone that they are charging. The battery estimate then stays while charging.
