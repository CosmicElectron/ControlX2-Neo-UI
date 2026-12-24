# Settings tab, Nightscout, xDrip+, Feature flags and Debug: what behaves differently

Ids are from `inventory/setup-settings.md`. Nothing here changes a pump message, a preference key, the uploads
(`sync/nightscout`, `sync/xdrip`), `pumpcomm`, `clientcomm` or `CommService`.

## Behaviour that changed on purpose

### Settings tab
- SET-D01: "Set the pump's clock" sent the phone's real instant, and the pump read it as if it were UTC, so a phone in
  Singapore set the pump 8 hours wrong. Now the phone's wall-clock time is sent as if it were UTC, the way the pump keeps time.
  The dialog shows the pump's clock now, the phone's, and what the pump will be set to, and warns when they are hours apart.
- SET-D11: "Pump time sync sent" and "Playing sound on pump" showed even when the pump was not connected and nothing was
  sent. The rows are greyed with "Needs the pump to be connected" and the toast only appears after the send.
- SET-D04, SET-D31: "Forget pump" spoke of a Mobi only and said nothing of the keys being wiped. The row is now "Pair
  again" and the dialog says what happens (keys forgotten, app restarts, no glucose or alerts until paired again) and gives
  the X2 steps on the pump; the Mobi steps appear only for a Mobi.
- "Pair again" and the old "Disconnect" ran the same code (forget keys, restart). They are one row now. The soft way to stop
  is the "Talk to the pump" switch, which now asks before it turns the service off and says what stops.
- SET-D05: "Reconfigure app" cleared `appSetupComplete` on tap, before anything was changed, and could strand the owner on the
  setup screens. The row is gone. The same options (insulin delivery actions, glucose unit, pump link options) are cards
  in Settings itself.
- SET-D09: "Check for updates" and the tap on the version asked the upstream server at once, whatever the setting. The setting
  is a switch with a plain line saying what is sent, and "Check for an update now" asks first and names the server.
- SET-D10: the page said nothing about being a fork. The About group says it is an independent fork, shows the build and
  the pump library version, and links this fork and the original project separately.
- SET-D30: Feature flags showed the raw enum slug. Each flag has a title and a line, and the page says each device keeps
  its own list. Turning the host switch on still adds the two rows in Settings; "Reset and start over" is red and asks first.
