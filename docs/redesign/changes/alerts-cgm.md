# Changes: Alerts tab and CGM sensor page

Defect ids are from `ControlX2-work/inventory/alerts-cgm.md` (ALR). Files: `Notifications.kt`, `CGMActions.kt`,
`components/alerts/`, `components/cgm/`. The two Dexcom code fields (`DexcomG6TransmitterCode.kt`, `DexcomG6SensorCode.kt`)
were only used here and are deleted.

## What is sent now (differences from the old code)

- **Reminders are asked for** (ALR-D3). The Alerts page sends `ReminderStatusRequest` after the six requests it sent
  before (a read, STANDARD / BUST_CACHE / CACHED as before). The shared `NotificationBundle.allRequests()` is untouched; the page
  adds the request to its own list. Reminders now also count in the tab badge and in the home page's alert banner,
  because both count what the bundle lists. Not verified on a pump (see "Not certain").
- **Dismissing** (ALR-D5, D6, D20, D21). Nothing is sent on a t:slim X2 or when the model is unknown: the swipe is gone and the
  page says that alerts are cleared on the pump. On a Mobi a card has "Clear on pump". It asks first, then sends exactly the old
  `DismissNotificationRequest(type, id)` (ALERT 1 / ALARM 2 / CGM_ALERT 3 / REMINDER 0, the id as before, no extra action) one
  after the other, each after the pump's yes, and then reads the whole set again past the cache. A malfunction is never sent.
  The card leaves the list only when the pump no longer reports it. Before, a toast said "Dismissing notification" at once.
- **G6 start** (ALR-D1, D10, D14). Sends `SetG6TransmitterIdRequest(id)`, waits for the pump's yes, then
  `StartDexcomG6SensorSessionRequest(code)`, waits for the yes, then reads `CGMStatusRequest` (and twice more after 2 s and 6 s).
  Before, the typed sensor code was erased first and 0 was always sent; now the typed code is sent, and 0 only when the
  user chose "No code". Nothing is sent unless the transmitter ID has 6 letters and digits and the sensor code has 4 digits.
- **G7 start** (ALR-D11, D14). Sends `SetDexcomG7PairingCodeRequest(code)` after validation (4 digits), waits for the yes, then reads
  `CGMStatusRequest`. The three `GetSavedG7PairingCodeRequest` reads that compared the code with the G6 transmitter ID and
  were never shown are no longer sent.
- **Stop** (ALR-D12). `StopDexcomCGMSensorSessionRequest` after a red confirmation, then `CGMStatusRequest` reads. The old G7 stop
  button did nothing; the one stop request (the library says it stops G6 or G7) is now reachable for any running sensor.
- **t:slim X2, CGM** (ALR-D15). Start, pair and stop are not sent on an X2 at all. The page says that this app does not start or
  stop a sensor on a t:slim X2 and where on the pump it is done. Not offered on a pump of unknown model either. A Mobi on software
  below API 3.6 is not offered Dexcom G7 (pumpX2 notes that 3.5 software is G6 only).
- The CGM page also asks `CurrentEGVGuiDataRequest` (read) for the "latest reading" line.
- The page no longer sets `cgmSessionState` to null on pull-to-refresh (ALR-D16); old values stay until the answer comes
  (shared `rememberPumpRefresh`).

## Defects fixed

| Id | Was | Now |
|---|---|---|
| ALR-D1 | Typed G6 sensor code wiped, 0 sent | Typed code sent; "No code" is an explicit choice that sends 0 |
| ALR-D2 | "No notifications" before the pump answered and while disconnected | "No alerts" only when alerts, alarms, CGM alerts and malfunction have all answered after the page opened and the pump is connected. Otherwise "Asking the pump", a banner after 15 s naming what has not answered, or "Alerts cannot be read now" with the last list marked old and when it was read |
| ALR-D3 | Reminders never asked | Asked (see above), shown last |
| ALR-D4 | Pull to refresh dead after the app was in the background once | Uses the shared `rememberPumpRefresh`, which cancels only running work |
| ALR-D5 | Swipe always "worked", malfunction could be swiped, row state by position | No swipe. Cards have keys. Clear only on a Mobi |
| ALR-D6 | Toast before anything was sent | The dialog stays open until the pump says yes, no or nothing; no answer is said in words |
| ALR-D7 | Titles like `Alert: LOW_POWER_ALERT2`, no words for reminders and CGM alerts | Plain title and one line for every id of all four types, tested. Placeholders read "Alert 21" with a line saying the app has no name for it. Alarms and the malfunction come first. Two ids for one situation are one card |
| ALR-D8 | Fields never showed an error, no length rule, lower case dropped, dark grey text | New fields: lower case becomes capitals, length is held, errors in words, colours from the design system |
| ALR-D10 | G6 dialog unusable after one try | Each form starts fresh; no state outlives it |
| ALR-D11 | G7 dialog stayed open, no status read | Closes when the pump says yes, status is read |
| ALR-D12 | G7 stop did nothing | See "Stop" |
| ALR-D13 | Two rows showing one state, G6 and G7 labels that cannot both be true | One sensor card and one session group; start G6, start G7 and stop are separate actions, only the ones that fit the state are open |
| ALR-D14 | Crash on empty or huge input | Validated before anything is built |
| ALR-D15 | "Not supported" banner with everything usable | Unavailable on an X2 with the reason |
| ALR-D16 | "null" in the state text | Words for every state, including "Asking the pump" |
| ALR-D17 | Duplicate observers, log inside the list | Gone. The shared refresh helper still asks twice at the moment a page opens (lifecycle start and first interval run); that is in `presentation/pump`, not changed |
| ALR-D18 | `(TSLIM_X2)` in a sentence | Not shown |
| ALR-D20 | Fixed 500 ms then refresh, no retry | Read again after the pump's yes; the card stays until the pump drops it |
| ALR-D21 | Stray swipe dismissed | No swipe |

## Other changes of what the screens show (no defect id)

- The badge on the Alerts tab (Landing) still counts every item the pump lists. A card can stand for two items (two "Battery low"
  ids), so the badge can be one higher than the number of cards.
- The page keeps the last list when the pump is out of reach and greys it, instead of dropping it.
- The CGM page shows the sensor day, how much of 10 days is used, when it started, the transmitter state (battery OK, expired, out of range,
  error) and the latest reading with its age. "Of 10 days" is a measure, and the card says so.

## Not fixed

- ALR-D9 (alert bit 31 and CGM-alert bit 54 are dropped by the library): not fixable above the library. The list can be one shorter
  than the pump's own count.
- ALR-D19 (the library hides a malfunction when another active notification has the same id): a rule of the library, not changed.
  A malfunction can therefore be missing from the list while the pump shows it.
- ALR-U1 and U2 (history logs could say since when an alert is active): not built, no new feature.
- The Dismiss path on a Mobi, and the whole CGM start, stop and pairing path on a Mobi, cannot be tried here: no pump. The requests
  and their order are covered by unit tests and are the old ones, but what a pump does with them is not shown.
- `NotificationItem.kt` is left as it was: the cartridge area still draws it (`CartridgeNotificationsPanel`). It still has the swipe
  behaviour of ALR-D5; whoever rebuilds the cartridge page should replace it with `AlertCard`.
