---
status: accepted
---

# A click that changes the page holds its spot for a double click

[#2596](https://github.com/pkeppeler/deepcharter/issues/2596): BACK stands where the page before has CLOSE, so a double click on BACK went back and then closed the terminal. Vanilla flags a double click only for two clicks on one `Screen` object, so nothing on the new page could know. The crew list's BACK and CREW LIST share a spot, and at 320 x 240 buttons of the sheets that WITHDRAW ORE and WORK ORDERS open reach under them.

## Decision

- **A click that shows another page or sheet holds its button's place for 250 ms**, vanilla's double-click time: a click there does nothing, on the terminal page or the recipe console that it lands on (`DoubleClickHold`).
- **A page gets this by leaving through `setScreen` or `turnPage`.** A button that pages a list and stays where it was calls `stepPage`, so a quick run of clicks on it all count.
- **The recipe console is held too**, though it is no terminal page: the upgrade terminal opens it, and it leaves on a click on its title or off its casing, where BUY and CLOSE can lie under the pointer. It holds a small square round the click, having no button there.
- **The spec sheet screen is held the same way** (#2613): it opens over the fuel pump, the shops and the recipe console, where CLOSE and the space off its card lie on buttons. CLOSE, a click off the card and the Recipes link hold a square round the click (`holdSpot`, shared with the console). Only a terminal page, the recipe console and a sheet ask the hold, so the chest, the pod and the inventory under a sheet behave as before.
- **Not chosen: CLOSE and BACK in different places.** It would move buttons on several pages, every new page would have to keep to it, and it does nothing for WITHDRAW ORE or the crew list.

## Consequences

- Two clicks on one spot within 250 ms of a page change are one double click, so CLOSE where BACK was answers only after that. A click anywhere else works at once.
- A press the server answers with a changed page is not covered here: its button is held until the answer ([ADR 0282](0282-a-press-names-the-pod-its-page-showed.md)).
- Only clicks are held. Keys are not: Enter and Escape say what they act on.
