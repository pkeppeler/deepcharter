---
status: accepted
---

# The marker to a player's wreck is sent to them alone, and steps round the HUD

[#2262](https://github.com/pkeppeler/deepcharter/issues/2262): a playtester lost their Mole to a hard landing, respawned, and walked away from the wreck. The user decided that a wrecked pod gets a waypoint which only its owner sees, free to everyone.

## Decision

- **It marks the player's own Mole**: the one whose place they hold (`HangarData.Slot`). A Prospector or a Badger they flew is the charter's, and nothing records it as one player's.
- **The server sends the place to that player's client only**, as a custom payload (`hangar/WreckMarkerPayload`), and only when it differs from what the client holds. A synced attachment on the pod would reach everyone who tracks it, and would not reach a player whose wreck is not loaded.
- **The place is three numbers: x, depth below sea level and z.** Depth counts across layers, so a wreck in another layer reads right without the client knowing that layer.
- **The server reads the live pod, else `WreckSightings`.** No chunk is loaded to look.
- **It goes** when the Mole is restored, scrapped, written off or destroyed, and while it is home: within the hangar console's `wreckRadius` (`Hangar.isHome`, which the console and the objective line ask too).
- **Out of view it is words, not a shape:** a line directly under the objective line, with that line's arrow (the bearing over the ground) and then the metres down or up. Within 3 m over the ground it says "Below you" or "Above you". The line registers its place, so popups keep clear of it.
- **One arrow to one place:** while the objective line draws an arrow to this wreck (its target is the wreck's block, near the player's own depth), its words stand and the wreck's line is left out. The cross stays. Both take the wreck's place from `Hangar.wreckPosition`.
- **In view it is a cross on the spot**, with a label. It is the wreck's own shape. It steps beside the crosshair and the HUD and keeps its shape there (#2289; it was a pointer back at the place, which read as a direction and hid which mark it was). A wedge over or under it says that the place lies above or below. It moves with the view, so it stays out of `HudKeepClear`.
- **The drawing and the maths are `client/ui/PlaceMarker`**, which knows nothing of wrecks: #2289's waypoints give it their own name, colour and shape. A place with no free spot for its icon is told to the caller, never dropped unseen.

## The show and hide switch (user decision, 2026-12-23)

- **The wreck is a waypoint the game makes, the first row of a waypoint list** (`client/ui/WaypointsScreen`). A row can be shown or hidden; this one cannot be renamed or removed. A row says so itself (`client/ui/Waypoint`), for #2289's own waypoints.
- **M opens the list when it has no map to open:** on foot, and in a pod with neither a scan nor Map memory (#2264). With a scan or Map memory it opens the map. No new key.
- **The choice is the server's, kept on the wreck's sighting** (`WreckSightings`, version 2). It holds over a relog, and a restore forgets the sighting, so the next wreck shows again.
- **It covers the line and the cross**, and is not tied to the objective line's own hidden state. The line ends with the key, so a player finds the switch.

## Considered Options

- **Let the key that hides the objective line hide the wreck's line.** Rejected by the user for a switch that fits the waypoints of #2289.
- **Sell it, as the wreck locator is sold.** Rejected by the user's decision: a player who just lost their only pod has no part to read it with.
- **Mark every wreck of the charter.** Rejected: the decision says only the owner. The crewmate who tows is the open question in #2262.
- **A beam from the surface.** Rejected: a wreck can be 1,000 blocks down, and a beam says where to stand, not how deep.

- **A pointer at the edge of the screen for a place out of view.** Built first and rejected in review: with a wreck far below, depth ruled the projection, so the pointer sat at the bottom of the screen and looked the same facing the wreck, away from it and over it.

## Consequences

- A crewmate towing the wreck does not see it. The owner reads it out, or the crew uses the locator.
- A wreck with no sighting on record and no loaded pod has no marker until it loads.
- Two lines stand together while the next step is elsewhere than the wreck: one to the step, one to the wreck.
- Far above or below, the objective line gives only up or down, so the wreck's line stays for the bearing.