- SET-D32: the support bundle dialog counted log lines on the UI thread. The count is made off the UI thread.
- SET-D33: the support dialog called the app "PumpX2" and said "to the developers". It says what the files contain (the
  pump's serial number and readings). The button that wrote to the developer of the original app is gone, "Share" remains.
- New: a "Look" group chooses Phone, Dark or Light (the preference already existed in the base; this page only draws it).
- The tab title keeps a solid background so scrolled rows no longer show through it (`LandingBars.kt`, one line).

- The rows of the Pump group say in one line what they do. "Last heard" is there only while the pump is not connected.
- A row that needs the pump fades without it, but the line that says so stays readable.

### Nightscout
- SET-D21: "Connected" showed whenever the page was on and the address was valid, even with nothing ever sent. The banner now
  says "Nothing sent yet", "Last sent X ago", "Last sent 3 h ago, longer than expected", or the actual failure, with
  "Send now" only where it makes sense.
- SET-D22: the worker could be started with pump id 0 when the page was opened before the pump had ever connected. It now
  falls back to the saved pump id, and the page says "No pump yet" and what happens once the pump has connected.
- The address and secret are saved with one button after they pass a check (scheme, host); the address is shown as saved.
  "Nothing is selected" is a warning when no kind is switched on.
- The upload interval and look-back choices are plain words ("every 15 min", "24 h").

- "Nothing is selected" keeps its distance from the list above it, and a grey banner looks like a card, so "Send now" can be seen
  on it.

### xDrip+
- SET-D02: "Send diagnostics test payload" put a made-up 6.8 mmol/L reading into xDrip+ with no confirmation and even when
  the page was off. It is gone from this page. It lives in Debug under Dangerous, shows what will be sent, and asks first.
- SET-D15: the switch restarted the app with no word. It now asks and says that the app and the pump link restart.
- The page tells whether xDrip+ is installed on this phone (if not, it says so and what to do), and warns when nothing is
  selected. What is sent, and what the page says about it: see `sync.md`.
- The "at least this long between messages" rows are choices with words ("No limit", "1 min") instead of raw seconds.

### Debug
- SET-D17: "Disable the service" had no confirmation. It asks first and says what stops.
- SET-D18: Remote glucose entry took a whole number labelled in the user's unit but sent it as mg/dL. The field says mg/dL
  and that the pump always takes mg/dL.
- SET-D19: pump safety-limit, profile and clock writes went out from one tap. Every message that changes the pump or
  delivers insulin now goes through a "Send to the pump?" step that shows the values, the risk (read, changes the pump,
  affects insulin delivery) is shown on the pick list, and nothing is sent when the pump is not connected.
- "Give a bolus" is gone from the list of pump messages. The service has always dropped a bolus that does not come from the bolus page, yet the page said that it was sent.
- Messages that the pump library refuses while "Insulin delivery actions" is off, such as a temp rate, say so and cannot be sent. Sending one closed the app. If one gets to the service another way it is dropped and the link goes on.
- A message that has to be signed is dropped while the pump has not told its time yet, in the first moments of a link. The library throws there, and that closed the app.
- 14 messages, such as "Active aam bits", were offered without arguments although they need some. The service could not read what it got, and the app closed. They are offered only in a form that can be sent, and the service leaves out what it cannot read.
- "Fill the cannula" warned to send it with the cannula out of the body. It is filled once it is in, and the text says that the insulin goes into the body.
- The HTTP debug API says that it does not start without a password.
- Switches that restart the app do so even if the page is left at once: "Talk to the pump", xDrip+, and the same in the debug tools and on the "The pump link is off" banner. The restart used to be lost, and the app went on as before.
- In large text the value of a row stands under its title, and in summaries under its label. Beside it, the label was squeezed to a few letters.
- SET-D20: "Clear debug logs" deleted one file while the support bundle zipped them all. It deletes every `debugLog-*.txt`
  and says how many.
- A blank or wrong value in a message form no longer crashes or sends a default; the field names what is wrong.
- A history log range of up to 256 entries is one request. Larger ranges are sent 7 seconds apart as before (same
  requests as the old loop, checked by a test). The chunk count in the dialog was off by one; it is right now. Leaving the
  page no longer cancels the series.
- DismissNotification with an unknown kind used to become a REMINDER. It is refused.
- The pump pairing details (address, keys) are hidden until asked, with a warning, and hidden again with one tap.
- Removed: the "Only snoop Bluetooth" rows (hidden behind a constant false flag) and about 30 separate native dialogs,
  replaced by one form screen driven by data.
- The answer of a debug message still appears in the old system dialog in `MainActivity` (shared file, not changed).

- "Fingerprint before a bolus" under "Insulin delivery actions" is new, see `bolus.md`.

## Defects not fixed

- SET-D23: the manual update check still shows no outcome. `AppVersionCheck` returns nothing. The dialog says what it does
  and that a notification appears only if there is something.
- SET-D03, SET-D06 (glucose unit and bolus threshold in setup): not in this area's pages. The glucose unit is a
  two-choice control in Settings; a threshold is not shown here.
- SET-D07, D08, D12 to D14, D16, D24 to D29: pump setup flow; belongs to the setup page's owner.
- "Pump software talks version 2.1" is all the pump line can say; no firmware version is known to the phone.
- The result of a debug message is still drawn by `MainActivity`'s native dialog.
- CxDialog (shared) scrolls its buttons with its content, so at 1.6x font a tall dialog needs a scroll to reach the buttons.

## Notices, and what a pump takes (round 5)

- The card "Notifications and updates" begins with what the app says by itself ("Warn when data stops", "Tell me when Control-IQ gives a bolus"), then the
  buttons in its notification, then updates.
- "Insulin delivery actions" promises changes of insulin settings only for a Mobi. For a t:slim X2, and before the pump is known, it speaks of boluses.

## Night alerts (round 6)

- "Night alerts" is the first card under "Notifications and updates" and leads to a page of its own. The row says when the night is, or what keeps the alarm quiet. See [night-alerts.md](night-alerts.md).

## Stand-in file

`presentation/screens/setup/AppOptions.kt` is a stand-in for the setup person's file: `InsulinDeliveryOptions`,
`GlucoseUnitOption`, `PumpLinkOptions`, `AppOptions`. Each draws one card; Settings draws the section titles. At merge, take their
version and check that the insulin-delivery warning, the notification button row and the restart row survive.
