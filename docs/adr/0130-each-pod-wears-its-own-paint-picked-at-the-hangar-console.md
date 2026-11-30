---
status: accepted
---

# Each pod wears its own paint, picked at the hangar console

Issue [#1601](https://github.com/pkeppeler/deepcharter/issues/1601): a playtester asked for each pod to be a different colour, to tell pods apart; the user accepted it (2026-11-27) and picked how (2026-11-28): the pilot picks the pod's colour at the hangar console from 6 to 8 palette swaps, the first pick free and a repaint for a small fee. Amends [ADR 0041](0041-pods-are-painted-per-charter-and-the-rotor-folds-out-to-fly.md), whose paint was per charter: since every charter member can have a Mole ([ADR 0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md)), one charter paint made a crew's pods look alike.

## Decision

- **Six paints, named.** `HullPaint` is sand, rust, cobalt, moss, ochre and plum. The server knows a paint by its id, which a coat saves and the wire sends by place: both are permanent (append, never reorder or rename; `PodCoatTest` pins them). The colours stay theme data (`theme/pod.json`, one key per paint id, `PodPaintLook`), so a pack recolours a paint on F3+T but cannot add one. The shipped colours are ADR 0041's six with its violet moved to plum: violet and cobalt were 16 apart in CIE76 Lab, too close to tell under a lamp. `ThemeLooksTest` holds every pair at least 25 apart lit and 15 at a quarter of the light, and each colour at 3:1 or more against the terminal's glass.
- **A stock paint from the serial.** A registered pod wears `HullPaint.stockFor(serial)`, the serial's `hashCode` modulo the paints, from the moment it is registered: assembled, bought, restored or founded. The hash steps by one with the serial's last digit, so `MOLE-0001`, `MOLE-0002` and `MOLE-0003` wear three paints, and each chassis starts the round at its own place. It is a function of the serial alone, so the server and every client agree with nothing to sync until a pilot picks. An unowned pod wears none (the model's stock look), and a wreck is never painted.
- **The pick is a pod attachment.** `deepcharter:pod_coat` (version 1, `PodCoat`) holds the picked paint or none, saved, synced to every client that tracks the pod, and carried through a breach and a wreck's restore with the pod. A pod saved before this has no entry and loads wearing its stock paint, its first pick free. Unreadable, the pod shows its stock paint, no first coat is given away, and a pick is refused: nothing on a render, view or tick path throws.
- **Picked at the hangar console.** The console becomes a pod terminal (`PodPick`, #1657): its header names the parked pod it serves, and PAINT POD opens a paint shop with a button per paint. The action, `paint_pod`, takes the paint's id, which the server checks, and paints the served pod. It must be a working pod registered to the player's charter. The first pick is free; each later one costs `HangarTuning.repaintPrice`, $25, a quarter of a Mole restore. Picking the paint the pod already wears is refused and costs nothing.
- **Shown wherever a pod is named.** Every pod terminal's switch (pump, repair station, upgrade terminal, hangar console) draws a swatch of the served pod's paint beside its serial, from `PodChoice.Option.paint`. The serial stays in phosphor, which reads on every theme; the swatch carries the colour, framed in phosphor so the darkest paint stands off the glass. Chat and action-bar lines that name a pod keep plain text: the server does not know the theme's colours.

## Considered options

- **A paint per charter (ADR 0041).** Replaced: a crew's pods were one colour.
- **The serial in its paint colour.** Rejected: rust, cobalt and plum fall under 4.5:1 against the glass and under 3:1 against a lit button, and the machine panel draws labels in its own ink.
- **Seven or eight paints.** The user allowed 6 to 8. Each extra paint must fit the same dusk palette, which narrows the margin between the closest pair (sand and moss, 30 lit). Six keep every pair apart in the dark; a paint appended later must pass the same test.
- **A stock paint from a world-wide counter.** Rejected: it needs a saved counter and a sync for every pod, where the serial already gives a spread.

## Consequences

- Pod stills in the evidence scenarios and the design tour change: a pod's paint now follows its serial, not its charter's id.
- A pack that restyled the old `paint0` to `paint5` keys must rename them to the paint ids.
- A charter colour, if one is wanted later, would be a pick of its own; it no longer falls out of the charter id.
