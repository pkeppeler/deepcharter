---
status: accepted
---

# The line above the item bar steps aside from the pod's readout

[#2557](https://github.com/pkeppeler/deepcharter/issues/2557): the vanilla action bar and the pod's readout were drawn over each other. The issue names the plain readout. The stills show it is the cockpit's plate: the cockpit fits from 320 x 240, the plate starts at y 134 and the bar's row at 166, so three rows of the plate reach the bar, in the default window too. A full plate also ran down over the hotbar and off the screen.

## Decision

- **The bar moves; the readout stays.** While the plate (or the plain readout, without a cockpit) covers the row the line would be drawn in, `ActionBarStepsAside` draws the line at the nearest place clear of the HUD: the fewest rows, then the lowest. It wraps the line where it is too wide. Everywhere else vanilla draws it. The navigator's sonar scope moves it the same way (#928): at 320 x 240 its two lines of help reach the bar's row.
- **Chat moves it too, aboard a pod (#2770) and on foot ([#2785](https://github.com/pkeppeler/deepcharter/issues/2785)).** Three rows of chat reach the line's row, and on foot the line says things such as which creature holds you and how to get free. With two rows or none, vanilla draws it, to the pixel.
- **A moved line keeps a gap from a step popup**, as from the readout: flush against it the two read as one panel.
- **A moved line goes clear of the chat rows showing now.** Where chat reaches its rows, an opaque backing (`movedLineBackColor`) fills the column from the screen's left edge to the HUD beside it, over whole rows of chat, so no piece of chat touches the line. The fill stops short of the HUD above and below the line. It has a 1 px edge (`movedLineEdgeColor`) and reads as a notice of its own.
- **A moved line keeps its place while it is up.** A place is chosen again only when something new comes to cover it, or the readout goes.
- **The line goes back over the readout only as the last resort.** Where popups and panels leave no clear place, it goes clear of what the pilot flies by alone, and where even that leaves none, vanilla draws it in its own row, over the readout. A search that found no place is not run again until something it looked at changes.
- **A plate with no room gives up rows** (`CockpitHud.fitting`): the notes, then the ore tally; then short warnings share rows; then the least urgent warning (`PodStatusHud.URGENCY`) goes, and the last row counts those gone (`+1 MORE`, in the plate's plain colour). What is taking the hull comes first, then drowning, the limpets' cures, the air left, what holds the lava off, what the limpets have done, a blow that slowing down still saves the hull from, the ground ahead, a cracked seal that holds, gas, fuel, and what only slows the pod. The order is this ADR's author's (the implementer of #2557) with the review of the pull request, not a user decision. This replaces #1457's "a warning is never dropped", the code's own rule, which let warnings leave the screen. The lamps still read every line.
- **Rejected: end the readout above the bar's row.** Only two rows fit there.
- **Rejected: a second column.** Two columns of warnings are wider than 320.
- **Rejected: move the plate.** The scanner's bezel is above it and the line needs 316 px of width.

## Consequences

- A readout line is a warning by being in `URGENCY`, which `KINDS` takes its warnings from, so none is unranked. A key in neither list fails the readout as soon as its line shows.
- Titles, subtitles and boss bars are not stepped round: they are vanilla's own, and its row for this line does not avoid them either.
- The line is read through the one accessor on vanilla's `Hud`, in `client/ui/mixin`.
