# The link to the pump: how it comes back

`PumpLinkLoop` (`pumpcomm`) is the only one who decides that something is tried again. The pump library has timers of its own (5 s after a failure, 250 ms after a loss, 1 s after
Bluetooth came on) that nobody can take back. They end in a question to the app, and the loop says yes only while it is at a try itself. Searches that nobody asked for are ended.

## Case by case

| What happens | Before | Now |
|---|---|---|
| A connection fails, once or ten times in a row | Noted, and nothing more until the app was restarted | Tried again after 6 s, then 12, 24, 48, 96 s, and every 2 minutes from there on |
| The pump is away for hours | Android waited for it, if the last connection had not failed | Android waits, without an end. For the first 30 s the app also listens closely |
| The link is lost, also in the middle of a bolus | Taken up at once | The same. A link that stood for less than 30 s is taken up with growing pauses, 10 minutes at most. The bolus goes on in the pump |
| The pump does not answer three times in two minutes | Nothing more | A pump that has taken this phone's keys before is tried again with growing pauses. A first pairing is left to the user |
| Android knows no paired pump | A search without an end | Searches of 2 minutes with pauses that grow to 15 minutes |
| Bluetooth is switched off and on | Taken up again | The same, once. Meanwhile the app says that Bluetooth is off |
| The phone restarts | The service starts | The same |
| "Nearby devices" is taken away and given again | Android ends the app. The link is back once the app is opened | The same. A service that still runs says that it cannot go on, and tries as soon as the app is opened |
| Another phone or the Tandem app holds the pump | Often a failed connection, and nothing after it | As with a pump that is away or fails. It is back once the other lets go |
| The code or the keys are refused | With the page closed the same code was sent again at every connection | The service forgets the code, hangs up and stops. The page and the notification say so. Only a new code goes on |
| The service is told to stop, or ends | The library could still search or connect afterwards | Nothing is tried any more, and what the library starts late is ended |

## Also changed

- Opening the app, on the phone or the watch, tries at once when the link should be there and is not. Tries are never closer than 6 s. The question that the waiting page of the watch
  repeats every ten seconds does not count as opening it.
- A new code that ends the link counts as refused, as the page has said all along. The service now forgets it too. A drop from a weak signal in just that moment looks the same, and the code has to
  be typed again: that is better than sending a wrong one over and over.
- No other app can set off the alarm that wakes the phone for the next try, now also on Android 12 and older (`AndroidLinkClock`, the rule of `BroadcastMessageBus`).
- The receiver for Bluetooth ends with the service. The service of the watch now also lets go of the pump when it ends.
- "Looking for the pump" and "Reconnecting" are only said while something is tried. Otherwise it is "Bluetooth is off", "Pair the pump again" or "Pump not connected" with what helps, in the
  notification, on the home page and on the watch (`LinkState`, sent as `/from-pump/link-state`). An older app on the other device does not know it and says what it said before.
- "Pump found, connecting" is no longer said of a pump that Android only knows and waits for.

- A stop also holds when the keys were just being checked, or when the start was still in the queue of the service.

## What it costs

- Waiting is Android's own (`autoConnect`). The Bluetooth chip does it while the phone sleeps, and the app holds no wake lock. It can take minutes to notice a pump that is back.
- Listening closely costs about as much as the screen, for 30 s after a loss, after Bluetooth came on and after opening the app. A pump that is heard is connected to directly.
- The library's own scan beside the waiting would have run for hours. It is ended after these 30 s. An alarm wakes the phone for that, because the chip goes on listening
  while the phone sleeps and a timer of the phone stands still.
- A pause is a timer, and beside it an inexact alarm that may fire in deep sleep. Android lets such an alarm through about every nine minutes then, so a pause can be longer than it says.
- Where Android knows no paired pump there is nothing to wait with. The searches then run about an eighth of the time.
