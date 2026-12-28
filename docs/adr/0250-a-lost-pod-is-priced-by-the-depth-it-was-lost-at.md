---
status: accepted
---

# A lost pod is priced by the depth it was lost at

Issue [#2419](https://github.com/pkeppeler/deepcharter/issues/2419), section 2 of the page the user agreed to on 2026-12-24 ([#2267](https://github.com/pkeppeler/deepcharter/issues/2267)). Amends [ADR 0202](0202-debt-is-the-charters-and-only-the-way-back-takes-it-on.md), [ADR 0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md) and [ADR 0027](0027-a-chassis-is-an-entity-type-and-an-unowned-wreck-is-registered-when-restored.md) on what the way back costs.

## Context

Giving a Mole up was $2,000 at any depth. A Prospector or a Badger could not be given up at all, and bringing one home cost its first price again, ore and cash.

## Decision

- **Giving up is the baseline,** $2,000 at the top of layer 1 and rising smoothly with depth (`LossTuning`), the same for every kind of pod. It goes on the debt whole and needs no ore. A bare pod of the same kind, with a full tank, stands in the hangar at once.
- **Bringing a crew's own wreck home is a tenth of that,** tug and restore together, on debt when the account is short. It leaves with a full tank.
- **A pod the crew had carries its owner:** the registration it got when it was issued or first restored. A wreck without one, or whose charter is gone, is a find: its first restore keeps its price in cash and ore, and makes it the crew's. In a world saved before this, a registered wreck is the crew's.
- **The depth is the deepest place the wreck has lain since it was lost.** A tow up saves nothing. A fall costs more, and the console then asks again. Above ground is the least price. An unloaded wreck has the depth on record.
- **`LostPods` keeps each loss** by pod: its kind, serial and depth. The console works from it, so no chunk has to be loaded. An older world's Mole is priced where it was last seen; its other wrecks are looked for at each start, by asking for their chunks, until the load of each records it. A record of a pod that turns out to work is forgotten, and the pod left alone.
- **Who may:** a player gives up their own Mole, and any member a pod that is the crew's. The first tow's wreck is the Company's and is not on offer.
- **It goes at once and once:** off its cable, the map and every list, on the press that pays. A second member's press finds nothing. A wreck that is not loaded has its last place kept (`LostPods`), and its chunk is asked for on the press, at each start and when anyone joins or respawns, until its load has sent its packs and strongbox home and destroyed it. A loaded one is finished at those moments, without a load. One that holds the pack of a pilot who is away waits for them, and nobody else is handed that pack. The crew and the pilot read that it waits.
- **A pod the void or a command took** leaves no wreck and is given up the same way. A Mole lost like that, or scrapped, frees its place as before, and the next one costs what restoring the last would have, so a scrap never undercuts the restore.
- **The console asks on a screen of its own:** the pod, its depth, the debt, what is lost, and what a tow costs instead. The two presses stay.
- **The bare pod has a place before the debt is made,** a Mole and a bigger pod alike: a free place in the bay, parked tugs moved off it if need be, else the ground before its door. With none there either the press is refused and nothing is charged.
- **The crew hears of it once,** in one line: who gave which pod up, its depth, the debt, and where the bare one stands.

## Considered options

- **The depth where the wreck lies now.** Rejected: a tow up a few metres would be a discount.
- **The depth where the hull ran out.** Rejected: a pod lost in the air lies far below it, and the marker shows where it lies.
- **The Director gives up an absent member's Mole.** Left out: it is their pod, and it holds nobody else up.
- **The price kept on the pod.** Rejected: it cannot be read while the chunk is not loaded.

## Consequences

- `Cost.ByDepth` is a third kind of cost in the economy ([ADR 0229](0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)): only a loss has one.
- Scrapping a Prospector, a Badger or a Hauler still ends it for good. The player chose it, and keeps its parts.
- A server that crashes between the save of the hangar's chunk and the save of the world's records can keep the bare pod and forget the debt, with the wreck back on the list. The window is one autosave, and the loss is the Company's.
- A lost Badger no longer ends a crew's way into layer 4.
