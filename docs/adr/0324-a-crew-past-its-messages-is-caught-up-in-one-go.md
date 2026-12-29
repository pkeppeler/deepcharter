---
status: accepted
---

# A crew past its messages is caught up in one go

T19 to T33 were added to worlds whose crews had already dug layers 3 to 5 (#2752). Left to their triggers, a crew at the bottom of layer 5 would have met up to fifteen of them on its next dive.

## Decision

- **A message's place is the depth of the highest row of its zone, or of the layer it breaches into.** A charter has passed it once its deepest point is that deep.
- **Where the unfired messages a charter has passed are of more than one depth, the zone poll fires all of them at once.** Each is fired once and pays its bonus. All but the deepest are marked *filed*: they move each member's place without playing, so they are in the comms log, and the next one a member is sent says how many came. Filed marks are saved, so a member who was away gets the same at login.
- **Messages of one depth are left to their trigger,** so a crew on its frontier hears them in order, both of them where a zone has two.
- **The rule is the same for a crew that flew past a zone** in a new world. It does not ask how old the world is.
- **A place held for a fuse box** ([ADR 0204](0204-one-fuse-powers-the-town.md)) waits, and everything below it.

`TransmissionData` is at version 2: per charter, the filed ids and the count of Continuity Events for `[DEATHS]`. Version 1 loads with none of either.

## Consequences

- A crew that skips a place hears nothing of it on screen. A relay filed this way is not "delivered", so it does not mark the handbook's step about static, as with a member who joins later ([ADR 0012](0012-transmissions-fire-once-per-charter-and-each-member-has-a-place.md#amendment-1954-a-member-who-joins-later-hears-only-the-latest)).
- A message added at a shallower depth in a later release is filed, not played, for every crew already below it, if anything deeper is due with it. Alone, it waits for a member to stand there.
