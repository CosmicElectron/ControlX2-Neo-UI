# Alerts for the night

Somebody sleeps through the pump's own alarm: the battery runs flat or insulin stops, and nobody notices for hours. The phone lies beside the bed, reads from the pump, and wakes the person when that is
needed and only then. Nothing here sends the pump anything but questions. It works the same on a t:slim X2 and a Mobi.

| | When | What |
|---|---|---|
| Check before you sleep | 9:30 pm, can be set, and once more 45 minutes later | A notification with the normal sound when battery or insulin will not last until an hour after the night: "Charge the pump before you sleep", "22 %, lasts until about 3 am" |
| Pump may be off | At night, 10 minutes without contact | The alarm: "The pump may be off", "Battery was 4 % at 1:40 am. Charge it now." |
| Insulin is stopped | 20 minutes, while the pump answers | At night the alarm, by day a notification once: "No insulin for 20 minutes" |

The night is from 10 pm to 7 am and can be set. Each has a switch, and all are on after an installation and after the update. The home page says so once after the update (`NightAlertsNotice`).

## Where it is

- `NightAlerts` (`pump/NightAlerts.kt`): the rules, with clock, zone and memory from outside. Change them there, with a night in `NightAlertsTest`. `PretendedNight` lets the rules sleep between what comes in and
  the alarms they ask for, so an alarm that is missing shows up as a night in which nobody was woken.
- `NightAlertKeeper`: belongs to the service. Android's alarms, showing, buttons. `NightAlertReceiver` is in the manifest.
- `NightBell`: the sound and the vibration, and who rings when it cannot.
- `WakeUps.kt`: the one place that sets alarms of Android. `Awake` (`pumpcomm`) is what holds the phone awake, here and for the link to the pump. "Data has stopped" sets its alarm there too.
- `NightNotices.kt`: channels, notifications, and what keeps the alarm quiet (`AlarmObstacle`). `NightAlertsSettings.kt`: the page.
- `PumpContact`: when the pump was last heard and asked. The one knowledge of gaps, shared with "Warn when data stops" (`DataGaps`).

## The rules

- **The estimates are those of the tiles**, worked out anew for the decision (`PumpLastsKeeper.forecast`), also with the screen off. The shorter end counts. Without one: under 35 % or 35 u, and no time is named. "Basal
  alone" is not taken for an estimate, because it leaves out every bolus. Under 20 % or 20 u always. The battery is left out while it charges. An older pump does not say that it charges; there a rise of 10 % does.
- The check asks the pump first. Out of reach it goes by what was heard in the last 2 hours, and otherwise waits for the pump until midnight. "Leave it" ends it for this night. A swipe does not: it is said once more. A check that was missed because the phone was off is made up for until midnight, the second look too.
- **"May be off" needs a reason besides the lost contact**: 10 % or less, a battery alarm of the pump, or an estimate by which it has run out. Not when it was on the charger. Contact lost with a good battery stays with "Warn
  when data stops". The two never stand for the same gap at the same time: once the alarm has spoken, that notice goes, and it does not come for the rest of the gap, unless the alarm is switched off in Android. A gap longer than a day is
  left alone.
- A link that is up with a pump that says nothing is asked first and has a minute.
- **What "stopped" is.** The pump says it itself, in the sign for basal on its home screen (`HomeScreenMirrorResponse`): 4 is "stopped", whatever the reason was. Basal-IQ that pauses basal is 5, Control-IQ that lowers it 7, a rate of zero
  1, a temp rate of zero 3. None of those counts, and neither does the rate itself (`CurrentBasalStatusResponse`): it can be 0 with each of them. The signs are the pump library's names; only 4 was seen in an answer that was recorded from a stopped pump. No sign, or an unknown one (as may be while a cartridge is changed), neither begins nor ends a stop.
- "Stopped" has to be less than 2 minutes old when it is told. If the phone slept, the pump is asked first. A stop that nobody can confirm any more is only told to somebody who asked for "10 minutes", as "Insulin was stopped".
- By day it is said once. When the night begins and insulin is still stopped, the alarm rings after all. After an alarm that the pump may be off, insulin that is stopped counts as a new stop: a pump that was charged does not start it by itself.
- "OK, I'm up", a swipe and a tap end the alarm for this gap or stop. "10 minutes" brings it back if it is still so. The app itself says that it was opened by a tap on the alarm (`ALARM_WAS_TAPPED`). That the notification is not there any more is no sign of it: Android may never have shown it.
- What the pump said last and what was told outlives the app and a restart of the phone. The pump's clock is never used. When the phone's clock is set, what was 10 minutes ago still is. If it was
  set back while the app was not there, the wait begins anew. None of it goes into a backup: another phone would take its own silence for a pump that is off.

## Time

- `setExactAndAllowWhileIdle`, so also in Doze and on the minute. Never more than two alarms: one by the clock on the wall (the check; the beginning of the night if something waits for it) and one by elapsed real time. Each is taken back when nothing
  waits for it.
- **At night one is always set, an hour ahead** (`STILL_THERE`), and whatever the pump says pushes it on. On a night with the pump in reach it never goes off. It is for an app that Android has ended without starting it again: the alarm starts it.
  By day the next one is the check or the beginning of the night.
- `USE_EXACT_ALARM` (Android 13 and later) is there without a question. Android 12 has `SCHEDULE_EXACT_ALARM`, which the user can take away: then the alarms may come late, and the page says so.
- A lost link wakes the phone by itself. The regular round of questions sleeps with the phone, so the levels are asked for when the pump says something anyway and they are older than 10 minutes.
- When the pump says that insulin was stopped or runs again, it is asked for its home screen at once (`questionsAfter`). The library asks only for levels then, and the alarm would begin and end up to five minutes late.
- While an alarm stands, the next one is at most 3 minutes ahead. If the app ends, that alarm starts it again, and the bell goes on. If Android does not let the service start or run, the notification that still stands rings
  by itself, again every 3 minutes, and only at night (`NightAlertKeeper.leaveToNotification`).
