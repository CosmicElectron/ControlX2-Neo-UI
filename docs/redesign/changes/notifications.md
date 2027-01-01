# Notifications

Drawn by the app itself, inside Android's own card (`DecoratedCustomViewStyle`): `pump/cards`, `res/layout/notif_*.xml`. Every state is in
`NotificationGallery`, on Android's real template.

## What is different

- **After an installation they are plain at first**, with the same words and buttons. `CardTrial` puts up one card beside the notification of the service. If it still stands after six seconds, Android has
  drawn it, and the cards are used from then on. If not, it is tried again after 30 s, one minute, and so on. The reason: after the app was removed and installed again, the notification shade of Android 16
  looks for the app's file where it was before, sometimes for minutes. It throws away a card that it cannot draw, and for one of a foreground service Android ends the app. An app that does not outlive its
  first card by six seconds goes back to plain by itself, whatever the reason was.
- The buttons "Bolus" and "Temp rate" are there once a pump is paired. They used to be there from the first start on.
- **The pump.** Closed: glucose with its arrow in a capsule of its colour, insulin on board, insulin left, battery. It was a line about
  insulin on board.
- **Open it is for a glance**, drawn by hand by a user: two rows and next to no text, about 185 dp high with Android's own line (it was 290).
  First glucose with its arrow and its age, the last three hours as a line without letters, insulin on board. Then insulin and battery with
  how long each lasts ("~4 days", the estimates of the home page), and the Bolus button right under insulin on board. "In range, rising
  slowly" and the captions "insulin left" and "battery" are gone: the colour, the arrow and the icons say it, and TalkBack says it in words.
  Hours and figures of the chart are on the home page, one tap away. Do not add a line of text here without taking one out.
- Where there is no estimate, nothing stands in its place, except "insulin low" or "battery low" when little is left. Out of reach there is
  none, because the numbers are old.
- An old reading loses its colour, and its age turns amber, by the rules of the home page. Out of reach that comes first, old numbers are
  grey, and insulin on board says of when it is unless the headline has said it. Before, old numbers were left out.
- **Everything about a bolus is as low**: the button to stop it stands beside the dose, where it is in the closed card too (138 dp, it was
  217). The question about a bolus of the watch has the time that is left beside the dose.
- As long as nothing was heard from a pump there are no buttons: they would lead nowhere.
- The card follows the clock: "3 min ago" moves on with each minute while the screen is on, and at once when it is switched on. It is only
  shown again when it says something new, and a card that was swiped away does not come back because of the clock.
- **Several answers of the pump are one change** of the card, up to 0.7 s later. Each answer used to be one.
- **Asked of the pump in addition**, after connecting and with the regular round every five minutes: `CurrentEGVGuiDataRequest` and
  `HomeScreenMirrorRequest`, as the home page does. With "send glucose to xDrip+" on, xDrip+ therefore also gets the readings of these rounds,
  each of them once.
- What is nearly used up (insulin, battery) comes before captions and before insulin on board, also on a narrow phone and in large text. The
  Bolus button is only blue when glucose is of now and not low. An old line is grey. The header has no time: the card says its own ages.
- **Swiping the app away only closes its pages.** The service, the link to the pump, the notification and the watch go on. It used to end the
  app and start it anew, unless a bolus was running, which dropped the pump each time and made the next opening a slow one.
- **The app swiped away while a bolus runs**, with the bolus page open: a bad end was then quiet, because the app still took the page for one
  in front of the user. Now the page says when it goes (`BolusSession.pageCame`, `pageWent`).
- **A bolus under way.** The drop of the bolus page: a glass that fills by the usual time of a t:slim X2, to the same level as there, and that
  stands half full when nobody can know. Dose, state and the red Stop button also in the closed card, in the words of the page. It fills on
  every four seconds, silently, only as long as something can be said about the time and only while the screen is on.
- **The drop is never red**, because a red drop is blood. While a bolus is being stopped it stays blue and goes on dripping, until the pump has
  said that it stopped. Red are the button, the panel with the warning, and Android's own icon, which is then a mark and no drop.
- **A stop that did not work** is heard once. What comes up over another app has the Stop button too.
- **The question about a bolus of the watch**: whose it is, the dose, a countdown that ticks by itself, and Reject and Approve of equal width.
  Also the closed card says what comes of doing nothing: "Starts by itself in 00:27" or "Runs out in 00:47". At zero it says "Starts any moment".
- **What came of it** stands on the same card, with everything in its place: the drop is full, green and has a tick, or amber at the share the
  pump says it gave, and the large number is what was given. What needs the user is a red panel that begins with what to do. The time is "at
  7:33 am" only when the app has watched the bolus to its end, and otherwise "by 7:33 am".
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
- The drop is a picture (`DropBitmap.kt`, the shape and the colours of `BolusDrop`), drawn for day and night. What falls into it is an animated
  vector (`nt_drip`) in a ProgressBar, because Android moves that by itself between two pictures.
- The colours are resources (`nt_*`) with the values of `CxColors`, because a notification follows Android's dark mode and not the setting in
  this app. A test holds the two together. Chart and drop are drawn for both.

