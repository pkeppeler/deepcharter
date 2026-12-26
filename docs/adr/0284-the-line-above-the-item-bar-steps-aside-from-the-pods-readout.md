---
status: accepted
---

# The line above the item bar steps aside from the pod's readout

[#2557](https://github.com/pkeppeler/deepcharter/issues/2557): the vanilla action bar and the pod's readout were drawn over each other. The issue names the plain readout. The stills show it is the cockpit's plate: the cockpit fits from 320 x 240, the plate starts at y 134 and the bar's row at 166, so three rows of the plate reach the bar, in the default window too. A full plate also ran down over the hotbar and off the screen.

## Decision

- **The bar moves; the readout stays.** While the plate (or the plain readout, without a cockpit) covers the row the line would be drawn in, `ActionBarStepsAside` draws the line at the nearest place clear of the HUD: the fewest rows, then the lowest. It wraps the line where it is too wide. Everywhere else vanilla draws it.
- **A moved line goes clear of the chat rows showing now.** Where chat leaves no room, it is drawn after chat on an opaque backing (`movedLineBackColor`) over whole rows of chat and across all its width. The line is up for three seconds and chat keeps what it said.
- **A plate with no room gives up rows** (`CockpitHud.fitting`): the notes, then the ore tally, then the least urgent warning (`PodStatusHud.URGENCY`). Hull loss comes first, then drowning, the limpets, a blow seconds away, fuel, and what only slows the pod. A row comes back when there is room. The order is this ADR's author's (the implementer of #2557), not a user decision. This replaces #1457's "a warning is never dropped", which let warnings leave the screen. The lamps still read every line.
- **Rejected: end the readout above the bar's row.** Only two rows fit there.
- **Rejected: a second column.** Two columns of warnings are wider than 320.
- **Rejected: move the plate.** The scanner's bezel is above it and the line needs 316 px of width.

## Consequences

- A new warning needs a place in `URGENCY`, or the readout fails loudly and `ActionBarClearOfReadoutClientTest` names it.
- The line is read through an accessor on vanilla's `Hud`.
