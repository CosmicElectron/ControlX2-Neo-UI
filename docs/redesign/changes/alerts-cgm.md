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
- ALR-U1 and U2 (history logs could say since when an alert is active): not built, no new feature.
- The Dismiss path on a Mobi, and the whole CGM start, stop and pairing path on a Mobi, cannot be tried here: no pump. The requests
  and their order are covered by unit tests and are the old ones, but what a pump does with them is not shown.

## What came after the first version

- **A malfunction is always listed** (ALR-D19). `PumpAlerts` (shared) takes the place of the library's bundle. It keeps the pump's own list
  of malfunctions, so an alert, alarm or reminder with the same number no longer hides one. When the code was not read, the card
  says to read it off the pump. When the pump names a fault and has not said whether it is a malfunction, the card says "Possible
  malfunction". The home page and the badge count it too, because they count the same list.
- **"No alerts" needs more than before.** Every kind that is asked for must have answered: alerts, alarms, glucose and sensor alerts,
  reminders and all the answers about malfunctions. Each answer must be from the pump (one repeated from the app's memory does not
  count), from this visit, and less than two minutes old. A visit begins when the page opens, comes back to the front, or the link comes
  back, and then the pump is asked past the cache. Out of reach, "No alerts when last read" needs all of them too, and
  otherwise the page names what was never read.
- **The words follow Tandem.** An alarm says first that insulin has stopped, then what to do, and ends with starting insulin again, because
  it does not start by itself. Alarms nobody has explained say that insulin may have stopped. A second occlusion has its own
  advice, and takes over the card of the first. Alerts that need someone now are red: battery very low, auto-off about to start, Control-IQ low,
  urgent low soon. Red cards come first in their group.
- **One field style.** `CxTextField` is drawn like `CxNumberField`: the label inside, on top. This shows wherever text is typed.
- **Past ten days** the sensor card says "Day 11 past the usual 10 days".

- Without the link the page is headed "The pump is out of reach", as every page. What it last read stands under it as before.
- When the pump has answered only in part and no alert is among the answers, the page says that it cannot say yet whether there are
  any, and to look at the pump. It spoke of a list that was not there.
- An altitude alarm no longer has a thermometer as its sign.
- Cards that show what was read before the link was lost are easier to read. The sensor card is grey then and not pale green.

## What each number means, and where that comes from

Sources: Tandem's t:slim X2 user guide for Control-IQ 7.4 (chapter numbers), Tandem's support page "Understanding Typical Alarms on the
t:slim X2 Insulin Pump" and "Insulin Delivery Alarms" (they print the alarm numbers, which are the ids here), and the firmware names that
the current pumpX2 and tconnectsync list. The pinned pumpX2 has older names, and some of its descriptions are wrong. Ids that are not
here have no words: the page shows the number and says to look at the pump. "Tied by" means that the guide prints no number and the
name makes the link.

### Alarms

