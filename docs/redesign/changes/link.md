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
| Another phone holds the pump | Often a failed connection, and nothing after it | As with a pump that is away or fails. It is back once the other lets go |
| Tandem's own app on this phone holds the pump | The same. "If the Tandem app is on this phone, force stop it" stood among four tips, for everybody | It is named, see below. Once it is stopped the pump is tried at once |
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

## Tandem's own app

A pump takes one app at a time, and Android starts Tandem's with the phone. When that one links to the pump every few seconds, this app gets through for a moment now and then, and its pauses grow.

- **Named only when it can be in the way** (`TandemApp`): it is for this pump (`com.tandemdiabetes.tconnect` for a t:slim X2, `com.tandemdiabetes.mobi` for a Mobi), on the phone, switched on, and not stopped. Who does not have it, or has
  stopped it, does not hear of it. The name is the one Android shows, because the page in Android's settings is headed with it. Where the app is named after the pump ("Tandem Mobi"), "app" is said with it.
- **Only without the pump.** On the home page after the same 15 seconds as the tips, in place of them; after 4 when the pump has been gone for half an hour, because then the notice has named it and somebody may
  come from there. At once when the pump was there and did not answer, or the connection failed four times (`looksLikeAnotherApp`): those errors look like this from here. In the notice "Pump out of reach" in place of
  "Keep the phone near it", but not after a refused or missing code. In the setup as the first thing to try.
- **"May be", not "is".** Android could tell of links that are not ours, but not whose they are.
- **Nobody is told to pair again meanwhile.** It would not help, and the pairing is fine. A refused or missing code is still said first.
- No app can stop another one. So the button opens the page in Android's settings with "Force stop". An app that was stopped stays so until it is opened, also when the phone is started again.
- When it is stopped, switched off or removed, Android tells this app (`TandemAppReceiver`), and the next try does not wait for its pause. Android
  tells as well when Tandem's app is updated or switches a part of itself. Then nothing has become free, and the pauses stay as they are. Coming back to this app does the same.

## The first seconds of a link

Between the first touch of the pump and its first answer the library and this app wait on timers, half a second here and there: after asking Android for a quicker link (500 ms, blessed), and before the keys are sent (500 to 1000 ms,
`onInitialPumpConnection`). A timer stands still while the phone sleeps. The pump then heard nothing and hung up after some seconds, and the next try came after a pause of up to ten minutes. In the same way a phone that fell asleep right after a loss
had not yet told Android to wait for the pump.

So the phone is held awake for 3 seconds when a try begins, and from the first touch until the pump can be used, 20 seconds at most (`LinkClock.stayAwake`). Android says of every link that it is there (`ACTION_ACL_CONNECTED`), before the library does.
Only a link that is wanted counts: one that another app makes during a pause keeps nothing awake.

## What it costs

- Waiting is Android's own (`autoConnect`). The Bluetooth chip does it while the phone sleeps, and the app holds no wake lock for it. It can take minutes to notice a pump that is back.
- A few seconds awake for each try and each link, see above.
- Listening closely costs about as much as the screen, for 30 s after a loss, after Bluetooth came on and after opening the app. A pump that is heard is connected to directly.
- The library's own scan beside the waiting would have run for hours. It is ended after these 30 s. An alarm wakes the phone for that, because the chip goes on listening
  while the phone sleeps and a timer of the phone stands still.
- A pause is a timer, and beside it an inexact alarm that may fire in deep sleep. Android lets such an alarm through about every nine minutes then, so a pause can be longer than it says.
- Where Android knows no paired pump there is nothing to wait with. The searches then run about an eighth of the time.