- How long insulin and battery last (`~14 h`, `~4 days`, `6+ days`, `2+ weeks`, `charging`, `charge now`) comes from the service (`PumpLastsKeeper`) with the same estimates as the home
  page. Nothing is said while the pump is out of reach, while insulin is stopped, or when the history is too short (basal alone leaves out every bolus). It learns from two weeks of
  records at most every three hours (every 15 minutes while fewer than five days are known), in the background, and works only when the notification is built with the screen on.
- While a new estimate is worked out, the last one stands only beside about the same level: not beside a new cartridge, and not once insulin is stopped. Until the pump has said
  whether it is stopped, nothing is said of the insulin. A new estimate does not bring back a notification that was swiped away.

The alarm for the night, the bedtime check and stopped insulin by day are in [night-alerts.md](night-alerts.md).

## Two notices of the phone

Each has a switch in the settings, under those for the app's notification, and a card of the same kind as the others (`messageViews`), closed as low as they are.

- "Warn when data stops" (on). After 30 minutes without the pump, or without a sensor reading while a sensor session runs: "Pump out of reach" ("Since 12:51 am. Keep the phone near it.", "t:connect may be holding it." where Tandem's own app can be in the way, see `link.md`, or
  "... Bluetooth is off."), "The pump does not answer" where the link is up, and "No sensor readings" ("Since 12:51 am. Control-IQ cannot adjust." when Control-IQ is known to be on). It names the time of the last word and
  not how long ago that was, because it stands for hours. Once for one gap, never both (the pump's first), gone by itself with the next data. When Bluetooth or the link changes, its words change without a sound,
  and not at all once it was swiped away. None while the link of the app is off, while the watch holds the pump, before the first pairing, or in the first 30 minutes of a service. The pump's clock may be off, its times are
  turned into real ones; before the pump has said its time, and with a reading from the future, there is no gap of readings. A sensor that is starting up or stopped is none either, and a new one has 30 minutes for its first reading. A
  readings gap needs the link to be up.
- Both cards have no large sign: Android's own icon beside them is the same one.
- The channel "Data has stopped" has importance DEFAULT: the phone's normal sound, no pop-up over another app, and Android passes it on to a watch. A tap opens the app.
- The phone sleeps and the timer of the process with it, so one alarm of Android's own (on the minute, `WakeUps.kt`, as for the night alerts) is set for the moment a gap
  would be 30 minutes old, set again when something new came in and at most once a minute, and taken back when the service ends or the switch goes off. No wake lock. When the link is up and the pump is
  silent, it is asked once and has a minute before it is called silent: the regular round of five minutes runs on the timer that sleeps.
- "Tell me when Control-IQ gives a bolus" (off): "Control-IQ gave 0.62 u" with the time under it, for a bolus that the pump's last-bolus answer says was Control-IQ's and complete. Each once, also after a restart
  of the app (the last one told is kept), nothing older than 15 minutes, the next takes the place of the last. Channel "Control-IQ boluses", importance LOW, gone after two hours or with a tap. It stands beside the pump's card and not in one with it, see "Several at once".
- The five-minute round now also asks for the state of the sensor session and for Control-IQ's switch, which the two notices need.

## Several at once (Android 16)

- From Android 16 on, two notifications of one app that have no summary are folded into one three seconds after they were shown. The pump's card, and glucose with it, was gone from the shade for the two hours in which a note about
  Control-IQ stood there, and a running bolus had its "Stop" a tap further away while "Charge the pump before you sleep" stood there. The first Android 16 folds two without a group already before the second is shown, and
  that one had no sound and did not come up.
- So each kind has a group of its own (`About`, a parameter that `buildCard` asks for), and each notification but the card of the service brings a summary of its own (`Shade.show`, `Shade.takeAway`). Groups with a summary are
  left alone up to five at a time. Nobody sees the summary: a group of one is shown as that one. It makes no sound, stays on the phone and says the same words. The card of the service has none, so it is the only one without.
- `Shade` remembers itself which summaries stand, and puts up a new one only when there is none, or once a day. Android's list does not say it: a cancel waits in a queue, and until then the old one is still there; and from Android 15 on
  everything in the list has a time, three days if no other. With a summary for every update the end of a bolus could be lost: Android drops updates of an app that sends more than five in a second.
- Android takes the summary away with the last of its group (tried on Android 16: a swipe, a tap, "Clear all"). `Shade.tidy` does it every minute for whatever does not.
- **`goesAfter`, not `setTimeoutAfter`.** Android ends the summary, and the one below it goes with it. With the same time for both it comes for the second one when that is gone already, and ends the next notification that has a
  time in its place, of whatever app.

## Not done

- When the phone sleeps deeply, the regular round comes late. The card then shows its numbers in grey until the pump has answered. Asking as
  soon as the screen is switched on would help, but would change when the app talks to the pump.
- When a bolus of the watch goes ahead by itself, the timer for that (`BolusManager.scheduleAutoApprove`) stands still while the phone sleeps, so
  it can come late. The card says "Starts any moment" from zero on, and the question can still be answered. The timer is not part of this change.
