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
- **It goes** when the Mole is restored, scrapped, written off or destroyed, and while it lies within the hangar console's `wreckRadius`, where it is home.
- **The drawing is `client/ui/PlaceMarker`**, which knows nothing of wrecks: #2289's waypoints give it their own name and colour.
- **The marker moves, the HUD does not.** Its icon steps beside the crosshair, the cockpit or any other HUD part and turns into a pointer at the place; its label takes the nearest free spot.

## Considered Options

- **Sell it, as the wreck locator is sold.** Rejected by the user's decision: a player who just lost their only pod has no part to read it with.
- **Mark every wreck of the charter.** Rejected: the decision says only the owner. The crewmate who tows is the open question in #2262.
- **A beam from the surface.** Rejected: a wreck can be 1,000 blocks down, and a beam says where to stand, not how deep.

## Consequences

- A crewmate towing the wreck does not see it. The owner reads it out, or the crew uses the locator.
- A wreck with no sighting on record and no loaded pod has no marker until it loads.
