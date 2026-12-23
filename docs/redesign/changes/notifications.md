# Notifications

Drawn by the app itself, inside Android's own card (`DecoratedCustomViewStyle`): `pump/cards`, `res/layout/notif_*.xml`. Every state is in
`NotificationGallery`, on Android's real template.

## What is different

- **The pump.** Closed: glucose with its arrow in a capsule of its colour, insulin on board, insulin left, battery. Open: the same large, "In
  range, rising slowly, 3 min ago", the last three hours with boluses, and a real Bolus button. It was a line about insulin on board.
- An old reading loses its colour and says how old it is, by the rules of the home page. Out of reach that comes first, old numbers are grey,
  and insulin on board says of when it is. Before, old numbers were left out.
- The card follows the clock: "3 min ago" moves on with each minute while the screen is on, and at once when it is switched on. It is only
  shown again when it says something new, and a card that was swiped away does not come back because of the clock.
- **Several answers of the pump are one change** of the card, up to 0.7 s later. Each answer used to be one.
- **Asked of the pump in addition**, after connecting and with the regular round every five minutes: `CurrentEGVGuiDataRequest` and
  `HomeScreenMirrorRequest`, as the home page does. With "send glucose to xDrip+" on, xDrip+ therefore also gets the readings of these rounds,
  each of them once.
- **A bolus under way.** A ring that fills by the usual time of a t:slim X2, and only turns when nobody can know; dose, state and the red Stop
  button also in the closed card. It moves on every four seconds, silently, and only as long as something can be said about the time.
- **The question about a bolus of the watch**: whose it is, the dose, a countdown that ticks by itself, and Reject and Approve of equal width.
- **What came of it**: a quiet tick, or a red mark and the whole text for what needs the user. The update notice looks the same.
- Everything about a bolus stays on the phone (`setLocalOnly`): the watch has its own way to stop one, and one that the watch has asked for
  must not be approved on it.
- The two extras for the live updates of Android 16 and the permission `POST_PROMOTED_NOTIFICATIONS` are gone. Android does not allow them
  together with a drawing of one's own.

Unchanged: channels, ids, timeouts, what can be swiped away, one-shot intents, what is private on the lock screen, and the title and text in
words, which TalkBack, a watch and a car read.

## Good to know

- Android 12 and later give the closed card no line with the app's name and the time, so whatever matters is in the content.
- Inter is not used: Android draws the cards in its own process, and that does not load fonts of an app.
- The colours are resources (`nt_*`) with the values of `CxColors`, because a notification follows Android's dark mode and not the setting in
  this app. A test holds the two together. The chart is drawn for both.

## Not done

- When the phone sleeps deeply, the regular round comes late. The card then shows its numbers in grey until the pump has answered. Asking as
  soon as the screen is switched on would help, but would change when the app talks to the pump.
