---
status: accepted
---

# Debt is the charter's, and only the way back takes it on

Issue [#2196](https://github.com/pkeppeler/deepcharter/issues/2196), part of the redesigned opening ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193), user decisions of 2026-12-22). Records the detail [ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md) leaves to it. The one place a player of [ADR 0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md) stays.

Amended 2026-12-24 (#2419, [ADR 0250](0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md)): a write-off, a restore and a replacement Mole are priced by the depth of the loss, not $2,000 and $100, and every pod a crew had comes back on debt, not a Mole alone. The bare Mole of a write-off is never due for later: with the bay full it stands before the door, and with no room there the press is refused and costs nothing.

## Decision

- **Debt is a figure on the charter,** saved with it, beside the account. It stays with the charter whoever leaves and through revival. The last member of a charter that owes cannot leave it until the debt is paid, so nobody sheds a debt by leaving and founding again. A member of a crew can still leave a debt behind with the crew.
- **Only the way back from a lost pod takes it on.** A rescue tug, a Mole restore and a replacement Mole borrow what the account cannot cover. A write-off puts $2,000 on the debt whole and leaves the account alone. There is no limit.
- **Half of every sale of ore, rounded up, pays it,** work order rewards included. Bonuses and vault payroll are not sales.
- **A write-off takes effect on the confirming press.** The wreck goes with its parts and cargo and a bare Mole is put in the bay. With no free place the Mole is due, and arrives when a place is clear. A second press within 30 ticks of the first is ignored, so a double click writes nothing off.
- **A write-off never takes what a pilot carried.** Each pack goes back as on a restore or a scrap. A wreck that was not loaded hands them back when it loads, and is kept while a pack's owner is away.
- **A player's Mole goes with them.** On joining, founding or reviving another charter, their place and the pod move to it at once, wreck or not, under the same serial; a pod that is not loaded moves when it loads. Leaving alone moves nothing. Fitted parts keep their stamp, so they count only on the charter that bought them; the hold, and what a strongbox holds, stay in the pod.
- **A Mole restored on the console leaves with a full tank (A).** Both ways back must end with fuel for a layer 1 run. A full stock tank costs about $10 at the pump, far under the $100 restore, so nobody wrecks a pod to fill it.
- **A replacement Mole bought at the console takes on debt (A).** The user named a tug, a Mole restore and a write-off. A player with no money who scraps their wreck, or whose pod is destroyed, would otherwise have no Mole and no way to earn one, so the replacement counts as a Mole restore: the same price, $100.
- **A write-off an older build filed and had not taken** takes effect when the data loads, with no debt: it was paid.

## Why

- Crafting was the only way back for a player with no money. With Moles issued and the parts gone, debt is what takes its place.
- A per-charter figure needs no rule for splitting a debt between members, because the account is already shared.

## Considered Options

- **Debt that follows the player.** Rejected: the money is the charter's, so a split would need a rule for every join and leave, and leaving already gains nothing.
- **Refuse to scrap a wreck the charter cannot replace.** Rejected: it does not cover a charter that spends the money afterwards, or a pod destroyed outright.
- **A debt cap.** Rejected: a cap is a dead end with a number on it.

## Consequences

- A crew that loses pods often sells at half price for a while, which is felt and never blocks them.
- A charter can lose a Mole that a departing member takes with them, and its bare parts' value to that member is nil.
- The four retired part ids are aliased to iron or copper ingots, so a saved store that holds one still loads. `shipped-item-ids.txt` and its GameTest stop an id being dropped again.
- The Company pays no bonus for a first Mole (T06): no cash at the start (#2193).
