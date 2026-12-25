# A phone on its side

A window that is low and wide (`isLowAndWide()`: under 480 dp high and at least 560 dp wide) has no height to stack things in. It gets the same parts, side by side. An upright phone looks exactly as before.
Every page of it is in `SidewaysGallery` (`side-*`), with the camera, the bars and the keyboard drawn as plain areas (`PhoneEdges`).

## One rule

- **What is read or typed on one side, what is tapped on the other.** `CxPage` with a button has the title and the button at the left and the list at the right, with all of the height. `CxDialogCard` has the
  words at the left and the buttons at the right, where they stay when the words have to be scrolled. So the button that opens a question (left) and the one that answers it (right) are never in one place.
- While the keyboard is up the title line makes room. Back closes the keyboard, and the title is there again.
- **A page ends at the keyboard**, upright too. The list of a page over the tabs went on under it by as much as the tabs are high, and what was typed in was scrolled to a place down there. On its side a field comes
  into sight with its label and the line under it, and a little air (`wholeInView` in `CxFields`).
- What the pump has said to a change ("Not changed", "No answer from the pump") stands over the buttons there and not at the end of the words, where it was out of sight. The same goes for every warning
  about a change (`warning` of `CxChangeDialog`) and for those in the question about a bolus.
- The tabs stand one above the other at the edge (`LandingRail`), with the bolus button in the middle of them.
- On a small phone on its side (`isVeryLow()`, under 380 dp) the letters of the left column, of dialogs and of a running bolus stop growing at 1.3 (`LessTextWhile`). Lists grow as much as was asked for.
- A dialog that belongs to a row of a list stays open when the phone is turned and the row is out of sight (`KeepRowWhileOpen`).
- No text says "below" for a button that stands beside it there.
- Nothing lies under the camera or under Android's own buttons at the side: every page keeps clear of them.

## The bolus

- The dose stands over "Review" at the left, both always in sight, the fields and how the dose adds up at the right. Dose, the field with the finger in it and "Review" are seen together with every
  keyboard, in a window of 915 x 412 and of 640 x 320 dp, up to twice as large text (`BolusOnItsSideTest`). The dose is as large as the room allows. Beside the keyboard the letters of the left side
  stop growing at 1.3.
- "Deliver" stands beside the place of "Review", so the card stays in the middle. Only where the two would lie over each other does `placeOfQuestion` move it, as before.
- The page that follows a bolus has the drop at the left, and the number, the words and the buttons at the right. The number was out of sight there.
  "The pump did not stop it" stands under the drop, which gets smaller for it, and is read whole. The drop does not grow up again when the phone is turned.
- Turning the phone loses nothing: `CxPage` and `CxDialogCard` are one layout in both directions, so no part is made anew. The dose changes its place, and whoever was typing it goes on where they were: the next
  digit is added, it does not replace "3." by "5".

## Home

- The glucose is never cut: with little room it gets smaller (`GlucoseHeroRoomTest`).
- Glucose and insulin on board stand beside the chart, and the six figures below in two rows of three.
