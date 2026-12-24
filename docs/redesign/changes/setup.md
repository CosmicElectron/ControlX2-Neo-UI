# First launch, pairing and app setup: what behaves differently

The pairing machine (`PumpSetupStage` and its transitions, every message and every preference) is the one from before.
`screens/setup/PairingSteps.kt` turns a stage into a page. Ids are those of the inventory.

## Changed on purpose

- SET-D03: "Continue" finished the setup without a glucose unit, and the app then read everything as mg/dL. "Done" now asks for a unit first.
- SET-D05: "Back" on the app setup marked the setup as not done. It no longer does. Opened from the running app, the page also puts the flag back that Settings clears.
- SET-D06: the amount from which a bolus is approved took any text; a typo became "always", 100 meant "never". Now only 0.05 to 25.00 units are taken, with the reason in words, a decimal comma works, and "Every bolus" is a choice of its own. The text says "from", as the check does, and warns when the amount is above the pump's own largest bolus. It is about boluses of the watch only, and says so.
- SET-D07: after a restart no code boxes were drawn. The kind of code is read from the preference, and asked for when none is saved. "Start over" is on that page too.
- SET-D08: troubleshooting appeared after 15 seconds even while the user was typing. The clock now runs only while the app waits: 15 s for its own service, 20 s for the chosen pump, 60 s for any pump. A link that comes and goes keeps one clock.
- SET-D09: what the update check sends is said on its switch and on the first page.
- SET-D12: "Back" on the connected page showed "invalid code". From the moment the code is given there is no "Back", only "Start over". The phone's own back gesture puts the app in the background then.
- SET-D13: the page for a refused code showed boxes that did nothing. It now lists what to do in order. The pump and the kind of code picked before are marked.
- SET-D14: "Back" from the pump list lost the list. The pumps found stay, with a button to show them again. If nothing was found after 4 seconds the page asks the service once for its list (`/to-server/check-pump-finder-found-pumps`, an existing message to the app's own service, not to the pump).
- SET-D16: "the pump is still paired in Android" was only a toast. It is a page with the steps and a button to the Bluetooth settings. "I removed it, try again" looks at Android's list first, then sends `/to-server/force-reload`.
- SET-D24: a code of the wrong length gave a two-second toast with a class name in it. The page says how many characters are missing. Only ASCII letters and digits are kept, as pumpX2 does.
- SET-D25: "Clear saved PIN" is "Clear"; a code left over from before is called that.
- SET-D26: the pump's menu names are the same everywhere, taken from Tandem's own pairing sheet.
- SET-D27: missing permissions and Bluetooth being off have pages of their own, read from the phone itself. The old page for a refused notification permission could never appear, because that stage lies before the first one.
- Android's questions come only after a tap. They came on every return to the app, so a "no" brought the next one at once. The setup pages and the home page say what is missing and have the button; coming back from Android's settings with a yes starts the service by itself.
- Location is not asked for from Android 12 on: the manifest says the search is never used for it. Before Android 12 it still is, and the page also says when the phone's location is switched off, because nothing is found then.
- A "no" to notifications no longer keeps the question for the pump from coming.
- "Pump isn't ready to pair" leads to a page for the new code. "Retry" sent the old one again. The pump stays picked, the old code and the keys made with it are forgotten first, and "Pair" restarts the link with the new one. "Enter a new code" is also there whenever connecting takes too long.
- When Android's question was missed, the first time too, the page says that the app has stopped and has "Try again". It used to look as if it was still connecting.
- A 6-digit code given to a pump that waits for it is sent at once. It was only used after a restart.
- A code that differs from the saved one does away with the old keys. With them pumpX2 never used the new code.
- The logs, the shared zip and the HTTP debug API no longer hold the pairing code, the pump's keys or the Nightscout secret, and older logs are cleaned when they are shared. Backups to the cloud leave out the logs and the pump's keys.
- "Start over" (was "Reset") asks before it forgets the pump. It writes and sends the same as before.
- "Back" from any Mobi page leads to the pump list. One page back jumped forward again at once.
- After "Pair" on a pump that is connected already, the page says so when nothing happens for 12 seconds and offers to restart the link. The code is saved and used after the restart.
- Advanced pairing: the keys are no longer shown on opening. Copying marks the text as secret for Android. A pairing with parts missing is refused before anything is written; it used to be written halfway.
- Turning insulin delivery on or off tells the services even if the page is left within a quarter of a second. Before, leaving at once lost the restart that makes "off" certain.
- The first page no longer checks for updates when its version text is tapped.
- App setup also has the two notification buttons, with the same effect as in Settings.
- A link or a shortcut that opens the bolus or temp rate page counts once. Opened from the recent apps, or rebuilt by Android, the app no longer fills in the numbers of back then.
- After "Nearby devices" was taken away, "Allow" on the home page asks again and the pages hear of the pump. The service that Android had restarted without the permission closed the message bus of the whole app. Now it leaves without a search and without touching what the others use.
- The link to the pump comes back by itself after the phone was restarted and after an update of the app, under the conditions that hold when the app is opened: setup finished, "Talk to the pump" on, permissions given. Otherwise nothing happens. No page opens and nothing is asked. After "Force stop" Android keeps the app closed until it is opened.
- The service says for a minute that it runs, and again when the app is opened. It used to say so every two seconds until a page answered, which can take days once the phone starts it.
- A service that ends takes its link along: it cancels the connection, tells the pages, and the pump library no longer connects again on its own. The next service gets a link of its own.
- "Pair again" shows the steps of a Mobi for a Mobi, also before the pump is heard.
- The steps on the pump, and the page that asks what the code looks like, name "Unpair Device": a pump that is still paired with the official app shows that and has to let go first.
- A setup that is finished on a phone without a saved code (a new phone or a new install restored from a backup, or a code the pump refused) said "Can't reach the pump". The home page now says that a new pairing code is needed and has "Pair again", with the same question as in Settings. The card for a refused code has the button too.
- A link that drops while a reconnect checks the saved keys counts as a dropped link. It used to be shown as a refused code until the next connection. Before the first pairing it still counts as a wrong code, because the pump often says no in just that way.
- The tips for a lost link also tell how to see that the pump was unpaired from this phone.
- While Android shows no notifications of the app, the home page says so and what that means for a bolus from the watch. Before Android 13 the switch in Android's settings is read, also in the setup.

- While a page has more to show than fits, its button stands on a bar with an edge. What was under it looked cut off by mistake.

## Not fixed here

- SET-D09, the timing: the first update check still runs 30 seconds after the pump link starts, before its switch is on screen. That is service code.
- SET-D10: updates and their link are those of the original project. The text says so; address and server are outside this area.
- SET-D13, the restart: "Try again" still restarts the app and the pump has to be picked again. That is service code.
- SET-D23: a check by hand still has no visible outcome (`VersionInfo`, Settings).
- SET-D29: a restart still closes the whole screen. The buttons now say it before it happens.
- Connection sharing with the Tandem app stays hidden: it is switched off at build time (`FeatureFlags.ConnectionSharing`).
