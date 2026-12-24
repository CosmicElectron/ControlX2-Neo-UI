# Watch setup pages: what behaves differently

The pages are the watch's role page, the pump finder, the pairing code, the "still paired in Android" page, and the watch's own Nightscout, xDrip+ and feature flag pages. Nothing here changes which commands go to the pump. Uploads, pump communication, message formats and preference keys are untouched.

## Fixed

- WCR-D18: the role page told the owner of a t:slim X2 to "place the Mobi on the charging pad". The page no longer names a pump model. The finder page says "Put the Mobi on its charging pad" for a Mobi and the Bluetooth Settings steps for an X2.
- SET-01: the Nightscout page said "Advanced settings ... are configured on the phone". They are not: the watch keeps its own settings. The page now shows kinds of data, how often and first upload as facts, with a line that the watch cannot change them.
- SET-02: any text typed as the Nightscout address was saved. It is now checked (a scheme is added, a trailing slash removed). A bad address is not saved and the page says so in red. A plain `http` address gets a warning that the secret could be read on the network.
- SET-03: the Nightscout switch could start uploads before the pump had connected once. It now only starts them with a known pump number, and the page says "No pump yet" until then.
- SET-04: the Nightscout status said nothing useful. It now says Off, Not set up, No pump yet, Nothing sent yet, Last sent N min ago (green), Later than expected (amber) or Last upload failed with the error and the last good upload (red). It never says connected before something was sent.
- SET-05: the API secret is never shown. The row says Saved or Not set.
- SET-06: a pairing code typed after a refusal was silently dropped, because the watch only takes a code in two stages. After a refusal the page now says so and offers "Start over", which turns the pump finder on and restarts the app, as the phone's "Try again" does. A pump that is not asking for a code gets the same.
- SET-07: after a code is sent the page says it is being checked, and after 25 seconds without an answer it says "No answer" with "Start over".
- SET-08: the 16-character code page could not be reached and had no way out. The intro page now has "Code has letters?", and the page leads to "Use the phone", which opens the role page.
- SET-09: the pairing code was typed with an ordinary keyboard. It is now a number pad made for the round face with six places, delete and a pair key that only wakes at six digits.
- SET-10: the "bonded" page said the pump was bonded to another device and had no retry. It now says Android still has the pump, opens Bluetooth settings, and "I forgot it" checks Android's list first. If the pump is still there, the page says so, and only otherwise restarts the pump link. Where the watch has no settings page, it says where to look.
- SET-11: the pump finder had only a spinner. After 45 seconds without a pump it says what to check. Found pumps are named by model and last digits, with a note on how to check the digits. The address is shown only when two pumps share a name. "Scan again" is always there.
- SET-12: a switch of the pump from phone to watch (or back) had no explanation. A question now names what will happen before anything is changed, and the role page tells that changing it means pairing again. "Pair the pump again" is only offered when the watch holds the pump, and is red.
- SET-13: switching xDrip+ on or off restarted the pump link without a word. A question now says so first, and a wait page follows.
- SET-14: the xDrip+ page now says whether xDrip+ is installed on the watch, says what xDrip+ takes and what counts twice, and says plainly that it has not been checked whether xDrip+ for Wear OS picks the broadcasts up.
- SET-15: the feature flag page showed the raw slug as title. It now has a plain title and line.
- SET-16: toasts are gone. Results are shown on the page.
- All pages use the watch design: black background, nothing under 12 sp, 48 dp targets (see below for the pad), the crown scrolls, large text scrolls instead of being cut.

- xDrip+: "Boluses" and no longer "Boluses and carbs", because no carbs are sent, and each one is sent when it has ended. "CGM readings" says that xDrip+
  only takes them as a Sync Follower. The warning that readings may show twice is gone, it was wrong.
- Nightscout: a site that is in order with nothing new to send is not called late. It says when it was last checked. Failures are whole sentences.

## Not fixed

- The number pad's keys are about 38 dp at 192 dp, under the 48 dp rule. Three columns and four rows do not fit a 192 dp round face with larger keys. At 240 dp they are 48 dp.
- The role switch cannot prove that the phone stepped back. The peer rescue is best effort, so the page cannot check it.
- Whether xDrip+ on Wear OS receives the broadcasts is unproven. The page says so instead of claiming it.
- The Nightscout kinds of data, interval and look-back cannot be changed on the watch. That needs a settings change in the sync code, which this work leaves alone.
- "Start over" after a refused code, and "I forgot it", rely on the service restarting. Not tried on a real watch.
- `MainActivity` still mentions the old package of the pairing screen in a comment. It is a shared file and is left alone.
- A release has no preview page of Compose any more (`ui-tooling`, which horologist brought along too). Any app on the watch could open it. The phone's release never had one.
