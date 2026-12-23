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
- What is nearly used up (insulin, battery) comes before captions and before insulin on board, also on a narrow phone and in large text. The
  Bolus button is only blue when glucose is of now and not low. An old line is grey. The header has no time: the card says its own ages.
- **A bolus under way.** A ring that fills by the usual time of a t:slim X2, with the minutes left in its middle, and only turns when nobody can
  know; dose, state and the red Stop button also in the closed card. It moves on every four seconds, silently, only as long as something can be
  said about the time and only while the screen is on.
- **A stop that did not work** is heard once. What comes up over another app has the Stop button too.
- **The question about a bolus of the watch**: whose it is, the dose, a countdown that ticks by itself, and Reject and Approve of equal width.
  Also the closed card says what comes of doing nothing: "Starts by itself in 00:27" or "Runs out in 00:47". At zero it says "Starts any moment".
- **What came of it**: the figure in a green capsule with its time, a ring that stands still where the bolus was stopped, or a red panel that
  begins with what to do. The time is "at 7:33 am" only when the app has watched the bolus to its end, and otherwise "by 7:33 am".
- Everything about a bolus stays on the phone (`setLocalOnly`): the watch has its own way to stop one, and one that the watch has asked for
  must not be approved on it.
- The two extras for the live updates of Android 16 and the permission `POST_PROMOTED_NOTIFICATIONS` are gone. Android does not allow them
  together with a drawing of one's own.

Unchanged: channels, ids, timeouts, what can be swiped away, one-shot intents, what is private on the lock screen, and the title and text in
words, which TalkBack, a watch and a car read.

## Good to know

- Android 12 and later give the closed card no line with the app's name and the time, so whatever matters is in the content.
- Inter is not used: Android draws the cards in its own process, and that does not load fonts of an app.
- Before Android 12 a closed card has a line with the app's name, so less height is left (40 dp in place of 48, 70 in place of 88 over other
  apps). The sizes are in `notification_dims.xml` (`values` and `values-v31`), and `CardSpace` knows them.
- `NotificationRoomTest` draws every state in every form, at 360 and 411 dp, in text of 1.0, 1.3 and 1.6, on Android 9 and 15, and fails when
  a text is cut. The heights that older versions allow are from memory of Android's sources, not measured on a phone.
- The colours are resources (`nt_*`) with the values of `CxColors`, because a notification follows Android's dark mode and not the setting in
  this app. A test holds the two together. The chart is drawn for both.

## Not done

- When the phone sleeps deeply, the regular round comes late. The card then shows its numbers in grey until the pump has answered. Asking as
  soon as the screen is switched on would help, but would change when the app talks to the pump.