| Id | Firmware or library name | What Tandem calls it | Source | Title here |
|---|---|---|---|---|
| 0 | DELIVERY_NOT_STOPPED | not in Tandem's lists | firmware name says "delivery not stopped": worded either way | Cartridge problem |
| 1 | SPOOL_MOVE | Cartridge Error; "Unintended Movement (1A)" | guide 13.4, support page | Cartridge error |
| 2 | OCCLUSION | Occlusion Alarm 1 | guide 13.7 | Occlusion |
| 3 | NO_STARTUP_ACK | Reset Alarm | guide 13.10; that insulin on board is zero is from the library | Pump reset |
| 5 | P2 | Cartridge Error; "Pressure Out of Range (5A)" | guide 13.4, support page | Cartridge error |
| 6 | VENT_NOT_WORKING | "Altitude & Atmosphere (6A)", not a cartridge error as the library says | guide 13.9, support page | Altitude or air pressure |
| 7 | AUTO_OFF_TRIGGERED | Auto-Off Alarm | guide 11.2 | Auto-off stopped insulin |
| 8 | LIQ_OUT | Empty Cartridge Alarm (08) | guide 13.3, support page | Cartridge empty |
| 9 | LIQ_EX | "Too Much Insulin (09)" | guide 13.4, support page | Too much in the cartridge |
| 10 | TEMPERATURE_OOR | Temperature Alarm | guide 13.6 | Pump too hot or too cold |
| 11 | TEMPERATURE_XDCR | Temperature Alarm | guide 13.6 | Pump too hot or too cold |
| 12 | LIPO_VERY_LOW | Low Power Alarm (12A) | guide 13.2, support page | Battery empty |
| 14 | USER_DATE_INVALID | "Date is Invalid (14A)": insulin cannot be resumed until it is corrected | support page | Date not valid |
| 15 | LIPO_TEMPERATURE | Temperature Alarm | guide 13.6 | Pump too hot or too cold |
| 16 | DELIVERY_REQUEST_FAIL | "Delivery Request Fail (16A)": load the same cartridge first | support page | Delivery request failed |
| 18 | STATE_SUSPEND | Resume Pump Alarm (18A) | guide 13.1, support page | Insulin is stopped |
| 19 | UNICORN_DO_NOT_USE | "Cannot Engage (19A)"; the library has no words | support page | Cartridge error |
| 20 | MOTOR_PICASSO | "Cannot Engage (20A)" | support page | Cartridge error |
| 21 | PRESSURE_DISAGREE | Altitude Alarm (21A) | guide 13.9, support page | Altitude or air pressure |
| 22 | STUCK_BUTTON | Screen On/Quick Bolus Button Alarm (22A) | guide 13.8, support page | Button stuck |
| 23 | GENERIC | not in Tandem's lists | the library says "insulin is off": worded either way | Pump alarm |
| 24 | PATM | "Altitude & Atmosphere (24A)" | support page | Altitude or air pressure |
| 25 | CART_REMOVED | Cartridge Removal Alarm (25A) | guide 13.5, support page | Cartridge removed |
| 26 | OCCLUSION_THE_YOUNGER | Occlusion Alarm 2 | guide 13.7; tied by the firmware name | Occlusion again |
| 29 | MOTOR_CART_RANGE_LOW | "Cannot Engage (29A)" | support page | Cartridge error |
| 30 | MOTOR_STALL | "Cannot Engage (30A)" | support page | Cartridge error |
| 31 | MOTOR_VENT_STALL | "Cannot Engage (31A)" | support page | Cartridge error |
| 32 | NO_CARTRIDGE_DETECTED | not in Tandem's lists | firmware name | No cartridge found |
| 33 | LIPO_INSUFF_POWER | not in Tandem's lists | firmware name | Not enough battery power |
| 34 | MOTOR_HALL_EFFECT_FAIL | Cartridge Error | guide 13.4; tied by the library | Cartridge error |

### Alerts

