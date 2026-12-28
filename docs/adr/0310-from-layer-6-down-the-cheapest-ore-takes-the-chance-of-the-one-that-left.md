---
status: accepted
---

# From layer 6 down the cheapest ore takes the chance of the one that left

[#2717](https://github.com/pkeppeler/deepcharter/issues/2717). Amends [ADR 0143](0143-the-ore-ladder-is-two-sale-ores-a-layer-in-a-sliding-window.md): there, a dropped ore's chance is not handed on, and every new ore takes half the chance of the ore under it.

## Context

Einsteinium is the last ore whose chance comes from the original's rows. Every dearer one is half as common as the one under it. While Einsteinium stays, that works. In layer 6 the window of seven ores has to drop it, for Rutherfordium and Dubnium. By ADR 0143 nothing then has a chance of its own: Fermium, the cheapest left, would be half of an ore that is not there. Kept at its old chance, each zone below would hold half the ore of the one above, and a deeper zone would pay less.

## Decision

- **From layer 6 down, the cheapest ore of a zone takes the chance that the cheapest of the zone above has**, 0.7366% from the Switchboard on. Each dearer ore is half as common as the one under it, as before. So a zone's ores are as many as the zone's above, and dearer.
- **What leaves where:** Einsteinium at the top of the layer. The Cinder Crust has Fermium to Ruby, the Arteries Fermium to Rutherfordium, and Checkpoint Nobelium to Dubnium.
- **Layers 1 to 5 keep every ore they have.** No fill above layer 6 changes.
- **The rock of layer 6 holds less gas than the ladder gives:** 1.5% to 2%, where the Switchboard has 10.5%. It holds 0.5% of lava, where the ladder gives 10%. The layer's lava lies in rivers, arteries and blisters, and burns 14 times as fast. The zones are mostly rock, so a bore meets what is in it at every row, and has few cave walls to earn from: at 4% to 6% of gas the model's pilot turned back from the Cinder Crust with a fifth of the ore a dive should bring.

## What it pays

What the model's typical pilot nets a minute on a dive into each zone, in a Hauler with every part (`BalanceModelTest`):

| Zone | Net a minute |
|---|---|
| the Switchboard | $14,800 |
| the Cinder Crust | $17,800 |
| the Arteries | $23,400 |
| Checkpoint | $28,200 |

Before the rock was hot (ADR 0311) and the Crust's tubes were widened for it, the Crust paid $10,800 with Einsteinium kept in it, and Checkpoint $19,900 with Mendelevium kept in it, less than the Arteries.

## Rejected

- **Raising the prices of the new ores.** They are the user's (2026-12-04).
- **Handing every dropped ore's chance on, in every layer.** It would add ore to layers 2 to 5, which are tuned and played.

## Consequences

- `OrePlacementTest` holds both rules: from the Cinder Crust down the cheapest ore's chance is that of the zone above, and no zone higher up may do so. `BalanceModelTest` holds that each zone of layer 6 pays better than the one above it.
- Existing chunks keep their ore, as ADR 0015 says of any table change.
