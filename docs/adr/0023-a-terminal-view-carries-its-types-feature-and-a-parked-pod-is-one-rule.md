---
status: accepted
---

# A terminal view carries its type's feature, and "a pod parked here" is one rule

The four pod terminals each built the same two things apart ([ADR 0014](0014-terminal-repair-is-one-world-wide-chain.md), [ADR 0018](0018-the-contract-terminal-sends-its-own-state-by-name.md)): which pods are parked at the terminal, and the data a screen needs beyond a `TerminalView`.

**Amended (#421, PR #430).** The server no longer serves the plain nearest usable pod: it orders the player's own charter pods first, then unowned ones, nearest first within each, so a stranger's unowned pod parked nearer cannot hide the player's own. The fuel pump and the repair station send the chosen pod in `ParkedPodView`, and their screens show that pod, falling back to the nearest parked pod only when none is named. The client cannot choose alike, because it does not know the owner id of its charter. The original text below stays for history.

**Amended (#1657, PR #1786).** With several pods parked, `PodPick` is the one rule for which pod a pod terminal serves, and every action of the fuel pump, the repair station and the upgrade terminal, and the pod their screens name, goes through `PodPick.served`. Of `Terminals.parkedPods(level, pos, charter)`, in its order above, the terminal serves the player's active pod, else the pod the player last piloted, else the first. The active pod is what the player picked with `select_pod` at any pod terminal ("I'm working on the spare now"), so the other pod terminals serve it too. It holds until the player picks another, pilots a pod, or leaves, or until a pod terminal they use finds it not parked there, which drops it. It lives in memory, as a screen choice: it is not saved. The last piloted pod is a persistent player attachment (`last_piloted`, version 1, kept on death); when it is unreadable the terminal serves by the list order, as before. A pick is checked against the list when made and on every use, so a forged id for a pod the player may not use is refused. `ParkedPodView` is gone: the list and the served pod ride on `TerminalView` itself as a `PodChoice`, because a type registers one feature and the upgrade terminal already has its own. The ore processor (sale, fuse, press, withdrawal), its work orders and the hangar console's move-parts deliberately work every parked pod, not one: the processor names the holds it works in a notice under its header once two are parked, and move-parts picks its two pods by chassis.

## Parked pods

- **`Terminals.parkedPods(level, pos)`** lists the pods within `TerminalTuning.parkedRadius` (8 blocks) of the middle of the terminal block, nearest first, neither flying nor drilling. It knows no owners, so a client can use it to draw a screen. **`Terminals.parkedPods(level, pos, charter)`** keeps the pods `PodComponents.mayAccess` allows. The server serves the first one.
- **One radius.** The ore processor used 10, the fuel pump 6, the upgrade terminal and the repair station 8. 8 is the middle, is more than the 6 blocks from which a terminal opens, and no test or recording placed a pod between 6 and 10 of a terminal that relied on the old number. The four tunables are gone.
- **Private ownership copies are gone** (`FuelPump.mayServe`, the upgrade terminal's copy). They mirrored `canMount` before `mayAccess` existed.
- **A moving pod is not parked.** The pump's rule (not flying, not drilling) now holds for every terminal.

## The feature of a view

- **A terminal type attaches a `TerminalFeature` to its view** with `TerminalFeatures.register(type, codec, supplier)`, on both sides: the server runs the supplier, the client decodes with the codec. `Terminals` calls the supplier whenever it sends the view of a repaired terminal (on open and after each action), so a screen has its data when it opens and a refused or finished action needs no second message. A screen reads it with `view.feature(Class)`.
- **The view is sent whole.** An offline terminal carries no feature. A feature on a type that registered no codec fails the encode: nothing is dropped silently.
- **Suppliers do not change anything and do not throw on unreadable saved data.**
- **The upgrade terminal moved onto it.** Its `upgrade_view` action, its payload and its client receiver are gone; its screen no longer waits for a second message. A refused buy no longer re-sends the view, as the action overlay already tells the player why and nothing changed.
- **The contract terminal stays on its own payload.** Its state changes when a charter event fires for a player whose screen is open, with no action of that player, so it needs a push channel that a view sent on open and after the player's actions is not. Moving only the push on open would leave two paths to the same screen.

## Consequences

- A new pod terminal calls `Terminals.parkedPods` and adds no radius.
- A terminal whose screen needs server data beyond the generic view registers a feature. One whose data changes without its player acting also needs a push (see the contract terminal).
- A change to the radius is one line in `TerminalTuning`. `TerminalFrameworkTest` pins it with pods at 7.9 and 8.1 blocks.