| Id | Firmware or library name | What Tandem calls it | Source | Title here |
|---|---|---|---|---|
| 0 | LIQ_LOW | Low Insulin Alert, at the level the user set | guide 11.1 | Low insulin |
| 1 | USB_INSUFF_CURRENT | Power Source Alert | guide 12.14 | Not charging |
| 2 | LIPO_LOW | Low Power Alert 1 | guide 12.2 | Battery low |
| 3 | LIPO_VERY_LOW | Low Power Alert 2 | guide 12.2 | Battery very low |
| 4 | NVM | Data Error Alert | guide 12.15 | Data error |
| 5 | AUTO_OFF | Auto-Off warning | guide 11.2 | Auto-off is about to start |
| 6 | BASAL_RATE_LIMIT | Max Basal Alert | guide 12.10 | Basal limit reached |
| 7 | LIPO_CANT_CHARGE | Power Source Alert | guide 12.14 | Not charging |
| 8 | BASAL_RATE_TOO_LOW | Min Basal Alert | guide 12.11 | Basal is very low |
| 9 | USB_NOT_RECOGNIZED | Connection Error Alert | guide 12.12 | USB connection error |
| 10 | BAD_PC_COM | Connection Error Alert | guide 12.12 | USB connection error |
| 11 | INCOMPLETE_BOLUS | Incomplete Bolus Alert | guide 12.3 | Bolus not given |
| 12 | INCOMPLETE_TEMP_RATE | Incomplete Temp Rate Alert | guide 12.4 | Temp rate not started |
| 13 | INCOMPLETE_CARTRIDGE | Incomplete Cartridge Change Alert | guide 12.5 | Cartridge change not done |
| 14 | INCOMPLETE_TUBING | Incomplete Fill Tubing Alert | guide 12.5 | Tubing fill not finished |
| 15 | INCOMPLETE_CANNULA | Incomplete Fill Cannula Alert | guide 12.5 | Cannula fill not finished |
| 16 | INCOMPLETE_SETTING | Incomplete Setting Alert | guide 12.6 | Setting not finished |
| 17 | LIQ_VERY_LOW | Low Insulin Alert, 5 units or less | guide 12.1; tied by the firmware name | Insulin almost empty |
| 18 | ABS_MAX_BASAL_LIMIT | Max Basal Alert | guide 12.10; which of 6, 18 and 56 is the user's own limit is not certain | Basal limit reached |
| 19 | STUCK_BUTTON | not certain | library: transmitter battery; firmware: stuck button | Button or transmitter |
| 20 | CGM_SUPPORT_PACKAGE_ERROR | not certain | library: transmitter; firmware: CGM software | Sensor or transmitter |
| 21 | FSL2_SUPPORT_PACKAGE_ERROR | not certain | firmware name only | Sensor or transmitter |
| 22 | STK_CSP_REQ | not certain | library: sensor expiring; firmware: a request about software | Sensor or software |
| 23 | USB_SHUTDOWN | not certain | library: rebooting; firmware: shutdown over USB | Pump shutting down |
| 24 | CGM_MANY_SENSORS | not certain | library: device connection; firmware: many sensors | Connection problem |
| 25 | CGM_GRAPH_REMOVAL | CGM graph removed | library | CGM graph removed |
| 26 | BASAL_RATE_LOW | Min Basal Alert | guide 12.11 | Basal is very low |
| 27 | CGM_INCOMPLETE_CAL | Incomplete Calibration | guide 25.4 | Calibration not finished |
| 28 | CGM_CAL_TIMEOUT | Calibration Timeout | guide 25.5 | Calibration timed out |
| 29 | CGM_INVALID_TX_ID | invalid transmitter ID | library, firmware name | Transmitter ID not valid |
| 33 | QUICK_BOLUS_ABORT | not certain | library: button held too long; firmware: quick bolus aborted | Quick bolus not given |
| 34 | MANY_FAILED_QUICK_BOLUS | not certain | library: quick bolus not started; firmware: many failed quick boluses | Quick bolus not given |
| 35 | AP_ALERT | Basal-IQ alert | library | Basal lowered for a low |
| 39 | CGM_TX_EOL | transmitter at its end | library, firmware name | Transmitter at end of life |
| 40 | CGM_BLE_SD | CGM System Error | guide 25.21; tied by the firmware name | CGM error |
| 41 | CGM_BLE_HW_WATCHDOG | CGM System Error | guide 25.21; tied by the firmware name | CGM error |
| 42 | CGM_BLE_HW_TIMEOUT | CGM System Error | guide 25.21; tied by the firmware name | CGM error |
| 43 | CGM_INCOMPATIBLE | not in the guide | firmware name | CGM not compatible |
| 44 | CGM_TX_EXPIRING_SOON_1 | transmitter ending | library | Transmitter ending soon |
| 45 | CGM_TX_EXPIRING_SOON_2 | transmitter ending | library | Transmitter ending soon |
| 46 | CGM_TX_EXPIRING_STARTUP | transmitter ending | library | Transmitter ending soon |
| 47 | TZ_INCOMPLETE_SETTING | Incomplete Setting Alert | guide 12.6; firmware name | Setting not finished |
| 48 | CGM_NO_READINGS | CGM Unavailable | guide 25.20 | CGM unavailable |
| 49 | PRIME_LIMIT | Incomplete Fill Tubing Alert, or the limit of one fill | guide 12.5, 6.4 | Tubing fill not finished |
| 50 | TZ_HYPER_LIGHT | Control-IQ High Alert | guide 31.4; tied by the firmware name | Control-IQ high alert |
| 51 | TZ_HYPO_LIGHT | Control-IQ Low Alert | guide 31.3; named by the newer library | Control-IQ low alert |
| 52 | TZ_IIDM | Max Insulin Alert | guide 31.5; tied because the other two are taken, so the least certain of the three | Max insulin alert |
| 54 | MH_PAIRED | device paired | library | Bluetooth device paired |
| 56 | USER_SET_MAX_BASAL | Max Basal Alert | guide 12.10; firmware name | Basal limit reached |
| 59 | FCL_AUTOMATION_OFF | not in the guide | firmware name | Automatic insulin may be off |
| 60 | CONTROLLER_CONNECTION_LOST | not in the guide | firmware name | Connection lost |
| 61 | LIPO_SUPER_LOW | not in the guide | firmware name | Battery almost empty |
| 62 | LIPO_INSUFF_POWER | not in the guide | firmware name | Battery almost empty |
| 63 | BTLE_PAIRING_TIMEOUT | Pairing Code Timeout | guide 12.13; tied by the firmware name | Pairing took too long |

### Glucose and sensor alerts

