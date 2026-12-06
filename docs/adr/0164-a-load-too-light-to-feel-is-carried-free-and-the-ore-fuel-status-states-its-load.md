---
status: accepted
---

# A load too light to feel is carried free, and the Ore/Fuel status states its load

The Ore/Fuel status (`OreRegistry.OVERBURDENED`) showed whenever a player's pack held any ore or solid fuel ([#1952](https://github.com/pkeppeler/deepcharter/issues/1952)). One coal (0.6 mass) slowed a player by 1.2%, which no one feels, yet put an icon on screen that said nothing of what it counted or cost. A playtester read it as a bug.

## Decision

- **A slowdown under `OreTuning.feltSlowdown` (5%) is none.** `OreTuning.slowdown(mass)` is the one rule: no slowdown under the threshold, then `slowdownPerMass` a unit up to `maxSlowdown`. The speed modifier, the status and its tooltip all read it, so a load that shows the status always slows, and one that slows always shows it: the rule that anything that slows says why still holds. Under 2.5 mass (four coal) walks free; every ore at its own mass (5 or more) still slows. The pack still counts in full toward a pod's lift.
- **The slowdown is worked from tenths.** `OreEncumbrance` rounds the pack's mass and the other mass (a Retained's grip) to tenths, as every mass a player reads is rounded, and works the slowdown from those, so the tooltip's percent, rounded to the nearest percent, is that of the slowdown the player gets.
- **The load reaches the client as a session-only player attachment.** `OreRegistry.ORE_LOAD` holds an `OreLoad(packTenths, extraTenths)`, synced to its own player, set only when it changes. It is registered at init: Fabric tells a joining client which synced attachments exist, and one made later is never sent. The client cannot work the load out itself, as the grip is server-side.
- **A client mixin gives the status its own tooltip in the inventory's effect list.** `EffectsInInventoryLoadMixin` wraps the call of `EffectsInInventory.extractText(GuiGraphicsExtractor, Component, Component, Font, int, int, int, int, int, int)` in `extractEffects(GuiGraphicsExtractor, Collection, int, int, int, int, int)`. For Ore/Fuel it calls through with the slowdown (`25% slower`) in place of the time left, which for this endless status is only a "∞", and with the mouse out of reach, then sets its own tooltip over the same box: name and level, mass and slowdown, what counts, the grip's share if any, and the fix. Every other effect goes through untouched. `CatalogueEffects`, the catalogue's own row, uses the same lines (`LoadTooltip`).
- **Why no event or API reaches it.** Vanilla sets an effect's tooltip only when its name is clipped or the list is compact, inside the private `extractText`, and the first tooltip set in a frame wins, so a tooltip added after the list draws is ignored whenever vanilla set one, and a second can't be stacked. No Fabric event covers the effect list.
- **The first-ore and first-fuel lines point at it.** They wait for a load that slows, and end with where to hover.
- **How it fails.** `defaultRequire: 1` stops the client at launch if a game update moves the target. `CatalogueEffectsClientTest` hovers Ore/Fuel in vanilla's list, where its name fits and vanilla would show nothing, and checks the one tooltip is the load.

## Considered options

- **Keep the slowdown and only make the text say a small load is small.** The icon would still show for a load no one can feel, which is what the playtester reported.
- **Hide the status under the threshold and keep the slowdown.** A player would be slowed with nothing on screen saying why.
- **Derive the load on the client from its inventory.** It misses a Retained's grip, and could lag the server's slowdown by a tick.