- No wake lock while waiting. The bell's player holds the phone awake while it rings. 5 seconds when the link changes, 10 for an answer that decides something, and until an estimate is worked out (60 at most).
- When Android has ended the app, an alarm or a button starts the service again.

## The alarm

- **The app rings by itself**, as an alarm clock does (`NightBell`): a player that loops, usage ALARM, by the phone's alarm volume, with vibration. It changes no volume. The notification beside it has a channel
  of its own without a sound ("Alarms for the pump, on the screen"), so it comes up over another app at the beginning of every round, and a watch may buzz. The sound of a notification would end with the next message of any other app, with the shade that is pulled down, and with a watch that mutes the phone.
- It rings for 10 minutes, is quiet for 5, and rings again until the night is over. Then an alarm that nobody has put away becomes an ordinary notification, and rings again the next night if it is still so (at most a day after contact was lost).
- `NightAlerts.ringsUntil` says whether it rings, and `NightAlertKeeper` makes the bell do that after every look, whatever has changed. So no way out leaves it ringing.
- The sound is the one of the channel "Alarms for the pump", which the user can change in Android. If that is the phone's alarm sound and it is set to none, or if a sound cannot be opened or breaks off: the ringtone, then the app's own
  (`res/raw/night_alarm.wav`). When all have failed twice, or none has begun after 8 seconds, the notification rings instead (`FLAG_INSISTENT`), anew every 3 minutes. The next round tries the bell again.
- A channel or notifications that are off or without a sound in Android stay silent.
- A notification that rings (`FLAG_INSISTENT`) is taken away before it is shown without a sound. Android does not end its sound for an update.
- The focus is asked for with `setWillPauseWhenDucked`. Without it Android turns the player down while a message of another app sounds.
- The power button ends the vibration of an app in Android, so it begins again once the screen is off. The sound goes on.
- During a call it rings at an eighth of the volume. It looks at `AudioManager.mode` every second, which needs no permission.
- "Try the alarm" is the same bell for 6 seconds.
- Android 17 lets an app sound from the background only with a foreground service that is not a short one. `CommService` is one (connectedDevice). From target 37 on that service would have to be started by the user, except with the
  permission for exact alarms and usage ALARM, which this has. A sound that Android holds back gives no error, so try it after every change of the target.
- Category ALARM, readable on the lock screen. No full-screen page and no permission to hunt for. The buttons are Android's own and not parts of the card: they work on the lock screen and on a watch, and they are there when the card cannot be drawn.
- The page and the row in the settings say when it cannot be heard: notifications off, the app restricted in the background, the channel off or without a sound, alarm volume 0 or low (2 of 7), Do Not Disturb that lets no alarms through. For Do
  Not Disturb this is said while it is off too, by what it would do.

The app's own sound is made by these lines (Python):

```python
import math, struct, wave
rate = 8000; beeps = [(0.0, 880), (0.25, 1175), (0.5, 1568), (0.95, 880), (1.2, 1175), (1.45, 1568)]; out = [0.0] * int(rate * 2.2)
for start, f in beeps:
    for i in range(int(rate * 0.2)):
        t = i / rate; edge = min(1, t / 0.01, (0.2 - t) / 0.03)
        out[int(start * rate) + i] += edge * (math.sin(2 * math.pi * f * t) + math.sin(4 * math.pi * f * t) / 2)
top = max(map(abs, out))
w = wave.open('night_alarm.wav', 'wb'); w.setparams((1, 2, rate, 0, 'NONE', ''))
w.writeframes(b''.join(struct.pack('<h', round(30000 * x / top)) for x in out)); w.close()
```

## What it cannot do

- It does not replace the pump's own alarms. The phone has to be charged, near the pump, and linked to it. While the watch holds the pump, the phone watches nothing.
- **After a restart the phone has to be unlocked once.** Before that Android starts no app that keeps its data behind the screen lock. A phone that restarts by itself in the night watches again only when somebody has unlocked it.
- An app that was ended with "Force stop" stays ended until it is opened, and Android drops its alarms. Some makers' battery savers do the same without asking. Leave this app out of them.
- "May be off" is a guess from lost contact. A phone that was carried away from a pump with a low battery rings too.
- A battery that dies far above 10 %, with no alarm of the pump and no estimate, is only "Data has stopped".
- Before Android 12, Doze lets alarms through about every nine minutes, so what is due can be that late.
- The watch shows the alarm. Whether it buzzes is up to the watch: in its own sleep mode it does not. The phone is what rings.
- The bell goes by the alarm volume. With headphones or a speaker linked Android plays an alarm there and on the phone's own speaker, but a maker can change that.
- Somebody who falls asleep during a call is rung at softly, where the call is heard, until the call ends.
- Who has allowed snoozing in Android's notification settings and snoozes the alarm there only takes away its words and buttons. The bell rings on to the end of its ten
  minutes, and with the next ones they are back. "10 minutes" is the button for that.
- Insulin that is stopped, and then contact is lost before the 20 minutes are over: no alarm until the pump is back, because nobody knows whether it runs again. After 30 minutes "Data has stopped" says that there is no contact, with the normal sound.
- None of it has been tried on a sleeping phone by a test. The tests hold that the alarms are exact, wake the phone and are taken back, and that the bell begins and ends with a pretended player. Use "Try the alarm" to hear it.