| Id | Firmware or library name | What Tandem calls it | Source | Title here |
|---|---|---|---|---|
| 1 | CGM_FIXED_LOW | CGM Fixed Low Alert | guide 25.10 | Urgent low glucose |
| 2 | CGM_USER_HIGH_EGV | CGM High Alert | guide 25.8 | High glucose |
| 3 | CGM_USER_LOW_EGV | CGM Low Alert | guide 25.9 | Low glucose |
| 4 | CGM_CALIBRATION_REQUEST | 12 Hour Calibration Alert | guide 25.3 | Calibration needed |
| 5 | CGM_RISE | CGM Rise Alert | guide 25.11 | Glucose rising |
| 6 | CGM_RAPID_RISE | CGM Rapid Rise Alert | guide 25.12 | Glucose rising fast |
| 7 | CGM_FALL | CGM Fall Alert | guide 25.13 | Glucose falling |
| 8 | CGM_RAPID_FALL | CGM Rapid Fall Alert | guide 25.14 | Glucose falling fast |
| 9 | CGM_CALIB_ERROR | Calibration Error Alert | guide 25.6 | Calibration error |
| 10 | CGM_CALIB_HIGH_WEDGE | Calibration Error Alert | guide 25.6 | Calibration error |
| 11 | CGM_SENSOR_FAILED | Failed Sensor Error | guide 25.19 | Sensor failed |
| 12 | CGM_SENSOR_EXPIRING | Sensor Expiring Soon | guide 22.3 | Sensor ending soon |
| 13 | CGM_SENSOR_EXPIRED | sensor session ended | guide 22.3 | Sensor expired |
| 14 | CGM_OUT_OF_RANGE | Out of Range Alert | guide 25.16 | CGM out of range |
| 16 | CGM_CALIB_START_FIRST | Startup Calibration Alert | guide 25.1 | First start-up calibration |
| 17 | CGM_CALIB_START_SECOND | Second Startup Calibration Alert | guide 25.2 | Second start-up calibration |
| 18 | CGM_CALIB_REQUIRED | Calibration Required Alert | guide 25.7 | Calibration required |
| 19 | CGM_LOW_TX_BATTERY | Low Transmitter Battery Alert | guide 25.17 | Transmitter battery low |
| 20 | CGM_TRANSMITTER_ERROR | Transmitter Error | guide 25.18 | Transmitter error |
| 22 | CGM_SENSOR_EXPIRING_SOON | Sensor Expiring Soon | guide 22.3 | Sensor ending soon |
| 24 | CGM_URGENT_LOW_SOON | not in the guide (Dexcom calls it Urgent Low Soon) | firmware name | Urgent low soon |
| 25 | CGM_SENSOR_REUSE | not in the guide | library; seen as "CGM Replace Sensor" by tconnectsync | Sensor used before |
| 26 | CGM_SENSOR_TEMP | not in the guide | library, tconnectsync | CGM temperature problem |
| 27 | CGM_CONNECTION_ERROR | not in the guide | library, tconnectsync | CGM connection failed |
| 28 | CGM_CHECK_SENSOR | not in the guide | firmware name | Check the sensor |
| 29 | CGM_EGV_UNUSABLE | Unknown Sensor Glucose Reading | guide 25.15; tied by the firmware name | Reading cannot be used |
| 31 | CGM_GRACE_PERIOD_START | not in the guide | firmware name | Sensor past its time |
| 32 | CGM_GRACE_PERIOD_EXPIRING_SOON | not in the guide | firmware name | Sensor past its time |
| 39 | TRANSMITTER_EXPIRED_CGM_ALERT | not in the guide | library, tconnectsync | Transmitter expired |
| 40 | PUMP_BLUETOOTH_ERROR_CGM_ALERT | not in the guide | library, tconnectsync | Pump Bluetooth error |
| 45 | TRANSMITTER_EXPIRING_CGM_ALERT | not in the guide | tconnectsync | Transmitter ending soon |
| 46 | TRANSMITTER_EXPIRING_CGM_ALERT2 | not in the guide | tconnectsync | Transmitter ending soon |
| 48 | UNAVAILABLE_CGM_ALERT | CGM Unavailable | guide 25.20 | CGM unavailable |

### Reminders

| Id | Firmware or library name | What Tandem calls it | Source | Title here |
|---|---|---|---|---|
| 0 | LOW_BG_REMINDER | Low BG Reminder | guide 10.1 | Low glucose reminder |
| 1 | HIGH_BG_REMINDER | High BG Reminder | guide 10.2 | High glucose reminder |
| 2 | SITE_CHANGE_REMINDER | Site Reminder | guide 10.5 | Site change reminder |
| 3 | MISSED_MEAL_REMINDER | Missed Meal Bolus Reminder | guide 10.4 | Missed meal bolus reminder |
| 4 | MISSED_MEAL_REMINDER1 | Missed Meal Bolus Reminder | guide 10.4 | Missed meal bolus reminder |
| 5 | MISSED_MEAL_REMINDER2 | Missed Meal Bolus Reminder | guide 10.4 | Missed meal bolus reminder |
| 6 | MISSED_MEAL_REMINDER3 | Missed Meal Bolus Reminder | guide 10.4 | Missed meal bolus reminder |
| 7 | AFTER_BOLUS_BG_REMINDER | After Bolus BG Reminder | guide 10.3 | Glucose check after bolus |
| 8 | ADDITIONAL_BOLUS_REMINDER | not in the guide | library | Additional bolus reminder |
