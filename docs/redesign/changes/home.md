# Home page and frame: what behaves differently

- DSH: pulling down or tapping refresh no longer blanks every figure. The old ones stay until the pump has answered.
- DSH: refreshing works again after the app has been in the background (the page's scope was cancelled for good).
- DSH: the chart draws sleep and exercise only for as long as they lasted. The records that end a mode were thrown away.
- DSH: the chart's "now" moves on while the page is open.
- DSH: a glucose below or above the sensor's scale says LOW or HIGH. It said nothing before.
- DSH: a reading older than 11 minutes turns grey and says how old it is. It looked current before.
- DSH: a stopped pump is named in red at the top of the page and in the basal tile.
- A bolus and a temp rate open full screen, and close with the cross or the back button. The old sheet closed with a swipe.
- Back leads from a page inside a tab to that tab, then to the home page, then out of the app. It left the app at once before.
- While reconnecting, the line at the top says so. Help appears after 15 seconds, or at once for a known error.
- Shared helper for changes on the pump (`presentation/pump/PumpChange.kt`): waits for the pump's answer, and sends nothing
  that this pump does not take, that "Insulin delivery actions" forbids, or while the pump is not connected. An error the
  pump gives to a request that is on screen is shown there and no longer kept as a general error.
- Changes to segments, profile settings, Control-IQ settings, limits and the sleep schedule count as insulin delivery actions
  too. pumpX2 does not mark them, so they went out with the option switched off.
- The app is not debuggable any more in a release build, which makes it faster. Debug builds still are.
- The phone can be turned, or switched between dark and light, without the app starting over. A running bolus stays on screen.
- New: dark, light or the phone's theme.
- `pumpTimeToLocalTz` uses the daylight saving of the day it converts. It used today's.
